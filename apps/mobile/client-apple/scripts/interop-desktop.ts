/**
 * Interop harness: runs the desktop's real LAN server (apps/desktop) and the
 * repository's fake relay, plus a scripted desktop brain, so the Swift client
 * can be exercised end to end over real WebSockets.
 *
 *   bun apps/mobile/client-apple/scripts/interop-desktop.ts <info-file>
 *
 * Writes `{ lanPort, relayPort, invite, relayOnlyInvite, filesInvite }` to <info-file> once
 * listening. Used by `scripts/interop.sh` and handy for manual simulator runs.
 */
import {
	mkdirSync,
	mkdtempSync,
	readdirSync,
	readFileSync,
	realpathSync,
	renameSync,
	rmSync,
	statSync,
	writeFileSync,
} from "node:fs";
import { tmpdir } from "node:os";
import path, { join, resolve } from "node:path";
import type { CodingAgentGoalState } from "@astravia/coding-agent/session-extensions";
import type {
	RemoteAutomationNotifications,
	RemoteAutomationTask,
	RemoteRequest,
	RemoteRequestPayloads,
	RemoteSessionSearchRequest,
	RemoteSessionSummary,
	RemoteSshForward,
} from "@astravia/remote-control";

const root = resolve(import.meta.dir, "../../../..");

// The fixture uses a private project outside the desktop profile and runs without Electron.
Bun.plugin({
	name: "desktop-interop-boundaries",
	setup(build) {
		// The local fixture never opens SSH or the Electron profile.
		build.onLoad({ filter: /apps\/desktop\/src\/main\/ssh\/ssh-runtime\.ts$/ }, () => ({
			contents: "export function getSshConnection() { throw new Error('SSH is unavailable in interop'); }",
			loader: "js",
		}));
		build.onLoad({ filter: /apps\/desktop\/src\/main\/conversations\/session-paths\.ts$/ }, () => ({
			contents: "export function isConversationWorkspaceDirEntry() { return false; }",
			loader: "js",
		}));
		build.onLoad({ filter: /apps\/desktop\/src\/main\/logger\.ts$/ }, () => ({
			contents: "export const getAppLogger = () => ({ debug() {}, info() {}, warn() {}, error() {} });",
			loader: "js",
		}));
	},
});

const infoFile = process.argv[2] ?? resolve(root, "node_modules/.cache/astravia-interop.json");
const lanPort = Number(process.env.ASTRAVIA_INTEROP_LAN_PORT ?? 43210);
const relayPort = Number(process.env.ASTRAVIA_INTEROP_RELAY_PORT ?? 43290);
process.env.ASTRAVIA_FAKE_RELAY_PORT = String(relayPort);

const rc = await import(resolve(root, "packages/remote-control/src/index.ts"));
const { DesktopRemoteLanServer } = await import(resolve(root, "apps/desktop/src/main/remote-control/desktop-remote-lan-server.ts"));
const { createDesktopWebSocketFactory } = await import(resolve(root, "apps/desktop/src/main/remote-control/desktop-websocket.ts"));
await import(resolve(root, "packages/remote-control/scripts/fake-relay-server.ts"));
const { applyGoal, goalAction, presentGoal } = await import(
	resolve(root, "apps/desktop/src/main/remote-control/remote-session-goal.ts")
);
const { remoteFileReferences } = await import(
	resolve(root, "apps/desktop/src/main/remote-control/remote-file-references.ts")
);
const { toRemoteError } = await import(resolve(root, "apps/desktop/src/main/remote-control/remote-error-mapping.ts"));
const { RemoteKnowledgeDirectory } = await import(
	resolve(root, "apps/desktop/src/main/remote-control/remote-knowledge-batch.ts")
);
const { RemoteSessionTerminals } = await import(resolve(root, "apps/desktop/src/main/remote-control/remote-session-terminals.ts"));
const { TerminalSession } = await import(resolve(root, "apps/desktop/src/main/terminal/terminal-session.ts"));
const { sessionDiagnostics } = await import(resolve(root, "apps/desktop/src/main/remote-control/remote-session-diagnostics.ts"));
const { conversationHtml } = await import(resolve(root, "apps/desktop/src/main/remote-control/remote-conversation-html.ts"));
const { remoteKnowledgeSettings } = await import(resolve(root, "apps/desktop/src/main/remote-control/remote-knowledge-settings.ts"));
const { remoteAutomationNotifications } = await import(resolve(root, "apps/desktop/src/main/remote-control/remote-automation-notifications.ts"));
const { conversationTimeline, conversationExport } = await import(resolve(root, "apps/desktop/src/main/remote-control/remote-conversation-text.ts"));
const { readProcessingRecord } = await import(resolve(root, "apps/desktop/src/main/remote-control/remote-knowledge-records.ts"));
const { RemoteSessionTagStore } = await import(resolve(root, "apps/desktop/src/main/remote-control/remote-session-tags.ts"));
const { RemoteSearchRequests } = await import(resolve(root, "apps/desktop/src/main/remote-control/remote-search-requests.ts"));
const { RemoteQueueDrafts } = await import(resolve(root, "apps/desktop/src/main/remote-control/remote-queue-drafts.ts"));
const { RemoteTextSnapshots } = await import(resolve(root, "apps/desktop/src/main/remote-control/remote-text-snapshots.ts"));
const { previewAutomation } = await import(resolve(root, "apps/desktop/src/main/remote-control/remote-automations.ts"));
const { RemoteTaskOutputs } = await import(resolve(root, "apps/desktop/src/main/remote-control/remote-task-output.ts"));
const { RemoteFileManagement } = await import(
	resolve(root, "apps/desktop/src/main/remote-control/remote-file-management.ts")
);
const { allowProjectRoot } = await import(resolve(root, "apps/desktop/src/main/filesystem/filesystem-service.ts"));
const { RemoteFiles } = await import(resolve(root, "apps/desktop/src/main/remote-control/remote-files.ts"));
const { pageTranscript } = await import(resolve(root, "apps/desktop/src/main/remote-control/remote-transcript.ts"));

type Connection = InstanceType<typeof rc.RemoteConnection>;

const identity = rc.generateIdentityKeyPair();
const devices = new Map<string, { id: string; mobileSecret: string; mobileSecretHash: string; mobileIdentityKey?: string }>();
const journals = new Map<string, InstanceType<typeof rc.RemoteEventJournal>>();
const links = new Set<Connection>();
const desktopName = "Interop MacBook Pro";

function addDevice(): { id: string; mobileSecret: string } {
	const id = rc.randomToken(18);
	const mobileSecret = rc.randomToken(32);
	devices.set(id, { id, mobileSecret, mobileSecretHash: rc.sha256Hex(mobileSecret) });
	return { id, mobileSecret };
}

function journalFor(deviceId: string) {
	let journal = journals.get(deviceId);
	if (!journal) {
		journal = new rc.RemoteEventJournal();
		journals.set(deviceId, journal);
	}
	return journal;
}

// ---- Scripted desktop brain ----------------------------------------------------------
type Summary = Record<string, unknown> & { id: string };
const sessions: Summary[] = [
	{ id: "s-report", canBindAutomation: true, projectCwd: "/conversations", projectName: "对话", title: "整理上周周报", preview: "把 Jira 里的工单按模块汇总", updatedAt: Date.now() - 3_600_000, status: "completed", live: false },
	{ id: "s-build", projectCwd: "/Users/dev/astravia", projectName: "astravia", title: "修复桌面端打包脚本", preview: "electron-builder 签名失败", updatedAt: Date.now() - 120_000, status: "running", live: true },
	{ id: "s-docs", canBindAutomation: true, projectCwd: "/Users/dev/docs", projectName: "docs", title: "更新安装文档", preview: "链接检查失败：3 个外链 404", updatedAt: Date.now() - 86_400_000, status: "error", live: false },
	...["整理会议纪要", "翻译发布公告", "排查内存占用", "清理旧分支", "生成月度报表", "核对依赖许可证"].map((title, index) => ({
		id: `s-old-${index}`,
		projectCwd: index % 2 ? "/Users/dev/astravia" : "/conversations",
		projectName: index % 2 ? "astravia" : "对话",
		title,
		preview: "已完成，结果已同步到电脑。",
		updatedAt: Date.now() - (2 + index) * 86_400_000,
		status: "completed",
		live: false,
	})),
];
// `ASTRAVIA_INTEROP_PIN=<id>` starts with that session pinned, for screenshots of the pinned look.
const pinnedAtStart = sessions.find((entry) => entry.id === process.env.ASTRAVIA_INTEROP_PIN);
if (pinnedAtStart) pinnedAtStart.pinnedAt = Date.now();
const conversationCwd = "/conversations";
const projects = [
	{ cwd: "/Users/dev/astravia", name: "astravia" },
	{ cwd: "/Users/dev/docs", name: "docs" },
];
const expertChats = new Map<string, string>();
const histories = new Map<string, unknown[]>([
	["s-export", [
		{ kind: "user", id: "oldest", text: "First question", at: 1 },
		{ kind: "assistant", id: "long-reply", text: "段落".repeat(72_000) + "🦉\nLast reply  ", thinking: "hidden thoughts", toolCalls: [{toolCallId:"secret",toolName:"read",args:"private"}], at: 2 },
	]],
	["s-timeline", Array.from({length: 127}, (_,index) => index === 2
		? {kind:"assistant",id:"timeline-2",text:"First paragraph\n\nFound [Needle] 🦉", toolCalls:[],thinking:"hidden thoughts",at:1000+index}
		: {kind:"user",id:`timeline-${index}`,text:`Line ${index}`,at:1000+index})],
	["s-report", [
		{ kind: "user", id: "u1", text: "把上周 Jira 工单按模块汇总成周报", at: Date.now() - 3_600_000 },
		{ kind: "assistant", id: "a1", text: "已汇总，共 **12** 个工单：\n\n| 模块 | 数量 |\n| --- | --- |\n| 桌面端 | 7 |\n| 手机端 | 5 |\n\n- 桌面端以打包问题为主\n- 手机端集中在配对流程\n\n```bash\njira export --week 38\n```", thinking: "先拉取工单列表，再按 component 分组。", toolCalls: [{ toolCallId: "t1", toolName: "web_search", args: "{\"query\":\"jira week 38\"}", result: "12 issues", durationMs: 820 }], at: Date.now() - 3_590_000 },
		{ kind: "assistant", id: "a1b", text: "周报已同步到共享文档，也写了一份 [weekly.md](./weekly.md)，还有可以直接打开的 [报告页面](report.html)。", toolCalls: [{ toolCallId: "t1b", toolName: "write_file", args: "{\"path\":\"weekly.md\"}", result: "ok", durationMs: 12 }], at: Date.now() - 3_580_000 },
	]],
	["s-build", [{ kind: "user", id: "u2", text: "看看为什么打包签名失败", at: Date.now() - 120_000 }]],
]);
// `ASTRAVIA_INTEROP_LONG=<turns>` adds a long chat, for timing how fast a big history opens;
// `ASTRAVIA_INTEROP_STEPS=<n>` gives each turn that many tool-calling steps. History is paged by
// the desktop's own `pageTranscript`; tool text is cut at 1200 characters like the desktop's.
const longTurns = Number(process.env.ASTRAVIA_INTEROP_LONG ?? 0);
const longSteps = Math.max(1, Number(process.env.ASTRAVIA_INTEROP_STEPS ?? 1));
if (longTurns > 0) {
	const start = Date.now() - longTurns * 600_000;
	const narration = (turn: number, step: number) =>
		[
			`### 第 ${turn + 1} 轮 · 第 ${step + 1} 步`,
			`先看 \`src/main/index.ts\` 的第 ${step} 处改动，再对照 [说明](https://example.com/${turn}/${step})。`,
			"- 检查 **签名** 配置\n- 重新跑 `electron-builder`\n- 对比产物大小",
			"```ts\nconst result = await build({ target: \"dmg\" });\nconsole.log(result.artifacts);\n```",
			"结论：".concat("这一步的输出与预期一致，可以继续。".repeat(6)),
		].join("\n\n");
	const entries = Array.from({ length: longTurns }, (_, turn) => {
		const at = start + turn * 600_000;
		return [
			{ kind: "user", id: `lu${turn}`, text: `第 ${turn + 1} 个问题：继续排查打包流程`, at },
			...Array.from({ length: longSteps }, (_, step) => ({
				kind: "assistant",
				id: `la${turn}-${step}`,
				text: narration(turn, step),
				thinking: "先读文件，再运行命令。",
				toolCalls: [0, 1].map((call) => ({
					toolCallId: `lt${turn}-${step}-${call}`,
					toolName: "bash",
					args: `{"command":"ls step-${turn}-${step}-${call}"}`,
					result: "drwxr-xr-x  12 dev  staff   384 Sep 29 10:00 build\n".repeat(40).slice(0, 1_200),
					durationMs: 40,
				})),
				at: at + (step + 1) * 5_000,
			})),
		];
	}).flat();
	sessions.unshift({ id: "s-long", projectCwd: "/Users/dev/astravia", projectName: "astravia", title: "超长会话", preview: "打包流程逐步排查", updatedAt: Date.now(), status: "completed", live: false });
	histories.set("s-long", entries);
}

// ---- Files ------------------------------------------------------------------
// Every session's working directory is one fixture folder, served by the desktop's real
// file service; its home is the fixture root, so anything outside it is refused.
const filesHome = mkdtempSync(join(tmpdir(), "astravia-interop-files-"));
const logs = new RemoteTaskOutputs();
const chatExports = new RemoteTextSnapshots();
const drafts = new RemoteQueueDrafts();
const sessionTags = new RemoteSessionTagStore(join(filesHome, "conversation-tags.json"));
const sessionSearches = new RemoteSearchRequests();
const recovered = {
	id: "q-build", text: "Review", attachments: [{ kind: "file" as const, path: join(filesHome, "notes.txt") }],
	context: [{ type: "capture", modelVisible: true, content: "attached capture" }],
};
const buildQueue = { paused: false, entries: [{ id: recovered.id, kind: "message", behavior: "followUp", displayText: recovered.text }] };
const buildTask = { id: "build", startedAt: 1, outputFile: join(filesHome, "build.log") };
writeFileSync(buildTask.outputFile, "\u0001".repeat(128 * 1024 - 1) + "🦉\nLast match\r\n");
process.once("exit", () => rmSync(filesHome, { recursive: true, force: true }));
process.once("SIGTERM", () => process.exit(0));
const kbRoot = join(filesHome, "sources");
const library = join(kbRoot, "library");
mkdirSync(library, { recursive: true });
const wikiPages = new Set(["guide.md", "notes.md"]);
for (const name of wikiPages) writeFileSync(join(library, name), name);
const knowledge = new RemoteKnowledgeDirectory(
	() => kbRoot,
	() => ({
		isProcessing: () => false,
		listDirectory: async () => readdirSync(library).map((name) => ({ id: name, name, type: "file" })),
		listFileStatuses: async () => Object.fromEntries([...wikiPages].map((name) => [
			`library/${name}`, { status: "processed", wikiPath: name },
		])),
		deleteEntry: async (_kbId: string, id: string) => {
			rmSync(join(library, id));
			wikiPages.delete(id);
		},
		deleteWiki: async (_kbId: string, ids: string[]) => {
			for (const id of ids) wikiPages.delete(id);
		},
	}),
);
const filesCwd = join(filesHome, "session");
mkdirSync(join(filesCwd, "out"), { recursive: true });
mkdirSync(join(filesCwd, "docs"));
mkdirSync(join(filesHome, ".ssh"), { recursive: true });
writeFileSync(join(filesCwd, "weekly.md"), "# 第 38 周周报\n\n共 **12** 个工单。\n\n| 模块 | 数量 |\n| --- | --- |\n| 桌面端 | 7 |\n| 手机端 | 5 |\n");
writeFileSync(join(filesCwd, "report.html"), "<!doctype html><meta name=viewport content='width=device-width'><h1>周报</h1><p id=n></p><script>document.getElementById('n').textContent = '脚本已运行';</script>");
writeFileSync(join(filesCwd, "notes.txt"), "Interop notes\n".repeat(200));
writeFileSync(join(filesCwd, "out", "data.csv"), "module,count\ndesktop,7\nmobile,5\n");
writeFileSync(join(filesCwd, "out", "big.bin"), Buffer.alloc(1_600_000, 1));
writeFileSync(join(filesHome, ".ssh", "id_rsa"), "not a key");
const realFilesHome = realpathSync(filesHome);
const remoteFiles = new RemoteFiles({
	fs: {
		readDirectory: async (dir: string) =>
			readdirSync(dir, { withFileTypes: true }).map((entry) => {
				const stats = statSync(join(dir, entry.name));
				return { name: entry.name, path: join(dir, entry.name), isDirectory: entry.isDirectory(), size: stats.size, modifiedAt: stats.mtimeMs };
			}),
		openSource: (target: string) => {
			if (!target.startsWith(`${realFilesHome}/`)) throw new Error("Path is outside any previewable directory");
			return {
				path: target,
				stat: async () => {
					try {
						const stats = statSync(target);
						return { size: stats.size, isFile: stats.isFile(), modifiedAt: stats.mtimeMs };
					} catch {
						return null;
					}
				},
				read: async () => readFileSync(target),
				readHead: async (count: number) => readFileSync(target).subarray(0, count),
			};
		},
		realpath: async (target: string) => {
			try {
				return realpathSync(target);
			} catch {
				return target;
			}
		},
		scaleImage: () => undefined,
	},
	home: realFilesHome,
	path,
});
const realFilesCwd = realpathSync(filesCwd);
allowProjectRoot(realFilesCwd);
const management = new RemoteFileManagement(async (target: string) => {
	// Simulate the OS trash by moving into the private fixture, never the user’s trash.
	renameSync(target, join(realFilesHome, crypto.randomUUID()));
});

function emitAll(deviceId: string, name: string, payload: unknown, sessionId?: string): void {
	const journal = journalFor(deviceId);
	const sequence = journal.nextSequence();
	const event = { type: "event" as const, eventId: `desktop-event-${sequence}`, sequence, name, sessionId, payload };
	journal.remember(event);
	for (const link of links) void link.deliverEvent(event).catch(() => undefined);
}

const pendingQuestions = new Map<string, unknown>();
const uploads = new Map<string, { sessionId: string; name: string; bytes: number }>();
const models = [
	{ key: "anthropic/claude-opus-5", name: "Claude Opus 5", provider: "anthropic", thinkingLevels: ["off", "low", "medium", "high"], defaultThinkingLevel: "medium", supportsImage: true },
	{ key: "zai/glm-5", name: "GLM 5", provider: "zai", thinkingLevels: ["none", "minimal", "low", "medium", "high", "max"], defaultThinkingLevel: "high", supportsImage: false },
];
const settings = new Map<string, { modelKey: string; thinkingLevel: string }>();
function settingsFor(sessionId: string) {
	return settings.get(sessionId) ?? { modelKey: "anthropic/claude-opus-5", thinkingLevel: "medium" };
}
function modelState(sessionId: string) {
	const current = settingsFor(sessionId);
	return { model: models.find((entry) => entry.key === current.modelKey)?.name, ...current };
}

const delay = (ms: number) => new Promise((resolveDelay) => setTimeout(resolveDelay, ms));

/** Mirrors what the real desktop persists, so `session.history` includes a turn in progress. */
function recordTurn(sessionId: string, text: string) {
	const entries = histories.get(sessionId) ?? [];
	histories.set(sessionId, entries);
	entries.push({ kind: "user", id: `u-${Date.now()}`, text, at: Date.now() });
	const turn = { kind: "assistant", id: `a-${Date.now()}`, text: "", thinking: "", toolCalls: [] as unknown[], at: Date.now() };
	entries.push(turn);
	return turn;
}

/** A turn that never gets an answer: the provider fails, one automatic retry fails the same way. */
async function failReply(deviceId: string, sessionId: string, text: string): Promise<void> {
	const entries = histories.get(sessionId) ?? [];
	histories.set(sessionId, entries);
	entries.push({ kind: "user", id: `u-${Date.now()}`, text, at: Date.now() });
	emitAll(deviceId, "session.message", { kind: "user", text, at: Date.now() }, sessionId);
	emitAll(deviceId, "session.state", { status: "running", ...modelState(sessionId) }, sessionId);
	await delay(4_000);
	const failure = { status: "error", error: { code: "turn_failed", message: "Connection error." } };
	emitAll(deviceId, "session.state", failure, sessionId);
	emitAll(deviceId, "session.state", { status: "running", detail: "retry 1/2" }, sessionId);
	await delay(300);
	emitAll(deviceId, "session.state", failure, sessionId);
	for (let attempt = 0; attempt < 2; attempt += 1) {
		entries.push({ kind: "assistant", id: `a-${Date.now()}-${attempt}`, text: "", toolCalls: [], at: Date.now(), error: "Connection error." });
	}
	emitAll(deviceId, "session.message", { kind: "turn_end", at: Date.now() }, sessionId);
	emitAll(deviceId, "session.state", { status: "completed" }, sessionId);
}

const longReply = [
	"\n\n## 进度说明\n\n",
	"打包脚本失败的原因已经定位：签名步骤读取的证书名称和钥匙串里的不一致，electron-builder 找不到身份后直接退出，日志里只留下一行 **code signing failed**。",
	"\n\n我按下面的顺序处理：\n\n",
	"1. 读取钥匙串里的有效身份，确认 `Developer ID Application` 证书仍在有效期内\n",
	"2. 把 `CSC_NAME` 改成证书的完整名称，并去掉多余的引号\n",
	"3. 重新运行打包，确认公证与装订都通过\n\n",
	"> 注意：CI 上的证书是另一份，需要同步更新密钥库里的名称，否则夜间构建还会失败。\n\n",
	"```bash\nsecurity find-identity -v -p codesigning\nbun run dist:mac\n```\n\n",
	"整个过程大约需要五分钟。完成后我会把新的安装包路径和校验和一起发给你，你可以直接在测试机上安装验证。",
].join("");

async function streamReply(deviceId: string, sessionId: string, text: string, note = ""): Promise<void> {
	const turn = recordTurn(sessionId, text);
	const session = sessions.find((entry) => entry.id === sessionId);
	if (session) Object.assign(session, { status: "running", preview: text, updatedAt: Date.now(), title: session.title || text.slice(0, 60) });
	emitAll(deviceId, "session.message", { kind: "user", text, at: Date.now() }, sessionId);
	emitAll(deviceId, "session.state", { status: "running", ...modelState(sessionId) }, sessionId);
	await delay(80);
	turn.thinking = "先确认需求，";
	emitAll(deviceId, "session.message", { kind: "thinking_delta", text: turn.thinking }, sessionId);
	const tool = { toolCallId: `tool-${Date.now()}`, toolName: "bash", args: "{\"command\":\"ls -la\"}", result: "total 8\ndrwxr-xr-x  README.md", durationMs: 42 };
	turn.toolCalls.push(tool);
	emitAll(deviceId, "session.tool", { ...tool, phase: "completed" }, sessionId);
	for (const chunk of ["收到：", text, note, "。\n\n", "- 第一步已完成\n", "- 需要你确认下一步"]) {
		await delay(40);
		turn.text += chunk;
		emitAll(deviceId, "session.message", { kind: "assistant_delta", text: chunk }, sessionId);
	}
	// `ASTRAVIA_INTEROP_LONG_REPLY=1` follows up with a long answer in uneven bursts, as a real
	// model over a real network sends it, to watch how the phone paces and fades it in.
	// `ASTRAVIA_INTEROP_LONG_REPLY=<n>` repeats it n times, for a reply that streams for a while.
	const replyRepeats = Number(process.env.ASTRAVIA_INTEROP_LONG_REPLY ?? 0);
	if (replyRepeats > 0) {
		let rest = longReply.repeat(replyRepeats);
		while (rest.length > 0) {
			await delay(40 + Math.random() * 360);
			const chunk = rest.slice(0, 4 + Math.floor(Math.random() * 90));
			rest = rest.slice(chunk.length);
			turn.text += chunk;
			emitAll(deviceId, "session.message", { kind: "assistant_delta", text: chunk }, sessionId);
		}
	}
	const request = {
		requestId: `q-${Date.now()}`,
		questions: [
			{ question: "继续执行下一步吗？", header: "确认", options: [{ label: "继续", description: "按计划执行" }, { label: "先停下", description: "" }] },
			{ question: "完成后通知谁？", header: "通知", multiSelect: true, options: [{ label: "产品", description: "" }, { label: "测试", description: "" }] },
		],
	};
	pendingQuestions.set(sessionId, request);
	emitAll(deviceId, "session.input", { kind: "question", request }, sessionId);
	if (session) session.status = "waiting_input";
	emitAll(deviceId, "session.state", { status: "waiting_input", ...modelState(sessionId), pendingQuestion: request }, sessionId);
	// Like an older desktop: the turn goes on reporting usage as plain "running" while it waits.
	await delay(40);
	emitAll(deviceId, "session.state", { status: "running", contextPercent: 40, ...modelState(sessionId) }, sessionId);
}

let streamedOnOpen = false;
// The UI harness has a second page so the ordinary LAN and relay fixtures
// still exercise a pre-pagination desktop.
const workspaceFixture = process.env.ASTRAVIA_INTEROP_REPIN === "1";
const reviewSession = {
	id: "s-review",
	projectCwd: "/Users/dev/docs",
	projectName: "docs",
	title: "Review document",
	updatedAt: 1,
	status: "waiting_input",
	pendingPlanReview: true,
};
let phoneProject = { id: "docs", name: "docs", folder: "docs", archived: false };
let projectRevision = 1;
let exported = false;
let prRequested = false;
let gitRevision = 1;
const versions = ["Original prompt"];
const versionFiles: string[][] = [[]];
let selectedVersion = 0;

function versionMaterials(index: number) {
	return versionFiles[index].map((name) => ({ kind: name.endsWith(".jpg") ? "image" : "file", name }));
}

const goals = new Map<string, CodingAgentGoalState>();
const workspaceMemory = new Map<string, string>();
let teamEdited = false;
let createdTeamName = "";
const reviewSessionInfo = {id: "team-review", teamId: "t", teamName: "Review team", title: "Review", updatedAt: 1};
const reviewMessages: Array<{ id: string; role: string; content: string; attachmentNames: string[] }> = [];
let batchName = "";
let batchPrompt = "";
let batchUpdatedAt = 1;
let batchConfiguration: RemoteRequestPayloads["batch.update"]["configuration"] = {
	skills: [], timeoutMinutes: 60, artifactPatterns: [], notifyEnabled: false,
};
const watchingTasks = new Set<string>();
let currentRun: string | undefined = "run-1";
let scheduledExample: RemoteAutomationTask & { updatedAt: number } = {
	policy: { precheckTimeoutSeconds: 30, webhooks: { count: 2, when: "failure" }, notifyClaw: true },
	id: "digest", name: "Daily digest", prompt: "Review the project", enabled: false, running: false, createdAt: 0, lastRunAt: 123456,
	scheduleKind: "daily", scheduleSummary: "09:00", timing: { scheduleKind: "daily", hour: 9, minute: 0 },
	projectCwd: "/Users/dev/docs", projectName: "docs", targetMode: "new-session", updatedAt: 1,
};
let processing = { enabled: false, pollIntervalMinutes: 5, agentConcurrency: 3 };
const knowledgeSettings = remoteKnowledgeSettings({
	service: () => ({
		getProcessing: async () => processing,
		setProcessing: async (patch: object, validate: (config: object) => void) => {
			validate(processing);
			processing = { ...processing, ...patch };
			return processing;
		},
	}),
	models: () => [{ key: "acme/chat", provider: "acme", name: "Chat", thinkingLevels: ["off", "high"], supportsImage: true }],
	confirm: async () => true,
	probe: async ({ provider, model }: { provider: string; model: string }) => ({ ok: provider === "acme" && model === "chat" }),
});
type Delivery = Pick<RemoteAutomationNotifications, "notification" | "notifyClaw">;
let delivery: Delivery = {
	notifyClaw: true,
	notification: { webhookIds: ["notes", "team"], when: "failure", template: "{{name}} · {{error}}" },
};
const notifications = remoteAutomationNotifications({
	scheduler: {
		getTask: async () => ({ ...scheduledExample, ...delivery }),
		updateTask: async (id: string, change: Delivery, revision: number, validate: () => void) => {
			if (id !== scheduledExample.id || revision !== scheduledExample.updatedAt) throw new Error("Stale task");
			validate();
			delivery = change;
			const { notification, notifyClaw } = delivery;
			scheduledExample = {
				...scheduledExample,
				policy: { ...scheduledExample.policy, notifyClaw,
					webhooks: notification ? { count: notification.webhookIds.length, when: notification.when } : undefined },
				updatedAt: revision + 1,
			};
			return { ...scheduledExample, ...delivery };
		},
	},
	endpoints: () => [
		{ id: "notes", name: "Notes", enabled: true, updatedAt: 1 },
		{ id: "team", name: "Team", enabled: true, updatedAt: 1 },
	],
	confirm: async () => true,
});
let providerEnabled = true;
let providerRevision = 1;
// Run the desktop terminal protocol and screen parser, with a private echo backend instead of a user shell.
const ptys = new Map<string, InstanceType<typeof TerminalSession>>();
const terminals = new RemoteSessionTerminals({
	open: async () => {
		const terminalId = crypto.randomUUID();
		let output: (chunk: string) => void;
		const backend = {
			onData: (send: (chunk: string) => void) => {
				output = send;
				send("Ready\r\n");
				return () => {};
			},
			onExit: () => () => {},
			write: (text: string) => output(text === "pwd\r" ? "pwd\r\n/workspace/docs\r\n" : text),
			resize: () => {},
			kill: () => {},
		};
		ptys.set(terminalId, new TerminalSession({ id: terminalId, backend, backendKind: "local" }));
		return { terminalId };
	},
	get: (id: string) => ptys.get(id),
	dispose: (id: string) => {
		ptys.get(id)?.dispose();
		ptys.delete(id);
	},
}, async () => true);
const sshForwards: RemoteSshForward[] = [
	{ hostId: "dev", remotePort: 8080, localPort: 18080, status: "active", source: "manual" },
];
let sshRevision = 1;
const searchSession = { id: "s-search", projectCwd: "/Users/dev/docs", projectName: "docs", title: "Earlier discussion", status: "running" };
const queued: { id: string; kind: "message"; behavior: "followUp" | "steer"; displayText: string }[] = [];
const queue = { paused: false, entries: queued };
let rejectFirstFollowUp = true;
// The editor uses a virtual tracked file, separate from the temporary project.
const editedFile = { path: "draft.txt", version: "a".repeat(64), text: "Original" };
let conflictOnFirstSave = true;
let pendingApproval = false;
let approvalRevision = 0;

function deviceStatus() {
	return {
		deviceName: desktopName,
		osLabel: "macOS",
		lanEndpoints: [`127.0.0.1:${lanPort}`],
		relayEnabled: true,
		runningSessionCount: 1,
		fileRead: true,
		automations: true,
		automationManagement: true,
		batchTasks: true,
		batchCreate: true,
		batchConfiguration: true,
		teams: true,
		teamMembers: true,
		teamManagement: true,
		teamAttachments: true,
		projectManagement: true,
		fileReferences: true,
		fileManagement: true,
		goalMode: true,
		knowledge: true,
		knowledgeBatch: true,
		sessionQueue: true,
		queueEditing: true,
		queueAttachments: true,
		activity: true,
		automationAbort: true,
		knowledgeRecords: true,
		messageDeletion: true,
		sessionTimeline: true,
		sessionExport: true,
		sessionExportHtml: true,
		knowledgeSettings: true,
		automationNotifications: true,
		desktopIntegrations: true,
		desktopSsh: true,
		sessionTerminal: true,
		sessionDiagnostics: true,
		automationBinding: true,
		sessionAgents: true,
		automationModels: true,
		automationCalendar: true,
		automationAgents: true,
		automationDedicated: true,
		automationLatest: true,
		automationRetarget: true,
		automationEvents: true,
		automationProjectHistory: true,
		automationCron: true,
		taskOutput: true,
		messageVersions: true,
		toolResult: true,
		approvals: true,
		approvalRevision,
		...(workspaceFixture
			? {
					memory: true,
					sessionSearch: true,
					sessionTags: true,
					advancedSearch: true,
					fileWrite: true,
					gitDiff: true,
				}
			: {}),
	};
}

type FixtureRequest = Pick<RemoteRequest, "requestId" | "sessionId"> & {
	[M in keyof RemoteRequestPayloads]: { method: M; payload: RemoteRequestPayloads[M] };
}[keyof RemoteRequestPayloads];

async function handleRequest(deviceId: string, connection: Connection, request: FixtureRequest): Promise<void> {
	const ok = (payload: unknown) => void connection.respond(request.requestId, { success: true, payload }).catch(() => undefined);
	const sessionId = request.sessionId ?? "";
	switch (request.method) {
		case "session.list":
			if (!workspaceFixture) ok({ sessions });
			else if (request.payload?.before === sessions.at(-1)?.id) ok({ sessions: [reviewSession], hasMore: false });
			else ok({ sessions, hasMore: true });
			return;
		case "session.export": {
			const html = request.payload?.format === "html";
			ok(await chatExports.read(deviceId, JSON.stringify([sessionId, html]), request.payload ?? {}, () => {
				if (!html) return conversationExport(histories.get(sessionId) ?? []);
				return conversationHtml(sessionId === "s-export" ? [
					{ type: "message", message: { role: "user", content: [
						{ type: "text", text: "First question" }, { type: "image", mimeType: "image/png", data: "iVBORw0KGgo=" },
					] } },
					{ type: "message", message: { role: "assistant", content: [
						{ type: "thinking", thinking: "hidden thoughts" }, { type: "text", text: "段落".repeat(72_000) + "🦉\nLast reply  " },
					] } },
				] : [], { user: "You", assistant: "MouliMouli", image: "Image" });
			}));
			return;
		}
		case "knowledge.settings":
			ok(await knowledgeSettings(request.payload, () => true, new AbortController().signal));
			return;
		case "automation.notifications":
			ok(await notifications(request.payload, () => true, new AbortController().signal));
			return;
		case "session.terminal":
			ok(await terminals.handle(request.payload, {
				deviceId, sessionKey: sessionId, cwd: "/workspace/docs",
				available: () => links.has(connection), access: async () => true,
			}));
			return;
		case "session.diagnostics":
			ok(sessionDiagnostics([
				{ type: "message", message: { role: "assistant", model: "Chat", provider: "acme", timestamp: 123456,
					usage: { input: 12, output: 5, cacheRead: 2, cacheWrite: 0 }, stopReason: "toolUse",
					content: [{ type: "toolCall", id: "check-read", name: "read", arguments: { path: "private" } }] } },
				{ type: "message", message: { role: "toolResult", toolCallId: "check-read", isError: true, timestamp: 123466 } },
			], [{ id: "review", title: "Review changes", agentType: "workflow", status: "completed",
				startedAt: 123457, todoProgress: { done: 2, total: 2 } }]));
			return;
		case "desktop.ssh": {
			const op = request.payload;
			if (op.action === "list") {
				ok({ status: "ready", revision: String(sshRevision),
					hosts: [{ id: "dev", label: "Build host", target: "builder.example", status: "connected", projectCount: 1, targetEditable: false }],
					forwards: sshForwards });
			} else if (op.revision !== String(sshRevision)) {
				ok({ status: "conflict" });
			} else if (op.action === "testHost") {
				ok({ status: "tested", ok: op.hostId === "dev" });
			} else if (op.action === "openForward" && op.hostId === "dev") {
				const localPort = op.localPort ?? op.remotePort;
				sshForwards.push({ hostId: op.hostId, remotePort: op.remotePort, localPort, label: op.label, status: "active", source: "manual" });
				sshRevision++;
				ok({ status: "changed", localPort });
			} else if (op.action === "closeForward") {
				const index = sshForwards.findIndex((entry) => entry.hostId === op.hostId && entry.remotePort === op.remotePort);
				if (index < 0) ok({ status: "conflict" });
				else {
					sshForwards.splice(index, 1);
					sshRevision++;
					ok({ status: "changed" });
				}
			} else ok({ status: "failed" });
			return;
		}
		case "desktop.integrations": {
			const input = request.payload;
			if (input.action === "list") {
				ok({ status: "ready", revision: String(providerRevision), items: [
					{ kind: "provider", id: "acme", name: "Acme", enabled: providerEnabled, editable: true,
						toggleable: true, removable: true, type: "openai-completions", models: ["chat"] },
				] });
			} else if ("revision" in input && input.revision !== String(providerRevision)) {
				ok({ status: "conflict" });
			} else if (input.action === "test" && input.id === "acme") {
				ok({ status: "tested", ok: providerEnabled });
			} else if (input.action === "setEnabled" && input.kind === "provider" && input.id === "acme") {
				providerEnabled = input.enabled;
				providerRevision++;
				ok({ status: "changed" });
			} else ok({ status: "failed" });
			return;
		}
		case "session.timeline":
			ok(conversationTimeline(histories.get(sessionId) ?? [], request.payload));
			return;
		case "session.tags":
		case "session.search": {
			// The tag store, assignment scope and pagination are real. Only the search worker uses scripted messages.
			const rows: RemoteSessionSummary[] = rc.readSessionSummaries({ sessions: [...sessions, reviewSession, searchSession] });
			const catalog = new Map(rows.map((row) => [row.id, row]));
			if (request.method === "session.tags") {
				if (sessionId && !catalog.has(sessionId)) throw new Error("Session not found");
				ok(sessionTags.request(request.payload, request.sessionId));
				return;
			}
			const search = async (
				query: string, limit: number, _signal: AbortSignal, paths: ReadonlySet<string>,
				filters: Pick<RemoteSessionSearchRequest, "sourceKind" | "modifiedFrom" | "modifiedBefore">,
			) => {
				const results = rows
					.filter((row) => paths.has(row.id))
					.filter((row) => !filters.sourceKind || filters.sourceKind === (row.projectCwd === conversationCwd ? "conversation" : "project"))
					.filter((row) => filters.modifiedFrom === undefined || row.updatedAt >= filters.modifiedFrom)
					.filter((row) => filters.modifiedBefore === undefined || row.updatedAt < filters.modifiedBefore)
					.sort((a, b) => b.updatedAt - a.updatedAt || a.id.localeCompare(b.id))
					.flatMap((row) => {
						const snippet = row.id === searchSession.id ? "A needle in the history" : (row.preview ?? "");
						if (!row.title.toLowerCase().includes(query.toLowerCase()) && !snippet.toLowerCase().includes(query.toLowerCase())) return [];
						return [{ path: row.id, snippet }];
					});
				return { results: results.slice(0, limit), limited: results.length > limit };
			};
			ok(await sessionSearches.run(deviceId, request.payload, search, async () => catalog, sessionTags));
			return;
		}
		case "tool.result":
			if (sessionId === "s-report" && request.payload?.toolCallId === "t1") {
				ok({ toolCallId: "t1", toolName: "web_search", result: "12 issues\n" + "line\n".repeat(300) + "Last match", isError: false });
			} else {
				void connection.respond(request.requestId, { success: false, error: { code: "too_large", message: "too_large", retryable: false } }).catch(() => undefined);
			}
			return;
		case "approval.list":
			ok({ items: pendingApproval ? [{ requestId: "review", kind: "sandbox", sessionId: "s-report", title: "Write", scope: "file.write", target: "/notes/report.md" }] : [] });
			return;
		case "approval.respond":
			if (pendingApproval && sessionId === "s-report" && request.payload?.requestId === "review" && request.payload?.decision === "allow_once") {
				pendingApproval = false;
				approvalRevision++;
				ok({ responded: true });
				emitAll(deviceId, "device.status", deviceStatus());
			} else ok({ responded: false });
			return;
		case "session.goal": {
			const update = (goal: CodingAgentGoalState | null) => {
				if (goal) goals.set(sessionId, goal);
				else goals.delete(sessionId);
				emitAll(deviceId, "session.state", { status: "idle", goal: presentGoal(goal) }, sessionId);
				return goal;
			};
			const action = goalAction(request.payload);
			const result = await applyGoal(
				{
					read: async () => goals.get(sessionId) ?? null,
					begin: async () => {
						const objective = action.action === "start" ? action.objective : goals.get(sessionId)?.objective;
						if (!objective) throw new Error("Goal required");
						const now = new Date().toISOString();
						const goal: CodingAgentGoalState = {
							goalId: "test-goal",
							objective,
							status: "active",
							tokensUsed: 15,
							timeUsedSeconds: 2.5,
							continuationCount: 1,
							createdAt: now,
							updatedAt: now,
						};
						update(goal);
						return { goal, completion: Promise.resolve() };
					},
					pause: async () => {
						const previous = goals.get(sessionId);
						if (!previous) throw new Error("Goal required");
						const paused = { ...previous, status: "paused" as const };
						update(paused);
						return paused;
					},
					clear: async () => {
						update(null);
						return null;
					},
				},
				sessionId,
				action,
				() => false,
				() => {
					throw new Error("Unexpected goal failure");
				},
			);
			ok(result);
			return;
		}
		case "file.references":
			ok(await remoteFileReferences.search(realFilesCwd, request.payload?.query));
			return;
		case "session.versions":
			if (selectedVersion < 0) {
				ok({ status: "ready", version: "removed", hasMore: false, messages: [] });
				return;
			}
			ok({
				status: "ready",
				version: String(selectedVersion),
				hasMore: false,
				messages: [
					{
						entryId: "user-" + selectedVersion,
						text: versions[selectedVersion],
						canEdit: versionFiles[selectedVersion].length === 0,
						materials: versionMaterials(selectedVersion),
						index: selectedVersion,
						count: versions.length,
					},
				],
			});
			return;
		case "session.versions.change": {
			const { entryId, version, action } = request.payload;
			if (selectedVersion < 0 || entryId !== "user-" + selectedVersion || version !== String(selectedVersion)) {
				ok({ status: "conflict" });
				return;
			}
			if (action === "fork") {
				const fork = { ...searchSession, id: "s-fork", status: "idle", title: versions[selectedVersion] };
				histories.set(fork.id, [{ kind: "user", id: entryId, text: versions[selectedVersion], materials: versionMaterials(selectedVersion), at: 1 }]);
				ok({ status: "forked", session: fork });
				return;
			}
			if (action === "delete") {
				selectedVersion = -1;
				histories.set(sessionId, []);
			} else {
				if (request.payload.action === "edit" || request.payload.action === "editWithMaterials") {
					const files: string[] = [];
					if (request.payload.action === "editWithMaterials") {
						for (const index of request.payload.keep) files.push(versionFiles[selectedVersion][index]);
						for (const id of request.payload.attachments ?? []) {
							const upload = uploads.get(id);
							if (!upload || upload.sessionId !== sessionId || !upload.bytes) {
								ok({ status: "conflict" });
								return;
							}
							files.push(upload.name);
							uploads.delete(id);
						}
					}
					versionFiles.push(files);
					selectedVersion = versions.push(request.payload.text) - 1;
				} else selectedVersion += action === "previous" ? -1 : 1;
				histories.set(sessionId, [
					{ kind: "user", id: "user-" + selectedVersion, text: versions[selectedVersion], materials: versionMaterials(selectedVersion), at: 1 },
				]);
			}
			emitAll(deviceId, "session.state", { status: "idle", historyChanged: true }, sessionId);
			ok({ status: "changed" });
			return;
		}
		case "session.queue.draft": {
			if (sessionId === "s-build" && request.payload.itemId === recovered.id && request.payload.includeAttachments) {
				ok(drafts.offer({ deviceId, sessionKey: sessionId }, recovered.id, recovered));
				return;
			}
			const item = queued.find((entry) => entry.id === request.payload?.itemId);
			ok(item && { itemId: item.id, text: item.displayText });
			return;
		}
		case "session.queue": {
			const change = request.payload;
			if (sessionId === "s-build") {
				if (change.action === "remove" && change.draftId) {
					drafts.take({deviceId, sessionKey: sessionId}, change.draftId, change.itemId, {
						peekQueuedMessage: () => buildQueue.entries.length ? recovered : null,
						removeQueuedMessage: () => !!buildQueue.entries.pop(),
					}, sessionId);
				}
				ok(buildQueue);
				return;
			}
			if (change.action === "swap") {
				const i = queued.findIndex((item) => item.id === change.firstId);
				if (i >= 0 && queued[i + 1]?.id === change.secondId)
					[queued[i], queued[i + 1]] = [queued[i + 1], queued[i]];
			} else if ("itemId" in change) {
				const index = queued.findIndex((entry) => entry.id === change.itemId);
				if (change.action === "guide" && index >= 0) queued[index].behavior = "steer";
				if (change.action === "remove" && index >= 0) queued.splice(index, 1);
			}
			ok(queue);
			return;
		}
		case "knowledge.records":
			ok(await readProcessingRecord(
				[
					{ path: "kb/recent", modifiedAt: 1_779_800_000_000, access: { readHistory: true } },
					{ path: "kb/older", modifiedAt: 1_779_700_000_000, access: { readHistory: true } },
				],
				async (path: string) => [{
					type: "error",
					message: "private diagnostics",
					code: path === "kb/recent" ? "AI_TIMEOUT" : "AI_RATE_LIMITED",
					timestamp: "2026-05-20T08:00:00.000Z",
				}],
				request.payload?.id,
			));
			return;
		case "knowledge.list":
			ok({ processing: false, bases: [{ id: "library", name: "Library", fileCount: readdirSync(library).length }] });
			return;
		case "knowledge.dir":
			ok(await knowledge.list(request.payload.kbId, request.payload.relPath ?? ""));
			return;
		case "knowledge.batch":
			ok(await knowledge.batch(request.payload));
			return;
		case "session.task.output":
			if (sessionId === "s-report" && request.payload?.taskId === buildTask.id) {
				ok(await logs.read(deviceId, sessionId, buildTask, request.payload, async () => readFileSync(buildTask.outputFile, "utf8")));
			} else {
				void connection.respond(request.requestId, { success: false, error: { code: "not_found", message: "not_found", retryable: false } }).catch(() => undefined);
			}
			return;
		case "session.activity":
			ok({
				backgroundTasks: [{ id: buildTask.id, kind: "bash", title: "make", status: "running", detail: "Last match" }],
				plan: reviewSession.pendingPlanReview
					? { content: "Review document", pendingRequestId: "plan-1" }
					: { content: "Document approved", status: "approved" },
			});
			return;
		case "session.plan.respond":
			if (request.payload?.requestId === "plan-1" && request.payload?.decision === "approve") {
				reviewSession.pendingPlanReview = false;
				reviewSession.status = "running";
				emitAll(deviceId, "session.state", { status: "running" }, sessionId);
			}
			ok({ responded: true });
			return;
		case "memory.read": {
			const cwd = String(request.payload?.cwd ?? "");
			ok({
				user: { content: workspaceMemory.get("") ?? "Personal" },
				project: { content: workspaceMemory.get(cwd) ?? cwd },
			});
			return;
		}
		case "memory.write":
			workspaceMemory.set(String(request.payload?.cwd ?? ""), String(request.payload?.content ?? ""));
			ok({ saved: true });
			return;
		case "team.catalog": {
			const member = { id: "m", handle: "lead", name: "Lead", isLeader: !teamEdited, bindingKind: "reference", responsibility: "" };
			const expert = { id: "n", handle: "review", name: "Reviewer", isLeader: true, bindingKind: "reference", responsibility: "" };
			ok({
				agents: [{ id: "a", name: "Reviewer", libraryHandle: "review" }],
				teams: [{
					id: "t",
					name: "Review team",
					editableRevision: teamEdited ? 2 : 1,
					maxAutomaticRetries: 2,
					leaderMemberId: teamEdited ? "n" : "m",
					members: teamEdited ? [member, expert] : [member],
				}, ...(createdTeamName ? [{ id: "mobile", name: createdTeamName, editableRevision: 1, maxAutomaticRetries: 2,
					leaderMemberId: "n", members: [expert] }] : [])],
				sessions: [],
			});
			return;
		}
		case "team.session.create":
		case "team.session.get":
			ok({ session: reviewSessionInfo, messages: reviewMessages, activities: [] });
			return;
		case "team.session.send": {
			const ids = request.payload.attachments ?? [];
			const files = ids.map((id) => uploads.get(id));
			if (request.payload.sessionId !== reviewSessionInfo.id ||
				files.some((file) => file?.sessionId !== reviewSessionInfo.id)) {
				ok({ accepted: false });
				return;
			}
			for (const id of ids) uploads.delete(id);
			reviewMessages.push({id: String(reviewMessages.length + 1), role: "user", content: request.payload.text,
				attachmentNames: files.flatMap((file) => file ? [file.name] : [])});
			ok({accepted: true});
			return;
		}
		case "team.manage":
		case "team.members.update": {
			if (request.method === "team.manage" && request.payload.action !== "updateTeam") {
				if (request.payload.action === "createTeam" && request.payload.members[0]?.agentProfileId === "a" &&
					request.payload.members[0].leader && request.payload.maxAutomaticRetries === 2) {
					createdTeamName = request.payload.name;
					ok({ saved: true });
				} else ok({ conflict: true });
				return;
			}
			const change = request.payload;
			if (!("members" in change) || !("expectedRevision" in change)) {
				ok({ conflict: true });
				return;
			}
			const added = change.members[1];
			if (
				!teamEdited &&
				added?.kind === "new" &&
				added.agentProfileId === "a" &&
				added.bindingKind === "reference" &&
				added.leader === true &&
				change.expectedRevision === 1
			) {
				teamEdited = true;
				ok({ saved: true });
			} else {
				ok({ conflict: true });
			}
			return;
		}
		case "batch.options":
			ok({
				models: [{ key: "local/text", name: "Text" }],
				skills: [{ name: "review" }],
				sources: request.payload?.projectId ? ["/Users/dev/docs"] : [],
				configuration: batchConfiguration,
			});
			return;
		case "batch.update":
			if (request.payload.projectId === "batch" && request.payload.updatedAt === batchUpdatedAt) {
				batchConfiguration = request.payload.configuration;
				batchPrompt = request.payload.prompt;
				batchUpdatedAt += 1;
				ok({ projectId: "batch", updatedAt: batchUpdatedAt });
			} else {
				ok({ conflict: true });
			}
			return;
		case "batch.create":
			if (request.payload?.executionMode === "sandbox" && String(request.payload.folders) === "/Users/dev/docs") {
				batchName = String(request.payload.name);
				batchPrompt = request.payload.prompt;
				if (request.payload.configuration) batchConfiguration = request.payload.configuration;
				ok({ projectId: "batch" });
			} else {
				ok({ nameTaken: true });
			}
			return;
		case "batch.list":
			ok({
				projects: batchName ? [{
					id: "batch", name: batchName, prompt: batchPrompt, updatedAt: batchUpdatedAt, executionMode: "sandbox", pending: 1, total: 1,
					tasks: [{ id: "t", name: "docs pending", status: "pending" }],
				}] : [],
			});
			return;
		case "automation.preview":
			ok(previewAutomation(request.payload));
			return;
		case "automation.latest":
			ok({ session: request.payload.id === scheduledExample.id ? sessions.find((s) => s.id === "s-report") ?? null : null });
			return;
		case "automation.list":
			if (request.payload?.watch === true) watchingTasks.add(deviceId);
			ok({ tasks: [{ ...scheduledExample, running: Boolean(currentRun), runId: currentRun }] });
			return;
		case "automation.run": {
			const accepted = request.payload.id === scheduledExample.id && request.payload.updatedAt === scheduledExample.updatedAt && !currentRun;
			if (accepted) {
				currentRun = "manual-1";
				if (watchingTasks.has(deviceId)) emitAll(deviceId, "automation.changed", undefined);
			}
			ok({ accepted });
			return;
		}
		case "automation.abort": {
			const accepted = request.payload?.id === scheduledExample.id && currentRun !== undefined && request.payload.runId === currentRun;
			if (accepted) {
				currentRun = undefined;
				if (watchingTasks.has(deviceId)) emitAll(deviceId, "automation.changed", undefined);
			}
			ok({ accepted });
			return;
		}
		case "automation.retarget":
		case "automation.update":
			if (request.payload?.id !== scheduledExample.id || request.payload.updatedAt !== scheduledExample.updatedAt) {
				ok({ conflict: true });
				return;
			}
			scheduledExample = {
				...scheduledExample,
				...(request.method === "automation.retarget" ? {
					projectCwd: request.payload.projectCwd,
					targetMode: request.payload.target === "fresh" ? "new-session" as const : "same-session" as const,
					boundSessionId: request.payload.target === "existing" ? sessionId : undefined,
				} : {}),
				name: String(request.payload.name),
				prompt: String(request.payload.prompt),
				...(request.payload.timing ? { timing: request.payload.timing, scheduleKind: request.payload.timing.scheduleKind } : {}),
				...(request.payload.agentProfileId === undefined ? {} : {
					agentProfileId: request.payload.agentProfileId ?? undefined,
					agentName: request.payload.agentProfileId === "a" ? "Reviewer" : undefined,
				}),
				...(request.payload.model === undefined ? {} : { model: request.payload.model ?? undefined }),
				updatedAt: scheduledExample.updatedAt + 1,
			};
			ok({ task: scheduledExample });
			return;
		case "automation.project.history": {
			if (request.payload?.projectCwd !== scheduledExample.projectCwd) {
				ok({ records: [], hasMore: false });
				return;
			}
			const second = request.payload.before === "first-report";
			ok({
				records: second
					? [{ id: "other-report", taskName: "Link audit", startedAt: 80000, status: "success", sessionId: "s-docs" }]
					: [{ id: "first-report", taskName: scheduledExample.name, startedAt: 123456, status: "failed", sessionId: "s-report" }],
				hasMore: !second,
			});
			return;
		}
		case "automation.history":
			ok({
				records: [
					{ id: "r1", startedAt: 123456, status: "failed", error: "Review limit reached", sessionId: "s-report", durationMs: 61000 },
					{ id: "r2", startedAt: 80000, status: "success", durationMs: 321, notificationFailed: true },
					{ id: "r3", startedAt: 1000, status: "missed", missedCount: 2, missedUntil: 61000 },
				],
				hasMore: false,
			});
			return;
		case "automation.bind": {
			const target = sessions.find((s) => s.id === sessionId && s.projectCwd === request.payload.projectCwd && s.canBindAutomation === true);
			if (!target) {
				void connection.respond(request.requestId, { success: false, error: { code: "forbidden", message: "unavailable", retryable: false } });
				return;
			}
			ok({ task: {
				model: request.payload.model,
				scheduleKind: request.payload.scheduleKind, timing: rc.readAutomationTiming(request.payload),
				id: "bound", name: request.payload.name, prompt: request.payload.prompt, targetMode: "same-session", boundSessionId: target.id,
				projectCwd: target.projectCwd, projectName: target.projectName, scheduleSummary: "Daily", enabled: request.payload.enabled ?? true, updatedAt: Date.now(),
			} });
			return;
		}
		case "automation.dedicate":
			ok({ task: {
				id: "dedicated", name: request.payload.name, prompt: request.payload.prompt, enabled: request.payload.enabled ?? true, updatedAt: Date.now(),
				projectCwd: request.payload.projectCwd ?? conversationCwd, targetMode: "same-session",
				scheduleKind: request.payload.scheduleKind, timing: rc.readAutomationTiming(request.payload),
				agentProfileId: request.payload.agentProfileId, model: request.payload.model, scheduleSummary: "Daily",
			} });
			return;
		case "automation.create":
			ok({ task: {
				agentProfileId: request.payload.agentProfileId,
				agentName: request.payload.agentProfileId === "a" ? "Reviewer" : undefined,
				model: request.payload.model,
				scheduleKind: request.payload.scheduleKind, timing: rc.readAutomationTiming(request.payload),
				id: "weekly",
				createdAt: Date.now(),
				...(request.payload?.scheduleKind === "once" && request.payload.enabled !== false
					? { nextRunAt: request.payload.at }
					: {}),
				enabled: request.payload.enabled ?? true,
				prompt: request.payload.prompt,
				name: String(request.payload?.name),
				scheduleSummary: request.payload?.scheduleKind === "once" && Number(request.payload.at) > Date.now()
					? "Once " + String(request.payload.projectCwd)
					: "Days " + String(request.payload?.weekdays),
			} });
			return;
		case "project.catalog":
			ok({
				version: String(projectRevision),
				projects: [phoneProject],
				job: exported ? { id: "export-1", kind: "export", status: "done", name: phoneProject.name } : undefined,
			});
			return;
		case "project.manage": {
			const { version, action } = request.payload;
			if (version !== String(projectRevision)) return ok({ status: "conflict" });
			if (action === "export" && request.payload.projectId === phoneProject.id) {
				exported = true;
				return ok({ status: "pending" });
			}
			if (action !== "rename" || request.payload.projectId !== phoneProject.id || !request.payload.name)
				return ok({ status: "invalid" });
			projectRevision++;
			phoneProject = { ...phoneProject, name: request.payload.name };
			ok({ status: "saved" });
			return;
		}
		case "project.git.branches":
			if (request.payload.projectId !== phoneProject.id) return ok({ status: "missing" });
			ok({
				status: "ready",
				git: {
					version: String(gitRevision),
					current: "main",
					branches: ["main", "task"],
					dirty: gitRevision < 3,
					hasHead: true,
					canCommit: gitRevision === 2,
					truncated: false,
					changes:
						gitRevision === 3
							? []
							: [
									{
										path: "docs.md",
										status: gitRevision === 1 ? " M" : "M ",
										canStage: gitRevision === 1,
										canUnstage: gitRevision === 2,
									},
								],
					worktrees: [{ id: "tree", name: "task", snapshot: false, undoable: false }],
					job: prRequested ? { id: "pr-1", kind: "pullRequest", status: "declined" } : undefined,
				},
			});
			return;
		case "project.git.change": {
			const { version, projectId, action } = request.payload;
			if (projectId !== phoneProject.id || version !== String(gitRevision)) return ok({ status: "conflict" });
			if (action === "pullRequest" && request.payload.number === 42) {
				prRequested = true;
				return ok({ status: "pending" });
			}
			if (action === "preview" && request.payload.path === "docs.md")
				return ok({
					status: "preview",
					diff: { path: request.payload.path, staged: "", unstaged: "+docs", binary: false, truncated: false },
				});
			if (
				(action === "stage" && request.payload.path === "docs.md" && gitRevision === 1) ||
				(action === "commit" && request.payload.message === "Docs" && gitRevision === 2)
			) {
				gitRevision++;
				return ok({ status: "saved" });
			}
			if (action === "chat" && request.payload.worktreeId === "tree") {
				const session = {
					...searchSession,
					id: "s-worktree",
					status: "idle",
					title: "Task",
					worktree: { branch: "task" },
				};
				sessions.unshift(session);
				histories.set(session.id, []);
				return ok({ status: "session", session });
			}
			ok({ status: "invalid" });
			return;
		}
		case "project.list": {
			const count = (cwd: string) => sessions.filter((entry) => entry.projectCwd === cwd).length;
			ok({
				projects: [
					{ cwd: conversationCwd, name: "对话", kind: "conversation", sessionCount: count(conversationCwd) },
					...projects.map((project) => ({ ...project, kind: "project", sessionCount: count(project.cwd) })),
				],
			});
			return;
		}
		case "session.agents":
			ok({ agents: [{ id: "a", name: "Reviewer", description: "Review code", libraryHandle: "review" }] });
			return;
		case "session.agent.create":
		case "session.create": {
			const project = projects.find((entry) => entry.cwd === request.payload?.projectCwd);
			const session = { id: `s-${rc.randomToken(6)}`, projectCwd: project?.cwd ?? conversationCwd, projectName: project?.name ?? "对话", title: "", updatedAt: Date.now(), status: "idle", live: true };
			sessions.unshift(session);
			histories.set(session.id, []);
			if (request.method === "session.agent.create") {
				const agentProfileId = request.payload.agentProfileId;
				if (agentProfileId === "a") expertChats.set(session.id, "Reviewer");
				ok({ session, agentProfileId: agentProfileId === "a" ? "a" : "unexpected" });
			} else ok({ session });
			emitAll(deviceId, "session.list", { sessions });
			return;
		}
		case "session.open":
			if (workspaceFixture && sessionId === searchSession.id) {
				ok({ session: searchSession, state: { status: searchSession.status, queue } });
				return;
			}
			if (workspaceFixture && sessionId === reviewSession.id) {
				ok({ session: reviewSession, state: reviewSession });
				return;
			}
			ok({ session: sessions.find((entry) => entry.id === sessionId), state: { status: "idle" } });
			// `ASTRAVIA_INTEROP_STREAM_ON_OPEN=<session>` starts a reply there a moment after the phone
			// opens it, for timing how the chat scrolls while it streams.
			if (sessionId === process.env.ASTRAVIA_INTEROP_STREAM_ON_OPEN && !streamedOnOpen) {
				streamedOnOpen = true;
				setTimeout(() => void streamReply(deviceId, sessionId, "继续排查"), 2_000);
			}
			return;
		case "session.history": {
			if (workspaceFixture && sessionId === searchSession.id) {
				ok({ entries: [{ kind: "user", id: "needle", text: "A needle in the history", at: 1 }], state: { status: searchSession.status, queue } });
				return;
			}
			if (workspaceFixture && sessionId === reviewSession.id) {
				ok({ entries: [], state: reviewSession });
				return;
			}
			const session = sessions.find((entry) => entry.id === sessionId);
			const page = pageTranscript(histories.get(sessionId) ?? [], request.payload ?? {});
			console.info(`[interop] history ${sessionId} before=${request.payload?.before ?? "-"} → ${page.entries.length}${page.hasMore ? " +more" : ""}`);
			// `ASTRAVIA_INTEROP_OLDER_DELAY=<ms>` answers older pages late, like a slow link would.
			const lag = request.payload?.before ? Number(process.env.ASTRAVIA_INTEROP_OLDER_DELAY ?? 0) : 0;
			setTimeout(() => ok({ entries: page.entries, hasMore: page.hasMore, state: { status: session?.status ?? "idle", ...modelState(sessionId), ...(sessionId === "s-build" ? {queue: buildQueue} : {}), pendingQuestion: pendingQuestions.get(sessionId) } }), lag);
			return;
		}
		case "session.prompt.recalled": {
			const { draftId, text } = request.payload;
			ok(await drafts.send({ deviceId, sessionKey: sessionId }, draftId, text, async (prompt: {text:string; attachments?: {path:string}[]; context?: readonly {content:unknown}[]}) => {
				if (prompt.attachments?.[0]?.path !== recovered.attachments[0].path || prompt.context?.[0]?.content !== "attached capture") throw new Error("Incomplete draft");
				return {accepted: true, queued: true, queue: { paused: false, entries: [
					{id: "requeued", behavior: "followUp", kind: "message", displayText: prompt.text},
				] }};
			}));
			return;
		}
		case "session.prompt": {
			if (request.payload?.text === "review report access") {
				pendingApproval = true;
				ok({ accepted: true });
				approvalRevision++;
				emitAll(deviceId, "device.status", deviceStatus());
				return;
			}
			if (workspaceFixture && sessionId === searchSession.id && request.payload?.streamingBehavior === "followUp") {
				if (rejectFirstFollowUp) {
					rejectFirstFollowUp = false;
					ok({ accepted: false });
					return;
				}
				queued.push({
					id: `q${queued.length + 1}`,
					kind: "message",
					behavior: "followUp",
					displayText: String(request.payload.text),
				});
				ok({ accepted: true, queued: true, queue });
				return;
			}
			const ids: string[] = Array.isArray(request.payload?.attachments) ? request.payload.attachments : [];
			const attached = ids.map((id) => uploads.get(id));
			if (attached.some((upload) => !upload || upload.sessionId !== sessionId)) {
				void connection.respond(request.requestId, { success: false, error: { code: "not_found", message: "unknown upload", retryable: false } }).catch(() => undefined);
				return;
			}
			const references = request.payload?.references
				? await remoteFileReferences.resolve(realFilesCwd, request.payload.references)
				: [];
			for (const id of ids) uploads.delete(id);
			ok({ accepted: true });
			const files = references
				.map((ref: { path: string }) => ` [${path.relative(realFilesCwd, ref.path)}]`)
				.join("");
			const note =
				files +
				(attached.length
					? `（附件：${attached.map((upload) => `${upload?.name} ${upload?.bytes}B`).join("、")}）`
					: "");
			const text = String(request.payload?.text ?? "");
			if (text.includes("模拟报错")) void failReply(deviceId, sessionId, text);
			else void streamReply(deviceId, sessionId, text, (expertChats.get(sessionId) ?? "") + note);
			return;
		}
		case "team.session.upload":
		case "session.upload": {
			const bytes = Buffer.from(String(request.payload?.data ?? ""), "base64").byteLength;
			const uploadId = `up-${rc.randomToken(6)}`;
			uploads.set(uploadId, { sessionId, name: String(request.payload?.name ?? ""), bytes });
			ok({ uploadId });
			return;
		}
		case "automation.models":
		case "model.list":
			ok({ models });
			return;
		case "skill.list": {
			const skills: Array<Record<string, string>> = [
				{ name: "frontend-design", alias: "前端设计", description: "生成有设计感的页面与组件", type: "skill", source: "builtin" },
				{ name: "pdf", description: "读取、合并、拆分 PDF", type: "skill", source: "user" },
				{ name: "weekly-report", alias: "周报", description: "按模板整理本周进展", type: "scene", source: "scene" },
			];
			if (typeof request.payload?.cwd === "string") {
				skills.push({ name: "release", description: "本项目的发版步骤", type: "skill", source: "project" });
			}
			ok({ skills });
			return;
		}
		case "session.configure": {
			const next = { ...settingsFor(sessionId) };
			if (typeof request.payload?.modelKey === "string") next.modelKey = request.payload.modelKey;
			if (typeof request.payload?.thinkingLevel === "string") next.thinkingLevel = request.payload.thinkingLevel;
			settings.set(sessionId, next);
			const state = { status: sessions.find((entry) => entry.id === sessionId)?.status ?? "idle", ...modelState(sessionId) };
			ok({ state });
			emitAll(deviceId, "session.state", state, sessionId);
			return;
		}
		case "session.rename":
		case "session.pin": {
			const session = sessions.find((entry) => entry.id === sessionId);
			if (!session) {
				void connection.respond(request.requestId, { success: false, error: { code: "not_found", message: "Desktop session was not found", retryable: false } }).catch(() => undefined);
				return;
			}
			if (request.method === "session.rename" && request.payload.title.trim())
				session.title = request.payload.title.trim();
			if (request.method === "session.pin") {
				if (request.payload.pinned) session.pinnedAt = Date.now();
				else delete session.pinnedAt;
			}
			ok({ session });
			emitAll(deviceId, "session.list", { sessions });
			return;
		}
		case "session.delete": {
			const index = sessions.findIndex((entry) => entry.id === sessionId);
			if (index >= 0) sessions.splice(index, 1);
			histories.delete(sessionId);
			ok({ deleted: true });
			emitAll(deviceId, "session.list", { sessions });
			return;
		}
		case "session.respond":
			ok({ responded: true });
			pendingQuestions.delete(sessionId);
			emitAll(deviceId, "session.input", { kind: "resolved", requestId: request.payload?.requestId }, sessionId);
			void (async () => {
				await delay(60);
				const entries = histories.get(sessionId) ?? [];
				const last = entries[entries.length - 1] as { kind?: string; text?: string } | undefined;
				const answers: Array<{ answers?: string[] }> = Array.isArray(request.payload?.answers) ? request.payload.answers : [];
				const chosen = answers.map((answer) => (answer.answers ?? []).join("、")).filter(Boolean).join("；");
				const reply = `\n\n你的选择：${chosen || "无"}\n\n好的，已按你的选择继续。`;
				if (last?.kind === "assistant") last.text += reply;
				emitAll(deviceId, "session.message", { kind: "assistant_delta", text: reply }, sessionId);
				emitAll(deviceId, "session.message", { kind: "turn_end", at: Date.now() }, sessionId);
				emitAll(deviceId, "session.state", { status: "completed", ...modelState(sessionId) }, sessionId);
				const session = sessions.find((entry) => entry.id === sessionId);
				if (session) session.status = "completed";
			})();
			return;
		case "session.abort":
			ok({ aborted: true });
			emitAll(deviceId, "session.state", { status: "aborted" }, sessionId);
			return;
		case "project.git.status":
			ok({ isRepo: true, branch: "test", entries: [{ path: editedFile.path, status: "MM" }], truncated: true });
			return;
		case "project.git.diff":
			ok({ path: editedFile.path, staged: "+Index change", unstaged: "+" + editedFile.text, binary: false, truncated: false });
			return;
		case "file.manage":
			ok(await management.run(realFilesCwd, request.payload, () => {}));
			return;
		case "file.edit":
			if (workspaceFixture && request.payload?.path === editedFile.path) ok({ text: editedFile.text, version: editedFile.version });
			else ok({});
			return;
		case "file.save": {
			if (conflictOnFirstSave) {
				conflictOnFirstSave = false;
				editedFile.version = "b".repeat(64);
				editedFile.text = "Elsewhere";
			}
			if (!workspaceFixture || request.payload?.path !== editedFile.path || request.payload?.version !== editedFile.version) {
				void connection.respond(request.requestId, { success: false, error: { code: "file_changed", message: "changed", retryable: false } }).catch(() => undefined);
				return;
			}
			editedFile.text = String(request.payload.text);
			editedFile.version = "c".repeat(64);
			ok({ version: editedFile.version });
			return;
		}
		case "file.list":
		case "file.stat":
		case "file.read": {
			if (workspaceFixture && request.payload?.path === editedFile.path && request.method !== "file.list") {
				const data = Buffer.from(editedFile.text);
				if (request.method === "file.stat") ok({ file: { name: editedFile.path, path: editedFile.path, mimeType: "text/plain", size: data.length, modifiedAt: 1 } });
				else ok({ data: data.toString("base64"), offset: 0, totalSize: data.length, modifiedAt: 1, mimeType: "text/plain" });
				return;
			}
			const serve = request.method === "file.list" ? remoteFiles.list : request.method === "file.stat" ? remoteFiles.stat : remoteFiles.read;
			serve.call(remoteFiles, realFilesCwd, request.payload).then(ok, (error: { code?: string; message?: string }) => {
				const code = error.code ?? "internal_error";
				void connection.respond(request.requestId, { success: false, error: { code, message: error.message ?? code, retryable: false } }).catch(() => undefined);
			});
			return;
		}
		case "diagnostics.snapshot":
			ok({ deviceName: desktopName, lanEndpoints: [`127.0.0.1:${lanPort}`], relayEnabled: true, runningSessionCount: 1, liveSessionCount: 1 });
			return;
		default:
			ok({});
	}
}

function attach(deviceId: string, connection: Connection): void {
	connection.onEvent((event: any) => {
		if (event.type === "state") console.info(`[interop] ${new Date().toISOString().slice(11, 23)} ${deviceId.slice(0, 6)} link ${event.state}`);
		if (event.type === "error") console.info(`[interop] ${deviceId.slice(0, 6)} error ${event.error.code}: ${event.error.message}`);
		if (event.type === "remote-request") {
			void handleRequest(deviceId, connection, event.request).catch((error: unknown) =>
				connection.respond(event.request.requestId, { success: false, error: toRemoteError(error) }),
			);
		}
		if (event.type === "state" && event.state === "online") {
			links.add(connection);
			emitAll(deviceId, "device.status", deviceStatus());
		}
		if (event.type === "state" && (event.state === "closed" || event.state === "failed" || event.state === "reconnecting")) {
			links.delete(connection);
			if (!links.size) terminals.forgetDevice(deviceId);
		}
	});
}

// ---- LAN server (real desktop implementation) ------------------------------------------
const lan = new DesktopRemoteLanServer({
	identity,
	deviceId: "interop-desktop",
	deviceName: desktopName,
	lookupDevice: (id: string) => devices.get(id),
	onDeviceHello: (device: { id: string; mobileIdentityKey?: string }, hello: { identityKey: string }) => {
		const stored = devices.get(device.id);
		// UI tests launch a brand-new phone per test with the same invite; let it take the pairing over.
		const repin = process.env.ASTRAVIA_INTEROP_REPIN === "1";
		if (!repin && stored?.mobileIdentityKey && stored.mobileIdentityKey !== hello.identityKey) return { kind: "reject", reason: "peer identity does not match the pinned key" };
		if (stored) stored.mobileIdentityKey = hello.identityKey;
		return { kind: "approve" };
	},
	onManualHello: async (_hello: unknown, code: string) => {
		console.info(`[interop] manual pairing, verification code ${code}; auto-approving`);
		await delay(300);
		return true;
	},
	onAccepted: (kind: { type: string; id?: string }, link: { connection: Connection }) => {
		if (kind.type === "device" && kind.id) {
			attach(kind.id, link.connection);
			return;
		}
		link.connection.onEvent((event: any) => {
			if (event.type !== "state" || event.state !== "online") return;
			const device = addDevice();
			void link.connection.emitEvent("device.paired", {
				pairingId: device.id,
				mobileSecret: device.mobileSecret,
				desktopName,
				lanEndpoints: [`127.0.0.1:${lanPort}`],
				relayBaseUrl: `ws://127.0.0.1:${relayPort}`,
			});
		});
	},
	journalFor,
});
const boundPort = await lan.start(lanPort);

// ---- Relay side ------------------------------------------------------------------------
const primary = addDevice();
async function connectRelay(deviceId: string, secret: string): Promise<void> {
	const transport = new rc.WebSocketRemoteTransport(rc.relayControlUrl(`ws://127.0.0.1:${relayPort}`, deviceId, "desktop"), {
		peerCredentialHash: rc.sha256Hex(secret),
		createSocket: createDesktopWebSocketFactory(),
		keepaliveIntervalMs: 20_000,
	});
	const connection = new rc.RemoteConnection(transport, {
		role: "desktop",
		deviceId: "interop-desktop",
		deviceName: desktopName,
		capabilities: { chat: true, sessionRead: true },
		identity,
		journal: journalFor(deviceId),
	});
	attach(deviceId, connection);
	connection.onEvent((event: any) => {
		if (event.type === "state" && (event.state === "reconnecting" || event.state === "failed")) {
			setTimeout(() => void connectRelay(deviceId, secret), 300);
		}
	});
	await connection.connect();
}
await connectRelay(primary.id, primary.mobileSecret);

// `ASTRAVIA_INTEROP_ASK_AFTER_MS=<ms>` has the running build session ask a question that long after
// start, so the phone can be sent to the background first and show its notification.
const askAfterMs = Number(process.env.ASTRAVIA_INTEROP_ASK_AFTER_MS ?? 0);
if (askAfterMs > 0) {
	setTimeout(() => {
		const sessionId = "s-build";
		const request = {
			requestId: `q-${Date.now()}`,
			questions: [{ question: "签名证书过期了，要用新证书重新打包吗？", header: "确认", options: [{ label: "重新打包", description: "" }, { label: "先停下", description: "" }] }],
		};
		pendingQuestions.set(sessionId, request);
		const session = sessions.find((entry) => entry.id === sessionId);
		if (session) Object.assign(session, { status: "waiting_input", updatedAt: Date.now() });
		emitAll(primary.id, "session.input", { kind: "question", request }, sessionId);
		emitAll(primary.id, "session.state", { status: "waiting_input", ...modelState(sessionId), pendingQuestion: request }, sessionId);
		console.info(`[interop] ${sessionId} asked a question`);
	}, askAfterMs);
}

const invite = rc.buildPairingUri({
	version: 2,
	pairingId: primary.id,
	mobileSecret: primary.mobileSecret,
	desktopIdentityKey: rc.toBase64Url(identity.publicKey),
	desktopName,
	lanEndpoints: [`127.0.0.1:${boundPort}`],
	relayBaseUrl: `ws://127.0.0.1:${relayPort}`,
});
const relayOnly = addDevice();
await connectRelay(relayOnly.id, relayOnly.mobileSecret);
const relayOnlyInvite = rc.buildPairingUri({
	version: 2,
	pairingId: relayOnly.id,
	mobileSecret: relayOnly.mobileSecret,
	desktopIdentityKey: rc.toBase64Url(identity.publicKey),
	desktopName,
	lanEndpoints: ["127.0.0.1:1"],
	relayBaseUrl: `ws://127.0.0.1:${relayPort}`,
});

// Its own phone, so reading files through the relay does not share a pairing with the tests above.
const filesDevice = addDevice();
await connectRelay(filesDevice.id, filesDevice.mobileSecret);
const filesInvite = rc.buildPairingUri({
	version: 2,
	pairingId: filesDevice.id,
	mobileSecret: filesDevice.mobileSecret,
	desktopIdentityKey: rc.toBase64Url(identity.publicKey),
	desktopName,
	lanEndpoints: ["127.0.0.1:1"],
	relayBaseUrl: `ws://127.0.0.1:${relayPort}`,
});

writeFileSync(infoFile, JSON.stringify({ lanPort: boundPort, relayPort, invite, relayOnlyInvite, filesInvite }, null, 2));
console.info(`[interop] LAN ws://127.0.0.1:${boundPort}  relay ws://127.0.0.1:${relayPort}`);
console.info(`[interop] invite ${invite}`);

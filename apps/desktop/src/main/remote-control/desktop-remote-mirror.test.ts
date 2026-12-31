import { mkdtemp, readFile, rm, truncate, writeFile } from "node:fs/promises";
import { tmpdir } from "node:os";
import { join } from "node:path";
import type { Message } from "@astravia/ai";
import type { CodingAgentGoalSnapshot, CodingAgentGoalState } from "@astravia/coding-agent/session-extensions";
import type { RemoteEventName, RemoteRequest, RemoteSessionDiagnostics } from "@astravia/remote-control";
import type {
	HistoryEntry,
	PromptAttachmentRef,
	PromptRequest,
	RuntimeSessionQueueStateView,
	SessionEvent,
	SessionStateSnapshot,
	SettingsPatch,
} from "@astravia/runtime-core";
import {
	applyConversationDocumentCommand,
	type ConversationDocument,
	createEmptyConversationDocument,
	projectConversationDocumentHistory,
	selectConversationDocumentModelMessages,
} from "@astravia/runtime-core/conversation";
import { describe, expect, it, vi } from "vitest";
import { ATTACHMENT_ONLY_PROMPT_TEXT } from "../../renderer/shared/conversation/attachment-only-text.js";
import type { DesktopSessionHistoryInfo } from "../../shared/session-access.js";
import type { DesktopConversationSession } from "../conversations/desktop-conversation-service.js";
import { DesktopMcpElicitationBroker } from "../conversations/mcp-elicitation-broker.js";
import { DesktopPlanReviewBroker } from "../conversations/plan-review-broker.js";
import { DesktopSandboxAuthorizationBroker } from "../conversations/sandbox-authorization-broker.js";
import { DesktopUserQuestionBroker } from "../conversations/user-question-broker.js";
import { TerminalService } from "../terminal/terminal-service.js";
import {
	DesktopRemoteMirror,
	type DesktopRemoteMirrorOptions,
	type RemoteMirrorConversations,
	type RemoteMirrorRuntime,
} from "./desktop-remote-mirror.js";
import { RemoteApprovalInbox } from "./remote-approvals.js";
import { conversationHtml } from "./remote-conversation-html.js";
import { RemoteOperationError } from "./remote-error-mapping.js";
import { RemoteQueueDrafts } from "./remote-queue-drafts.js";
import { RemoteSessionTagStore } from "./remote-session-tags.js";
import { RemoteSessionTerminals } from "./remote-session-terminals.js";
import { keyForPath } from "./remote-transcript.js";

interface Emitted {
	readonly name: RemoteEventName;
	readonly payload?: unknown;
	readonly sessionId?: string;
}

const CONVERSATION_CWD = "/home/me/.astravia/conversation";
const PROJECT_CWD = "/home/me/project";
const CONVERSATION_PATH = `${CONVERSATION_CWD}/.astravia/sessions/chat.jsonl`;
const PROJECT_PATH = `${PROJECT_CWD}/.astravia/sessions/work.jsonl`;

class FakeRuntime implements RemoteMirrorRuntime {
	resolveSessionAccess = vi.fn<RemoteMirrorRuntime["resolveSessionAccess"]>(async () => ({
		readHistory: true,
		resume: true,
		rename: true,
		delete: true,
	}));
	readSessionDocument = vi.fn<RemoteMirrorRuntime["readSessionDocument"]>();
	navigateForEdit = vi.fn<RemoteMirrorRuntime["navigateForEdit"]>(async () => ({ cancelled: false, text: "initial" }));
	switchBranch = vi.fn<RemoteMirrorRuntime["switchBranch"]>(async (_, leafId) => ({ leafId }));
	deleteMessage = vi.fn<RemoteMirrorRuntime["deleteMessage"]>();
	forkSession = vi.fn<RemoteMirrorRuntime["forkSession"]>(async () => ({
		path: `${PROJECT_PATH}-fork`,
		text: "initial",
	}));
	readonly handlers = new Map<string, Set<(event: SessionEvent) => void>>();
	readonly runningHandlers = new Set<(path: string, running: boolean, sessionId?: string) => void>();
	readonly messages = new Map<string, Message[]>();
	readonly paths = new Map<string, string>();
	readonly streaming = new Set<string>();
	readonly aborted: string[] = [];
	readonly running = new Set<string>();
	readonly settings: Array<{ sessionId: string; patch: SettingsPatch }> = [];
	model = { provider: "anthropic", id: "claude-fable-5-1", name: "Claude Fable 5.1" };
	thinkingLevel = "off";

	getState(sessionId: string): SessionStateSnapshot {
		return {
			sessionId,
			thinkingLevel: this.thinkingLevel,
			executionMode: "sandbox",
			isStreaming: this.streaming.has(sessionId),
			messageCount: this.messages.get(sessionId)?.length ?? 0,
			contextPercent: 12,
			contextWindow: 200_000,
			activeToolNames: [],
			model: this.model as unknown as SessionStateSnapshot["model"],
		};
	}
	subscribe(sessionId: string, handler: (event: SessionEvent) => void): () => void {
		const set = this.handlers.get(sessionId) ?? new Set();
		set.add(handler);
		this.handlers.set(sessionId, set);
		return () => set.delete(handler);
	}
	emit(sessionId: string, event: Partial<SessionEvent> & { type: string }): void {
		for (const handler of this.handlers.get(sessionId) ?? []) handler({ sessionId, ...event } as SessionEvent);
	}
	getMessages(sessionId: string): Message[] {
		return this.messages.get(sessionId) ?? [];
	}
	getFullHistory(sessionId: string): HistoryEntry[] {
		return this.getMessages(sessionId).map((message) => ({ type: "message", message }) as HistoryEntry);
	}
	readSessionHistoryFromFile(): { history: HistoryEntry[] } {
		return { history: [] };
	}
	getRunningSessionPaths(): string[] {
		return [...this.running];
	}
	onRunningChanged(handler: (path: string, running: boolean, sessionId?: string) => void): () => void {
		this.runningHandlers.add(handler);
		return () => this.runningHandlers.delete(handler);
	}
	setRunning(path: string, sessionId: string, running: boolean): void {
		if (running) this.running.add(path);
		else this.running.delete(path);
		for (const handler of this.runningHandlers) handler(path, running, sessionId);
	}
	getSessionPath(sessionId: string): string | undefined {
		return this.paths.get(sessionId);
	}
	async abort(sessionId: string): Promise<void> {
		this.aborted.push(sessionId);
	}
	queue: RuntimeSessionQueueStateView = { paused: false, entries: [] };
	getQueueState = () => this.queue;
	peekQueuedMessage = vi.fn<RemoteMirrorRuntime["peekQueuedMessage"]>(() => null);
	queuePromptIfRunning = vi.fn<RemoteMirrorRuntime["queuePromptIfRunning"]>(async (_id, prompt) => {
		const behavior = prompt.streamingBehavior ?? "followUp";
		this.queue = { paused: false, entries: [{ id: "q", kind: "message", behavior, displayText: prompt.text }] };
		return { status: "queued", behavior, pendingCount: 1, id: "q" };
	});
	reorderQueuedMessages = vi.fn((_sessionId: string, ids: readonly string[]) => {
		const { entries } = this.queue;
		this.queue = {
			...this.queue,
			entries: [
				...entries.filter((item) => item.behavior === "steer"),
				...ids.map((id) => entries.find((item) => item.id === id)!),
			],
		};
	});
	removeQueuedMessage = vi.fn(() => {
		this.queue = { paused: false, entries: [] };
		return true;
	});
	guideQueuedMessage = vi.fn(async () => {
		this.queue = {
			paused: false,
			entries: this.queue.entries.map((item) => ({ ...item, behavior: "steer" as const })),
		};
		return "promoted" as const;
	});
	resumeQueue = vi.fn(async () => {
		this.queue = { ...this.queue, paused: false };
	});
	retry?: (sessionId: string) => Promise<void>;
	queueSessionContextCompaction?: (sessionId: string) => unknown;
	invokeSessionExtension?: RemoteMirrorRuntime["invokeSessionExtension"];
	invokeSessionExtensionSync?: RemoteMirrorRuntime["invokeSessionExtensionSync"];
	readSessionAvailableModels() {
		return [
			{
				provider: "anthropic",
				id: "claude-fable-5-1",
				name: "Claude Fable 5.1",
				api: "anthropic-messages",
				reasoning: true,
				input: ["text", "image"],
			},
			{
				provider: "zai",
				id: "glm-5",
				name: "GLM 5",
				api: "zai-openai-completions",
				reasoning: true,
				input: ["text"],
			},
			{ provider: "local", id: "tiny", name: "", api: "openai-completions", reasoning: false, input: ["text"] },
		] as never;
	}
	async updateSettings(sessionId: string, patch: SettingsPatch): Promise<void> {
		this.settings.push({ sessionId, patch });
		if (patch.modelKey) {
			const [provider, id] = patch.modelKey.split("/");
			this.model = { provider: provider ?? "", id: id ?? "", name: id ?? "" };
		}
		if (patch.thinkingLevel) this.thinkingLevel = patch.thinkingLevel;
	}
}

function harness(
	overrides: Partial<
		Pick<
			DesktopRemoteMirrorOptions,
			| "projectManagement"
			| "settings"
			| "terminals"
			| "exportHtml"
			| "approvalInbox"
			| "deviceStatus"
			| "searchSessions"
			| "sessionTags"
			| "automations"
			| "emitTo"
			| "memory"
			| "files"
			| "knowledge"
			| "sessionAgents"
			| "teams"
			| "batchTasks"
			| "listProjects"
			| "uninstallSkill"
			| "toggleSkill"
			| "installSkill"
			| "planReviews"
			| "gitStatus"
			| "gitDiff"
			| "goals"
			| "fileReferences"
			| "fileManagement"
			| "fileEditor"
			| "archives"
			| "worktrees"
			| "spaces"
		>
	> = {},
	extraCount = 0,
) {
	const runtime = new FakeRuntime();
	const broker = new DesktopUserQuestionBroker();
	const emitted: Emitted[] = [];
	const prompts: Array<{
		sessionId: string;
		text: string;
		attachments?: PromptAttachmentRef[];
		promptRef?: PromptRequest["promptRef"];
	}> = [];
	const uploads: Array<{ sessionKey: string; kind: string; name: string; bytes: number }> = [];
	const sessionIds = new Map<string, string>([
		[CONVERSATION_PATH, "rt-chat"],
		[PROJECT_PATH, "rt-work"],
	]);
	for (const [path, id] of sessionIds) runtime.paths.set(id, path);
	const names = new Map<string, string>();
	const deleted = new Set<string>();
	const unreadableProjects = new Set<string>();
	const pins = new Map<string, number>();
	const pinListeners = new Set<() => void>();
	const catalogListeners = new Set<() => void>();
	const entries = (cwd: string): DesktopSessionHistoryInfo[] =>
		listedEntries(cwd)
			.filter((entry) => !deleted.has(entry.path))
			.map((entry) => (names.has(entry.path) ? { ...entry, name: names.get(entry.path) } : entry));
	const listedEntries = (cwd: string): DesktopSessionHistoryInfo[] =>
		cwd === CONVERSATION_CWD
			? [
					{
						id: "chat",
						path: CONVERSATION_PATH,
						// Each conversation session runs in its own workspace under the root.
						cwd: `${CONVERSATION_CWD}/chat`,
						name: "整理周报",
						firstMessage: "帮我整理周报",
						modifiedAt: 200,
						lastMessagePreview: "已完成",
						access: { readHistory: true, resume: true, rename: true, delete: true },
					},
				]
			: cwd === PROJECT_CWD
				? [
						{
							id: "work",
							path: PROJECT_PATH,
							cwd: PROJECT_CWD,
							firstMessage: "修复登录页 bug",
							modifiedAt: 100,
							access: { readHistory: true, resume: true, rename: true, delete: true },
						},
					]
				: [];
	const open = async (path: string): Promise<DesktopConversationSession> => ({
		sessionId: sessionIds.get(path) ?? "rt-new",
		sessionPath: path,
		cwd: path.startsWith(PROJECT_CWD) ? PROJECT_CWD : CONVERSATION_CWD,
		listCwd: path.startsWith(PROJECT_CWD) ? PROJECT_CWD : CONVERSATION_CWD,
		source: "interactive",
	});
	const createdProfiles: Array<string | undefined> = [];
	const skillScopes: Array<string | undefined> = [];
	const fileCalls: Array<{ method: string; cwd: string; payload: unknown }> = [];
	const promptOutcome = vi.fn<RemoteMirrorConversations["promptInteractiveSession"]>(async () => ({
		status: "completed",
	}));
	const mirror = new DesktopRemoteMirror({
		queueDrafts: new RemoteQueueDrafts(),
		runtime,
		conversations: {
			listSessions: async (cwd) => {
				if (unreadableProjects.has(cwd)) throw new Error("Cannot read project");
				const rows = entries(cwd);
				const first = rows[0];
				if (first && cwd === CONVERSATION_CWD) {
					for (let n = 1; n <= extraCount; n++) {
						rows.push({ ...first, path: first.path + n, id: `chat${n}`, modifiedAt: 200 });
					}
				}
				return rows;
			},
			openSession: open,
			createSession: async (config) => {
				createdProfiles.push(config?.agentProfileId);
				const path = `${config?.cwd ?? CONVERSATION_CWD}/.astravia/sessions/new.jsonl`;
				runtime.paths.set("rt-new", path);
				return { ...(await open(path)), agentProfileId: config?.agentProfileId };
			},
			promptInteractiveSession: async (sessionId, prompt) => {
				prompts.push({
					sessionId,
					text: prompt.text,
					...(prompt.attachments ? { attachments: prompt.attachments } : {}),
					...(prompt.promptRef ? { promptRef: prompt.promptRef } : {}),
				});
				return promptOutcome(sessionId, prompt);
			},
		},
		questions: broker,
		listProjects: async () => [{ cwd: PROJECT_CWD, name: "project" }],
		listSkills: async (cwd) => {
			skillScopes.push(cwd);
			return [{ name: "pdf", description: "PDF", type: "skill", source: "builtin" }];
		},
		conversationCwd: CONVERSATION_CWD,
		conversationLabel: "对话",
		isConversationCwd: (cwd) => cwd.startsWith(CONVERSATION_CWD),
		emitTo: async () => {},
		emit: async (name, payload, sessionId) => {
			emitted.push({ name, payload, sessionId });
		},
		deviceStatus: () => ({
			fileWrite: true,
			gitDiff: true,
			deviceName: "MacBook",
			lanEndpoints: [],
			relayEnabled: true,
			runningSessionCount: 0,
		}),
		saveUpload: async (sessionKey, upload) => {
			uploads.push({ sessionKey, kind: upload.kind, name: upload.name, bytes: upload.bytes.byteLength });
			return `/uploads/${uploads.length}/${upload.name}`;
		},
		files: overrides.files ?? {
			list: async (cwd, payload) => {
				fileCalls.push({ method: "list", cwd, payload });
				return { path: "", entries: [] };
			},
			stat: async (cwd, payload) => {
				fileCalls.push({ method: "stat", cwd, payload });
				throw new RemoteOperationError("forbidden", "no");
			},
			read: async (cwd, payload) => {
				fileCalls.push({ method: "read", cwd, payload });
				return { data: "", offset: 0, totalSize: 0, modifiedAt: 1, mimeType: "text/plain" };
			},
		},
		sessionCommands: {
			rename: async (path, name) => void names.set(path, name),
			delete: async (path) => void deleted.add(path),
		},
		pins: {
			list: () => pins,
			set: (path, pinned) => {
				if (pinned) pins.set(path, pins.size + 1);
				else pins.delete(path);
				for (const listener of pinListeners) listener();
			},
			onChanged: (listener) => {
				pinListeners.add(listener);
				return () => pinListeners.delete(listener);
			},
		},
		onCatalogChanged: (listener) => {
			catalogListeners.add(listener);
			return () => catalogListeners.delete(listener);
		},
		coalesceMs: 5,
		listRefreshMs: 5,
		...overrides,
	});
	const request = (method: RemoteRequest["method"], payload?: unknown, sessionId?: string) =>
		mirror.handleRequest({ type: "request", requestId: "r", method, payload, sessionId });
	const changeCatalog = () => {
		for (const listener of catalogListeners) listener();
	};
	return {
		runtime,
		broker,
		emitted,
		prompts,
		promptOutcome,
		uploads,
		mirror,
		request,
		names,
		deleted,
		unreadableProjects,
		pins,
		changeCatalog,
		createdProfiles,
		skillScopes,
		fileCalls,
	};
}

const flush = () => new Promise((resolve) => setTimeout(resolve, 15));

describe("DesktopRemoteMirror", () => {
	it("gates the management routes on this phone and forgets removed projects and outstanding clones", async () => {
		let granted = true;
		const cancel = vi.fn();
		const { mirror, request, runtime } = harness({
			deviceStatus: (id) => ({
				projectManagement: id === "one" && granted,
				deviceName: "device",
				lanEndpoints: [],
				relayEnabled: false,
				runningSessionCount: 0,
			}),
			projectManagement: {
				catalog: async (access) => ({ version: access.deviceId, projects: [] }),
				manage: async (access, payload) => {
					if (payload.action === "chat")
						return { status: "session", session: await access.openSession(PROJECT_CWD) };
					if (await access.busy(PROJECT_CWD)) return { status: "busy" };
					access.changed(PROJECT_CWD);
					return { status: "saved" };
				},
				branches: async () => ({ status: "notRepo" }),
				changeGit: async (access) => ({ status: access.allowed() ? "saved" : "invalid" }),
				cancel,
			},
		});
		await mirror.start();
		const send = (method: RemoteRequest["method"], payload = {}, deviceId = "one") =>
			mirror.handleRequest({ type: "request", requestId: "r", method, payload }, deviceId);
		await expect(request("project.catalog")).rejects.toMatchObject({ code: "forbidden" });
		await expect(send("project.catalog", {}, "two")).rejects.toMatchObject({ code: "forbidden" });
		expect(await send("project.catalog")).toMatchObject({ version: "one" });
		runtime.running.add(PROJECT_PATH);
		expect(await send("project.manage", { action: "archive" })).toEqual({ status: "busy" });
		runtime.running.clear();
		expect(await send("project.git.branches")).toEqual({ status: "notRepo" });
		expect(await send("project.git.change")).toEqual({ status: "saved" });
		expect(await send("project.manage", { action: "chat" })).toMatchObject({
			status: "session",
			session: { projectCwd: PROJECT_CWD },
		});
		await request("session.list");
		runtime.running.add(PROJECT_PATH);
		expect(await send("project.manage", { action: "archive" })).toEqual({ status: "busy" });
		runtime.running.clear();
		expect(await send("project.manage", { action: "archive" })).toEqual({ status: "saved" });
		await expect(request("session.history", {}, keyForPath(PROJECT_PATH))).rejects.toMatchObject({
			code: "not_found",
		});
		granted = false;
		await expect(send("project.git.change")).rejects.toMatchObject({ code: "forbidden" });
		mirror.forgetDevice("one");
		expect(cancel).toHaveBeenCalledWith("one");
		mirror.stop();
	});

	it("reads a fixed command log on demand, revalidates access and never crosses devices, tasks or sessions", async () => {
		const { mirror, request, runtime } = harness();
		const dir = await mkdtemp(join(tmpdir(), "remote-task-log-"));
		const outputFile = join(dir, "build.log");
		const original = `${"A".repeat(128 * 1024 - 1)}🦉\r\nend\n`;
		const read = vi.fn(() => readFile(outputFile, "utf8"));
		let live = true;
		runtime.invokeSessionExtension = async (sid, token, input) => {
			if (sid === "rt-work" && token.id.endsWith("tasks.read-output")) {
				expect(input).toEqual({ taskId: "build" });
				return (await read()) as never;
			}
			if (live && sid === "rt-work" && token.id.endsWith("tasks.read"))
				return [{ id: "build", startedAt: 42, command: "make", tail: "end", outputFile }] as never;
			return [] as never;
		};
		const key = keyForPath(PROJECT_PATH);
		const page = (extra: Record<string, unknown> = {}, device = "phone", sessionId = key) =>
			mirror.handleRequest(
				{
					type: "request",
					requestId: "log",
					method: "session.task.output",
					sessionId,
					payload: { taskId: "build", ...extra },
				},
				device,
			) as Promise<{ text: string; snapshot: string; total: number; offset: number }>;
		await mirror.start();
		try {
			await writeFile(outputFile, original);
			await request("session.list");
			await request("session.open", {}, key);
			expect(await request("session.activity", undefined, key)).toMatchObject({
				backgroundTasks: [{ id: "build", detail: "end" }],
			});
			await expect(page({ taskId: "other" })).rejects.toMatchObject({ code: "not_found" });
			await expect(page({ offset: -1 })).rejects.toMatchObject({ code: "invalid_frame" });
			expect(read).not.toHaveBeenCalled();
			const first = await page();
			expect(first).toMatchObject({
				taskId: "build",
				offset: 0,
				total: original.length,
				text: "A".repeat(128 * 1024 - 1),
			});
			expect(JSON.stringify(first)).not.toContain(dir);
			const next = { offset: first.text.length, snapshot: first.snapshot };
			await writeFile(outputFile, `${original}appended`);
			await expect(page(next, "other")).rejects.toMatchObject({ code: "not_found" });
			await expect(page(next, "phone", keyForPath(CONVERSATION_PATH))).rejects.toMatchObject({ code: "not_found" });
			await expect(page({ ...next, offset: 12 })).rejects.toMatchObject({ code: "invalid_frame" });
			runtime.resolveSessionAccess.mockResolvedValueOnce(undefined);
			await expect(page(next)).rejects.toMatchObject({ code: "forbidden" });
			expect(first.text + (await page(next)).text).toBe(original);
			expect(read).toHaveBeenCalledTimes(1);
			const refreshed = await page();
			expect(refreshed.total).toBe(original.length + 8);
			mirror.forgetDevice("phone");
			await expect(page({ ...next, snapshot: refreshed.snapshot })).rejects.toMatchObject({ code: "not_found" });
			await writeFile(outputFile, "");
			expect(await page()).toMatchObject({ text: "", total: 0 });
			await truncate(outputFile, 4 * 1024 * 1024 + 1);
			await expect(page()).rejects.toMatchObject({ code: "too_large" });
			expect(read).toHaveBeenCalledTimes(3);
			await rm(outputFile);
			await expect(page()).rejects.toMatchObject({ code: "not_found" });
			live = false;
			await expect(page()).rejects.toMatchObject({ code: "not_found" });
		} finally {
			mirror.stop();
			await rm(dir, { recursive: true, force: true });
		}
	});

	it("projects diagnostics for the open branch without prompts, results, paths or other background tasks", async () => {
		const { mirror, runtime, request } = harness({
			deviceStatus: () => ({
				deviceName: "PC",
				lanEndpoints: [],
				relayEnabled: false,
				runningSessionCount: 0,
				sessionDiagnostics: true,
			}),
		});
		await mirror.start();
		const sessionId = keyForPath(PROJECT_PATH);
		await request("session.list");
		await request("session.open", {}, sessionId);
		const inspect = (payload: unknown = {}) =>
			mirror.handleRequest(
				{ type: "request", requestId: "diag", method: "session.diagnostics", sessionId, payload },
				"phone",
			);
		const assistant: Message = {
			role: "assistant",
			model: "chat",
			provider: "example",
			api: "openai-responses",
			usage: {
				input: 4,
				output: 2,
				totalTokens: 6,
				cacheRead: 0,
				cacheWrite: 0,
				cost: { input: 0, output: 0, cacheRead: 0, cacheWrite: 0, total: 0 },
			},
			stopReason: "toolUse",
			timestamp: 10,
			content: [
				{ type: "text", text: "private reply" },
				{ type: "toolCall", id: "a", name: "read", arguments: { text: "private prompt" } },
				{ type: "toolCall", id: "b", name: "browser", arguments: {} },
			],
		};
		runtime.messages.set("rt-work", [
			assistant,
			{
				role: "toolResult",
				toolCallId: "a",
				toolName: "read",
				timestamp: 15,
				isError: true,
				content: [{ type: "text", text: "private output" }],
			},
		]);
		runtime.invokeSessionExtension = async () =>
			[
				{
					id: "wf",
					agentType: "workflow",
					status: "running",
					startedAt: 1,
					title: "Verify",
					todoProgress: { done: 1, total: 3 },
					task: "private",
					path: "private",
				},
				{ id: "private", agentType: "review", status: "running", startedAt: 2 },
			] as never;
		const report = await inspect();
		expect(report).toMatchObject({
			requestCount: 1,
			requests: [{ at: 10, model: "chat", inputTokens: 4, stopReason: "toolUse" }],
			toolCount: 2,
			tools: [
				{ id: "b", status: "pending" },
				{ id: "a", status: "error", durationMs: 5 },
			],
			workflowCount: 1,
			workflowsAvailable: true,
			workflows: [{ id: "wf", title: "Verify", done: 1, total: 3 }],
		});
		expect(JSON.stringify(report)).not.toContain("private");
		runtime.invokeSessionExtension = undefined;
		runtime.messages.set(
			"rt-work",
			Array.from({ length: 123 }, (_, timestamp) => ({ ...assistant, timestamp })),
		);
		const recent = (await inspect()) as RemoteSessionDiagnostics;
		expect(recent).toMatchObject({ requestCount: 123, toolCount: 246, workflowsAvailable: false });
		expect(recent.requests).toHaveLength(100);
		expect(recent.requests[0]?.at).toBe(122);
		expect(recent.tools).toHaveLength(100);
		await expect(inspect({ path: "outside" })).rejects.toMatchObject({ code: "invalid_frame" });
		runtime.resolveSessionAccess.mockResolvedValueOnce(undefined);
		await expect(inspect()).rejects.toMatchObject({ code: "forbidden" });
		mirror.stop();
	});

	it("owns an approved terminal by phone and session and tears it down on loss of permission or connection", async () => {
		const writes: string[] = [];
		const kill = vi.fn();
		const service = new TerminalService({
			localFactory: {
				open: async (options) => {
					expect(options.cwd).toBe(PROJECT_CWD);
					return {
						write: (data) => writes.push(data),
						resize: () => {},
						kill,
						foregroundProcess: () => undefined,
						onData: () => () => {},
						onExit: () => () => {},
					};
				},
			},
			readShellPath: () => undefined,
		});
		let approved = false;
		const terminals = new RemoteSessionTerminals(service, async () => approved);
		const { mirror, request, runtime } = harness({
			terminals,
			deviceStatus: () => ({
				deviceName: "PC",
				lanEndpoints: [],
				relayEnabled: false,
				runningSessionCount: 0,
				sessionTerminal: true,
			}),
		});
		await mirror.start();
		await request("session.list");
		const key = keyForPath(PROJECT_PATH);
		await request("session.open", {}, key);
		const terminalId = "b777a2b3-b13f-45b2-a32d-8f5a0538c5fb";
		const send = (input: Record<string, unknown>, phone = "phone", sessionId = key) =>
			mirror.handleRequest(
				{
					type: "request",
					requestId: "term",
					method: "session.terminal",
					sessionId,
					payload: { terminalId, ...input },
				},
				phone,
			);
		const open = { action: "open", cols: 80, rows: 24 };
		const write = { action: "write", data: "echo ok\r" };
		await expect(send({ ...open, cwd: "another" })).rejects.toMatchObject({ code: "invalid_frame" });
		await expect(send(open)).resolves.toEqual({ status: "cancelled" });
		expect(service.size).toBe(0);
		approved = true;
		await expect(send(open)).resolves.toMatchObject({ status: "ready", backend: "local", text: "" });
		await expect(send(open)).resolves.toMatchObject({ status: "busy" });
		await expect(send(write, "different")).resolves.toEqual({ status: "closed" });
		await expect(send(write, "phone", keyForPath(CONVERSATION_PATH))).resolves.toEqual({ status: "closed" });
		await expect(send({ ...write, data: "x".repeat(4097) })).rejects.toMatchObject({ code: "invalid_frame" });
		await expect(send(write)).resolves.toMatchObject({ status: "ready" });
		expect(writes).toEqual([write.data]);
		runtime.resolveSessionAccess.mockResolvedValueOnce(undefined);
		await expect(send(write)).resolves.toEqual({ status: "closed" });
		expect(service.size).toBe(0);
		await send(open);
		mirror.forgetDevice("phone");
		await expect(send(write)).resolves.toEqual({ status: "closed" });
		await send(open);
		mirror.closeTerminal("phone");
		await expect(send(write)).resolves.toEqual({ status: "closed" });
		await send(open);
		mirror.stop();
		expect(service.size).toBe(0);
		expect(kill).toHaveBeenCalledTimes(4);
	});

	it("binds HTML exports to this device, branch, format and snapshot without exporting hidden fields", async () => {
		const { mirror, request, runtime } = harness({
			exportHtml: (history) => conversationHtml(history, { user: "You", assistant: "MouliMouli", image: "Image" }),
			deviceStatus: () => ({
				deviceName: "PC",
				lanEndpoints: [],
				relayEnabled: false,
				runningSessionCount: 0,
				sessionExportHtml: true,
			}),
		});
		await mirror.start();
		await request("session.list");
		const key = keyForPath(PROJECT_PATH);
		await request("session.open", undefined, key);
		const message: HistoryEntry = {
			type: "message",
			message: {
				role: "user",
				timestamp: 1,
				content: [
					{ type: "text", text: `<script>unsafe()</script>&${"x".repeat(130 * 1024)}` },
					{ type: "image", mimeType: "image/png", data: "iVBORw0KGgo=" },
				],
			},
		};
		const source = vi.spyOn(runtime, "getFullHistory").mockReturnValue([message]);
		const read = (payload: unknown) =>
			mirror.handleRequest(
				{ type: "request", method: "session.export", requestId: "r", sessionId: key, payload },
				"phone",
			) as Promise<{ text: string; snapshot: string }>;
		const first = await read({ format: "html" });
		expect(first.text).toMatch(/^<!doctype html>/);
		expect(first.text).toContain("default-src 'none'");
		expect(first.text).toContain("&lt;script&gt;unsafe()&lt;/script&gt;&amp;");
		expect(first.text).not.toContain("<script>");
		const cursor = { snapshot: first.snapshot, offset: first.text.length };
		await expect(read(cursor)).rejects.toMatchObject({ code: "not_found" });
		source.mockReturnValue([]);
		const rest = await read({ ...cursor, format: "html" });
		expect(rest.text).toContain("data:image/png;base64,iVBORw0KGgo=");
		expect(rest.text).toMatch(/<\/html>$/);
		expect((await read({ format: "html" })).text).toBe("");
		await expect(read({ format: "pdf" })).rejects.toMatchObject({ code: "invalid_frame" });
		const imageOnly = (mimeType: string, data: string): HistoryEntry => ({
			type: "message",
			message: { role: "user", timestamp: 2, content: [{ type: "image", mimeType, data }] },
		});
		source.mockReturnValue([imageOnly("image/png", "aW1hZ2U=")]);
		expect((await read({ format: "html" })).text).toContain('<img src="data:image/png;base64,aW1hZ2U="');
		for (const image of [imageOnly("image/svg+xml", "PHN2Zz4="), imageOnly("image/jpeg", 'bad"')]) {
			source.mockReturnValue([image]);
			await expect(read({ format: "html" })).rejects.toMatchObject({ code: "invalid_frame" });
		}
		source.mockReturnValue([imageOnly("image/png", "a".repeat(4 * 1024 * 1024))]);
		await expect(read({ format: "html" })).rejects.toMatchObject({ code: "too_large" });
		mirror.stop();
	});

	it("expires an outstanding settings approval when the phone leaves, including a fast reconnect", async () => {
		let release!: () => void;
		const blocked = new Promise<void>((resolve) => {
			release = resolve;
		});
		let enabled = true;
		const saved: string[] = [];
		const { mirror } = harness({
			deviceStatus: () => ({
				deviceName: "PC",
				lanEndpoints: [],
				relayEnabled: false,
				runningSessionCount: 0,
				desktopIntegrations: enabled,
			}),
			settings: {
				"desktop.integrations": async (_request, allowed, signal) => {
					await blocked;
					if (!allowed() || signal.aborted) return { status: "cancelled" };
					saved.push("changed");
					return { status: "changed" };
				},
			},
		});
		await mirror.start();
		const request: RemoteRequest = {
			type: "request",
			method: "desktop.integrations",
			requestId: "1",
			payload: { action: "list" },
		};
		await expect(mirror.handleRequest(request)).rejects.toMatchObject({ code: "forbidden" });
		enabled = false;
		await expect(mirror.handleRequest(request, "phone")).rejects.toMatchObject({ code: "forbidden" });
		enabled = true;
		const first = mirror.handleRequest(request, "phone");
		await expect(mirror.handleRequest(request, "phone")).rejects.toMatchObject({ code: "busy" });
		mirror.forgetDevice("phone");
		const next = mirror.handleRequest(request, "phone");
		release();
		await expect(first).resolves.toEqual({ status: "cancelled" });
		await expect(next).resolves.toEqual({ status: "changed" });
		expect(saved).toEqual(["changed"]);
	});

	it("exports a complete sealed-page snapshot with a strict cursor, checking the phone and session on every read", async () => {
		const { mirror, request, runtime } = harness();
		await mirror.start();
		await request("session.list");
		const key = keyForPath(PROJECT_PATH);
		const body = `${"x".repeat(128 * 1024 - '[{"kind":"user","text":"'.length - 1)}🦉完整\n${"中".repeat(175000)}`;
		const history = (text: string): HistoryEntry[] => [
			{ type: "message", entryId: "first", message: { role: "user", content: text, timestamp: 1 } },
		];
		const source = vi.spyOn(runtime, "getFullHistory").mockReturnValue(history(body));
		await request("session.open", undefined, key);
		const read = (payload: unknown = {}, device = "phone") =>
			mirror.handleRequest(
				{ type: "request", method: "session.export", requestId: "r", sessionId: key, payload },
				device,
			) as Promise<{ text: string; offset: number; total: number; snapshot: string }>;
		const begin = await read();
		expect(begin.offset).toBe(0);
		expect(begin.text).toHaveLength(128 * 1024 - 1);
		const next = { offset: begin.text.length, snapshot: begin.snapshot };
		source.mockReturnValue(history("new branch"));
		await expect(read(next, "another")).rejects.toMatchObject({ code: "not_found" });
		await expect(read({ ...next, offset: next.offset + 1 })).rejects.toMatchObject({ code: "invalid_frame" });
		runtime.resolveSessionAccess.mockResolvedValueOnce({
			readHistory: false,
			resume: false,
			delete: false,
			rename: false,
		});
		await expect(read(next)).rejects.toMatchObject({ code: "forbidden" });
		let text = begin.text;
		while (text.length < begin.total) {
			const more = await read({ snapshot: begin.snapshot, offset: text.length });
			expect(more).toMatchObject({ snapshot: begin.snapshot, offset: text.length, total: begin.total });
			expect(more.text.length).toBeGreaterThan(0);
			text += more.text;
		}
		expect(JSON.parse(text)).toEqual([{ kind: "user", text: body }]);
		await expect(read(next)).rejects.toMatchObject({ code: "not_found" });
		expect(JSON.parse((await read()).text)).toEqual([{ kind: "user", text: "new branch" }]);
		source.mockReturnValue(history(body));
		const fresh = await read();
		mirror.forgetDevice("phone");
		await expect(read({ offset: fresh.text.length, snapshot: fresh.snapshot })).rejects.toMatchObject({
			code: "not_found",
		});
		await expect(read({ offset: 1 })).rejects.toMatchObject({ code: "invalid_frame" });
		await expect(request("session.export", {}, key)).rejects.toMatchObject({ code: "forbidden" });
		source.mockReturnValue(history("中".repeat(1_500_000)));
		await expect(read()).rejects.toMatchObject({ code: "too_large" });
		source.mockImplementation(() => {
			throw new Error("failed to load active conversation");
		});
		await expect(read()).rejects.toThrow();
		mirror.stop();
	});

	it("finds a matching prompt beyond the visible chat window and locates its saved history entry", async () => {
		const { mirror, request, runtime } = harness();
		await mirror.start();
		await request("session.list");
		const key = keyForPath(PROJECT_PATH);
		const history: HistoryEntry[] = Array.from({ length: 127 }, (_, i) => ({
			type: "message",
			entryId: `u${i}`,
			message: { role: "user", content: i === 1 ? `${"甲".repeat(400)}[Needle]🦉` : `item ${i}`, timestamp: i },
		}));
		vi.spyOn(runtime, "getFullHistory").mockImplementation(() => history);
		await request("session.open", undefined, key);
		const page = (await request("session.history", { limit: 40 }, key)) as { entries: { id: string }[] };
		expect(page.entries[0].id).toBe("u87");
		const search = (query: unknown, before?: string) => request("session.timeline", { query, before }, key);
		expect(await search(" [needle] ")).toMatchObject({
			hits: [{ id: "u1", kind: "user", snippet: expect.stringContaining("[Needle]🦉") }],
			hasMore: false,
		});
		const older = (await request("session.history", { limit: 120, before: page.entries[0].id }, key)) as {
			entries: { id: string }[];
		};
		expect(older.entries[1].id).toBe("u1");
		const recent = (await search("")) as { hits: { id: string }[]; hasMore: boolean };
		expect(recent.hasMore).toBe(true);
		expect(recent.hits[0].id).toBe("u126");
		const next = (await search("", recent.hits.at(-1)?.id)) as { hits: { id: string }[] };
		expect(next.hits[0].id).toBe(`u${126 - recent.hits.length}`);
		await expect(search("", "removed")).rejects.toMatchObject({ code: "not_found" });
		for (const invalid of [true, undefined, "x".repeat(201)])
			await expect(search(invalid)).rejects.toMatchObject({ code: "invalid_frame" });
		runtime.resolveSessionAccess.mockResolvedValueOnce({
			readHistory: false,
			resume: false,
			delete: false,
			rename: false,
		});
		await expect(search("item")).rejects.toMatchObject({ code: "forbidden" });
		mirror.stop();
	});

	it("pages stable prompts, edits as a branch, switches versions and opens a fork without exposing its path", async () => {
		const { mirror, request, runtime, prompts, emitted } = harness();
		await mirror.start();
		await request("session.list");
		const key = keyForPath(PROJECT_PATH);
		const history: HistoryEntry[] = Array.from({ length: 21 }, (_, i) => ({
			type: "message",
			entryId: `u${i}`,
			message: { role: "user", content: `original ${i}`, timestamp: i },
		}));
		vi.spyOn(runtime, "getFullHistory").mockImplementation(() => history);
		const list = (payload = {}) =>
			request("session.versions", payload, key) as Promise<{ version: string; messages: unknown[] }>;
		const change = (version: string, action: string, text?: string) =>
			request("session.versions.change", { version, entryId: "u20", action, text }, key);
		const page = await list();
		expect(page).toMatchObject({ status: "ready", hasMore: true });
		expect(page.messages).toHaveLength(20);
		expect(page.messages[0]).toMatchObject({
			entryId: "u20",
			text: "original 20",
			canEdit: true,
			index: 0,
			count: 1,
		});
		expect(await list({ before: "u1", version: page.version })).toMatchObject({
			messages: [{ entryId: "u0" }],
			hasMore: false,
		});
		await expect(change(page.version, "edit", " ")).rejects.toMatchObject({ code: "invalid_frame" });
		expect(runtime.navigateForEdit).not.toHaveBeenCalled();
		expect(await change(page.version, "edit", "corrected")).toEqual({ status: "changed" });
		expect(runtime.navigateForEdit).toHaveBeenCalledWith("rt-work", "u20");
		expect(prompts).toEqual([{ sessionId: "rt-work", text: "corrected" }]);
		history[20] = {
			type: "message",
			entryId: "u20",
			message: { role: "user", content: "original 20", timestamp: 20 },
			branch: { index: 0, siblings: ["u20", "sibling"] },
		};
		expect(await list({ before: "u1", version: page.version })).toEqual({ status: "conflict" });
		expect(await change(page.version, "next")).toEqual({ status: "conflict" });
		const second = await list();
		expect(second.messages[0]).toMatchObject({ index: 0, count: 2 });
		expect(JSON.stringify(second)).not.toContain("sibling");
		expect(await change(second.version, "previous")).toEqual({ status: "conflict" });
		expect(await change(second.version, "next")).toEqual({ status: "changed" });
		expect(runtime.switchBranch).toHaveBeenCalledWith("rt-work", "sibling");
		expect(emitted.filter((e) => e.name === "session.state").at(-1)).toMatchObject({
			sessionId: key,
			payload: { historyChanged: true },
		});
		const fork = await change(second.version, "fork");
		expect(fork).toMatchObject({
			status: "forked",
			session: { id: keyForPath(`${PROJECT_PATH}-fork`), projectCwd: PROJECT_CWD },
		});
		expect(JSON.stringify(fork)).not.toContain(PROJECT_PATH);
		mirror.stop();
	});

	it("acknowledges a committed edit before the turn ends, and restores the old leaf on admission failure", async () => {
		const { mirror, request, runtime, promptOutcome } = harness();
		await mirror.start();
		await request("session.list");
		const key = keyForPath(PROJECT_PATH);
		const original: HistoryEntry[] = [
			{ type: "message", entryId: "u", message: { role: "user", content: "old", timestamp: 1 } },
			{ type: "message", entryId: "leaf", message: { role: "user", content: "later", timestamp: 2 } },
		];
		let history = original;
		vi.spyOn(runtime, "getFullHistory").mockImplementation(() => history);
		runtime.navigateForEdit.mockImplementation(async () => {
			history = [];
			return { cancelled: false };
		});
		runtime.switchBranch.mockImplementation(async (_, leafId) => {
			history = original;
			return { leafId };
		});
		const { version } = (await request("session.versions", {}, key)) as { version: string };
		const edit = () =>
			request("session.versions.change", { version, entryId: "u", action: "edit", text: "new" }, key);
		promptOutcome.mockResolvedValueOnce({ status: "failed" });
		expect(await edit()).toEqual({ status: "failed" });
		expect(runtime.switchBranch).toHaveBeenCalledWith("rt-work", "leaf");
		expect(history).toEqual(original);
		let finish: () => void;
		promptOutcome.mockImplementationOnce((id, prompt) => {
			runtime.emit(id, {
				type: "conversation.message.appended",
				messageId: prompt.messageId,
				message: { role: "user", content: "new", timestamp: 3 },
			});
			return new Promise((resolve) => {
				finish = () => resolve({ status: "completed" });
			});
		});
		expect(await edit()).toEqual({ status: "changed" });
		finish!();
		expect(runtime.switchBranch).toHaveBeenCalledTimes(1);
		mirror.stop();
	});

	it("deletes only the confirmed saved prompt, leaving replies and later turns on the active branch", async () => {
		const { mirror, request, runtime, emitted, prompts } = harness();
		await mirror.start();
		await request("session.list");
		const key = keyForPath(PROJECT_PATH);
		const timestamp = new Date(1).toISOString();
		let document: ConversationDocument = {
			...createEmptyConversationDocument({ sessionId: "rt-work", createdAt: 0 }),
			activeLeafId: "later",
			entries: [
				{
					type: "message",
					id: "target",
					parentId: null,
					timestamp,
					message: { role: "user", content: "old prompt", timestamp: 1 },
				},
				{ type: "label", id: "label", parentId: "target", timestamp, targetId: "target", label: "marked" },
				{
					type: "message",
					id: "reply",
					parentId: "label",
					timestamp,
					message: { role: "assistant", content: [{ type: "text", text: "keep this" }], timestamp: 2 },
				},
				{
					type: "message",
					id: "later",
					parentId: "reply",
					timestamp,
					message: { role: "user", content: "later prompt", timestamp: 3 },
				},
			],
		};
		vi.spyOn(runtime, "getFullHistory").mockImplementation(() => projectConversationDocumentHistory(document));
		runtime.deleteMessage.mockImplementation(async (_, entryId) => {
			const result = applyConversationDocumentCommand(document, { type: "message.delete", entryId });
			document = result.document;
			return { leafId: result.leafId };
		});
		const list = () =>
			request("session.versions", {}, key) as Promise<{ version: string; messages: { entryId: string }[] }>;
		const page = await list();
		expect(page.messages.map((entry) => entry.entryId)).toEqual(["later", "target"]);
		const remove = (extra = {}) =>
			request(
				"session.versions.change",
				{ version: page.version, entryId: "target", action: "delete", ...extra },
				key,
			);
		await expect(remove({ text: "old prompt" })).rejects.toMatchObject({ code: "invalid_frame" });
		await expect(remove({ version: "" })).rejects.toMatchObject({ code: "invalid_frame" });
		expect(await remove({ entryId: "reply" })).toEqual({ status: "conflict" });
		expect(await remove({ version: "stale" })).toEqual({ status: "conflict" });
		runtime.resolveSessionAccess.mockResolvedValueOnce({
			readHistory: true,
			resume: true,
			rename: true,
			delete: false,
		});
		await expect(remove()).rejects.toMatchObject({ code: "forbidden" });
		expect(runtime.deleteMessage).not.toHaveBeenCalled();
		expect(await remove()).toEqual({ status: "changed" });
		expect(runtime.deleteMessage).toHaveBeenCalledWith("rt-work", "target");
		expect(document.entries.map(({ id }) => id)).toEqual(["reply", "later"]);
		expect(document.entries[0]?.parentId).toBeNull();
		expect((await list()).messages.map((entry) => entry.entryId)).toEqual(["later"]);
		expect(await remove()).toEqual({ status: "conflict" });
		expect(runtime.deleteMessage).toHaveBeenCalledTimes(1);
		expect(runtime.switchBranch).not.toHaveBeenCalled();
		expect(prompts).toHaveLength(0);
		expect(emitted.filter((event) => event.name === "session.state").at(-1)).toMatchObject({
			sessionId: key,
			payload: { historyChanged: true },
		});
		mirror.stop();
	});

	it.each(["prompt_resource_reference", "skill_expansion"])(
		"branches with chosen materials and %s without exposing paths or retaining discarded context",
		async (customType) => {
			const { mirror, request, runtime, promptOutcome } = harness();
			await mirror.start();
			await request("session.list");
			const key = keyForPath(PROJECT_PATH);
			const image = { type: "image" as const, mimeType: "image/png", data: "aW1hZ2U=" };
			const timestamp = new Date(1).toISOString();
			const original: ConversationDocument = {
				...createEmptyConversationDocument({ sessionId: "rt-work", createdAt: 0 }),
				activeLeafId: "plain",
				entries: [
					{
						type: "custom_message",
						id: "context",
						parentId: null,
						timestamp,
						display: false,
						modelVisible: true,
						customType: "plugin_prompt_context",
						content: "keep context",
					},
					{
						type: "custom_message",
						id: "files",
						parentId: "context",
						timestamp,
						display: false,
						modelVisible: true,
						customType: "prompt_attachment_context",
						content: "/private/a.txt and /private/notes",
						details: {
							attachments: [
								{ kind: "file", path: "/private/a.txt" },
								{ kind: "directory", path: "/private/notes" },
							],
						},
					},
					{
						type: "custom_message",
						id: "skill",
						parentId: "files",
						timestamp,
						display: false,
						modelVisible: customType === "skill_expansion",
						customType,
						content: "private instruction",
						details: { promptRef: { kind: "skill", name: "check" } },
					},
					{
						type: "message",
						id: "u",
						parentId: "skill",
						timestamp,
						message: { role: "user", content: [image, { type: "text", text: "old" }], timestamp: 1 },
					},
					{
						type: "message",
						id: "plain",
						parentId: "u",
						timestamp,
						message: { role: "user", content: "another turn", timestamp: 2 },
					},
				],
			};
			let active = original;
			runtime.readSessionDocument.mockImplementation(() => active);
			vi.spyOn(runtime, "getFullHistory").mockImplementation(() => projectConversationDocumentHistory(active));
			runtime.navigateForEdit.mockImplementation(async (_, id) => {
				const entry = active.entries.find((item) => item.id === id)!;
				active = applyConversationDocumentCommand(active, {
					type: "active_leaf.set",
					entryId: entry.parentId,
				}).document;
				return { cancelled: false };
			});
			const page = (await request("session.versions", {}, key)) as { version: string; messages: unknown[] };
			expect(page.messages[0]).toMatchObject({ canEdit: true, materials: [] });
			expect(page.messages[1]).toMatchObject({
				canEdit: false,
				text: "old",
				materials: [
					{ kind: "file", name: "a.txt" },
					{ kind: "directory", name: "notes" },
					{ kind: "image" },
					{ kind: "reference", name: "check" },
				],
			});
			expect(JSON.stringify(page)).not.toContain("/private");
			expect(JSON.stringify(page)).not.toContain(image.data);
			const edit = (keep: unknown, attachments?: unknown) =>
				request(
					"session.versions.change",
					{
						entryId: "u",
						version: page.version,
						action: "editWithMaterials",
						text: "new",
						keep,
						attachments,
					},
					key,
				);
			for (const invalid of [[2, 2], [-1], [1.5], ["/private/a.txt"], [4], null]) {
				await expect(edit(invalid)).rejects.toMatchObject({ code: "invalid_frame" });
			}
			await expect(edit([0], ["/private/file"])).rejects.toMatchObject({ code: "not_found" });
			expect(runtime.navigateForEdit).not.toHaveBeenCalled();
			const { uploadId } = (await request(
				"session.upload",
				{ kind: "file", name: "new.txt", mimeType: "text/plain", data: "YQ==" },
				key,
			)) as { uploadId: string };
			expect(await edit([1, 2, 3], [uploadId])).toEqual({ status: "changed" });
			expect(promptOutcome).toHaveBeenCalledWith(
				"rt-work",
				expect.objectContaining({
					text: "new",
					images: [image],
					promptRef: { kind: "skill", name: "check" },
					attachments: [
						{ kind: "directory", path: "/private/notes" },
						{ kind: "file", path: "/uploads/1/new.txt" },
					],
				}),
			);
			expect(active.activeLeafId).toBe("context");
			active = original;
			expect(await edit([])).toEqual({ status: "changed" });
			expect(active.activeLeafId).toBe("context");
			expect(selectConversationDocumentModelMessages(active)).toMatchObject([{ content: "keep context" }]);
			expect(promptOutcome.mock.lastCall?.[1]).not.toHaveProperty("promptRef");
			expect(promptOutcome.mock.lastCall?.[1]).not.toHaveProperty("images");
			expect(promptOutcome.mock.lastCall?.[1]).not.toHaveProperty("attachments");
			active = original;
			image.data = "Yg==";
			expect(await edit([2])).toEqual({ status: "conflict" });
			mirror.stop();
		},
	);

	it("adds a first attachment and revises a material-only prompt without exposing the runtime placeholder", async () => {
		const { mirror, request, runtime, promptOutcome } = harness();
		await mirror.start();
		await request("session.list");
		const key = keyForPath(PROJECT_PATH);
		const image = { type: "image" as const, mimeType: "image/png", data: "aW1hZ2U=" };
		vi.spyOn(runtime, "getFullHistory").mockReturnValue([
			{ type: "message", entryId: "plain", message: { role: "user", content: "initial", timestamp: 1 } },
			{
				type: "message",
				entryId: "rich",
				message: {
					role: "user",
					content: [image, { type: "text", text: ATTACHMENT_ONLY_PROMPT_TEXT }, image],
					timestamp: 2,
				},
			},
			{
				type: "message",
				entryId: "protected",
				message: { role: "user", content: "a".repeat(100_001), timestamp: 3 },
			},
		]);
		const page = (await request("session.versions", {}, key)) as { version: string; messages: unknown[] };
		expect(page.messages[0]).not.toHaveProperty("materials");
		expect(page.messages[1]).toMatchObject({
			canEdit: false,
			text: "",
			materials: [{ kind: "image" }, { kind: "image" }],
		});
		expect(page.messages[2]).toMatchObject({ canEdit: true, text: "initial", materials: [] });
		const revise = (entryId: string, keep: number[], attachments?: string[]) =>
			request(
				"session.versions.change",
				{
					entryId,
					version: page.version,
					action: "editWithMaterials",
					text: "",
					keep,
					attachments,
				},
				key,
			);
		for (const id of ["plain", "rich"]) await expect(revise(id, [])).rejects.toMatchObject({ code: "invalid_frame" });
		const { uploadId } = (await request(
			"session.upload",
			{ kind: "file", name: "first.md", mimeType: "text/markdown", data: "YQ==" },
			key,
		)) as { uploadId: string };
		await expect(revise("plain", [0], [uploadId])).rejects.toMatchObject({ code: "invalid_frame" });
		await expect(revise("protected", [], [uploadId])).rejects.toMatchObject({ code: "invalid_frame" });
		expect(runtime.navigateForEdit).not.toHaveBeenCalled();
		expect(await revise("plain", [], [uploadId])).toEqual({ status: "changed" });
		expect(promptOutcome.mock.lastCall?.[1]).toMatchObject({
			text: ATTACHMENT_ONLY_PROMPT_TEXT,
			attachments: [{ kind: "file", path: "/uploads/1/first.md" }],
		});
		expect(await revise("rich", [1])).toEqual({ status: "changed" });
		expect(promptOutcome.mock.lastCall?.[1]).toMatchObject({ text: ATTACHMENT_ONLY_PROMPT_TEXT, images: [image] });
		mirror.stop();
	});

	it("does not perform a text-only edit on rich messages, cross a queue, interrupt a turn or change a read-only session", async () => {
		const { mirror, request, runtime } = harness();
		await mirror.start();
		await request("session.list");
		const key = keyForPath(PROJECT_PATH);
		vi.spyOn(runtime, "getFullHistory").mockReturnValue([
			{ type: "prompt_attachments_marker", attachments: [{ kind: "file", path: "/private/file" }], timestamp: "a" },
			{ type: "message", entryId: "rich", message: { role: "user", content: "text", timestamp: 1 } },
			{ type: "message", entryId: "large", message: { role: "user", content: "中".repeat(100_001), timestamp: 2 } },
		]);
		const page = (await request("session.versions", {}, key)) as { version: string };
		expect(page).toMatchObject({
			messages: [
				{ entryId: "large", canEdit: false },
				{ entryId: "rich", canEdit: false },
			],
		});
		expect(JSON.stringify(page).length).toBeLessThan(2000);
		const change = (action: string) =>
			request(
				"session.versions.change",
				{ version: page.version, entryId: "rich", action, ...(action === "edit" ? { text: "edit" } : {}) },
				key,
			);
		await expect(change("edit")).rejects.toMatchObject({ code: "forbidden" });
		await expect(change("delete")).rejects.toMatchObject({ code: "forbidden" });
		await expect(
			request("session.versions.change", { version: page.version, entryId: "large", action: "delete" }, key),
		).rejects.toMatchObject({ code: "forbidden" });
		runtime.streaming.add("rt-work");
		expect(await change("fork")).toEqual({ status: "busy" });
		expect(await change("delete")).toEqual({ status: "busy" });
		runtime.streaming.clear();
		runtime.queue = { paused: true, entries: [{ id: "q", behavior: "followUp", displayText: "pending" }] };
		expect(await change("fork")).toEqual({ status: "busy" });
		expect(await change("delete")).toEqual({ status: "busy" });
		runtime.resolveSessionAccess.mockResolvedValue({
			readHistory: true,
			resume: false,
			rename: false,
			delete: false,
		});
		await expect(change("fork")).rejects.toMatchObject({ code: "forbidden" });
		await expect(change("delete")).rejects.toMatchObject({ code: "forbidden" });
		expect(runtime.deleteMessage).not.toHaveBeenCalled();
		expect(runtime.forkSession).not.toHaveBeenCalled();
		expect(runtime.navigateForEdit).not.toHaveBeenCalled();
		mirror.stop();
	});

	it("answers only a visible, current request from the matching session while still authorized", async () => {
		const sandbox = new DesktopSandboxAuthorizationBroker();
		const resolved = vi.fn();
		sandbox.setPresenter({ present: vi.fn(), resolved });
		let allowed = true;
		const { mirror, runtime } = harness({
			approvalInbox: new RemoteApprovalInbox(sandbox, new DesktopMcpElicitationBroker(), {
				listPending: () => [],
				onChanged: () => vi.fn(),
				respond: () => false,
			}),
			deviceStatus: () => ({
				approvals: allowed,
				deviceName: "Desk",
				lanEndpoints: [],
				relayEnabled: false,
				runningSessionCount: 0,
			}),
		});
		const request = {
			requestId: "sandbox-1",
			sessionId: "rt-work",
			title: "Write",
			message: "Allow?",
			toolName: "write",
			capability: "file.write" as const,
			target: "example.txt",
			resolvedTarget: "/project/example.txt",
			sensitive: false,
		};
		const answer = sandbox.handle(request);
		const send = (method: "approval.list" | "approval.respond", payload?: unknown, sessionId?: string) =>
			mirror.handleRequest({ type: "request", requestId: "req", method, payload, sessionId }, "phone");
		const id = keyForPath(PROJECT_PATH);
		const payload = { requestId: "sandbox-1", kind: "sandbox", decision: "allow_once" };
		await expect(send("approval.list")).resolves.toMatchObject({
			items: [{ sessionId: id, target: "/project/example.txt" }],
		});
		await expect(send("approval.respond", payload, "other")).rejects.toMatchObject({ code: "not_found" });
		const inFlight = send("approval.respond", payload, id);
		allowed = false;
		await expect(inFlight).rejects.toMatchObject({ code: "forbidden" });
		allowed = true;
		await expect(send("approval.respond", { ...payload, decision: "allow_session" }, id)).rejects.toMatchObject({
			code: "invalid_frame",
		});
		runtime.paths.delete("rt-work");
		await expect(send("approval.list")).resolves.toEqual({ items: [] });
		runtime.paths.set("rt-work", PROJECT_PATH);
		await expect(send("approval.respond", payload, id)).resolves.toEqual({ responded: true });
		await expect(answer).resolves.toBe("allow_once");
		expect(resolved).toHaveBeenCalledWith({ requestId: "sandbox-1", sessionId: "rt-work" });
		await expect(send("approval.respond", payload, id)).rejects.toMatchObject({ code: "not_found" });
	});
	it("labels a readable conversation, filters by tag and rejects stale, hidden or revoked assignments", async () => {
		const root = await mkdtemp(join(tmpdir(), "phone-tags-"));
		const file = join(root, "tags.json");
		const { mirror, request, runtime } = harness({
			sessionTags: new RemoteSessionTagStore(file),
			searchSessions: async (_q, _limit, _signal, visible) => ({
				results: Array.from(visible, (path) => ({ path, snippet: "" })),
				limited: false,
			}),
		});
		try {
			await mirror.start();
			const id = keyForPath(PROJECT_PATH);
			const update = (payload: Record<string, unknown>) =>
				request("session.tags", payload, id) as Promise<{
					version: string;
					tags: { id: string; assigned: boolean }[];
				}>;
			const initial = await update({ action: "list" });
			const created = await update({ action: "create", version: initial.version, name: "Ideas", color: "#ABC" });
			const tagId = created.tags[0].id;
			expect(created.tags).toMatchObject([{ name: "Ideas", color: "#aabbcc", assigned: true }]);
			expect(JSON.stringify(created)).not.toContain(PROJECT_PATH);
			expect(await request("session.search", { query: "", tagId })).toMatchObject({
				results: [{ session: { id } }],
			});
			await expect(update({ action: "delete", version: initial.version, id: tagId })).rejects.toMatchObject({
				code: "busy",
			});
			const edited = await update({
				action: "update",
				version: created.version,
				id: tagId,
				name: "Sent",
				color: "#444",
			});
			const change = { action: "assign", id: tagId, assigned: false, version: edited.version };
			await expect(request("session.tags", change, "unknown")).rejects.toMatchObject({ code: "not_found" });
			runtime.resolveSessionAccess.mockResolvedValueOnce(undefined);
			await expect(update(change)).rejects.toMatchObject({ code: "forbidden" });
			await expect(update({ ...change, assigned: "false" })).rejects.toMatchObject({ code: "invalid_frame" });
			const removed = await update(change);
			expect(removed.tags).toMatchObject([{ name: "Sent", assigned: false }]);
			expect(await request("session.search", { query: "", tagId })).toEqual({ results: [], hasMore: false });
			const restored = await update({ ...change, assigned: true, version: removed.version });
			expect(await update({ action: "delete", id: tagId, version: restored.version })).toMatchObject({ tags: [] });
			expect(JSON.parse(await readFile(file, "utf8"))).toMatchObject({ tags: [], assignments: {} });
			await expect(request("session.search", { query: "", tagId })).rejects.toMatchObject({ code: "not_found" });
		} finally {
			mirror.stop();
			await rm(root, { recursive: true, force: true });
		}
	});

	it("returns only live authorized search hits and opens a session outside the first page", async () => {
		const searchSessions = vi.fn<NonNullable<DesktopRemoteMirrorOptions["searchSessions"]>>(
			async (_q, _limit, _signal, visible) => ({
				results: [
					{ path: "/other", snippet: "not visible" },
					...Array.from(visible).map((path) => ({ path, snippet: "old message" })),
				],
				limited: false,
			}),
		);
		const { mirror, request } = harness({ searchSessions }, 87);
		await mirror.start();
		const first = (await request("session.list")) as { sessions: { id: string }[] };
		const old = [
			...((await request("session.list", { before: first.sessions.at(-1)?.id })) as { sessions: { id: string }[] })
				.sessions,
		].at(-1);
		expect(old).toBeDefined();
		searchSessions.mockImplementationOnce(async (_q, _limit, _signal, visible) => {
			const path = Array.from(visible).find((p) => keyForPath(p) === old?.id);
			if (!path) throw new Error("missing older session");
			return {
				results: [
					{ path: "/other", snippet: "not visible" },
					{ path, snippet: "old message" },
					{ path, snippet: "extra" },
				],
				limited: false,
			};
		});
		const response = await request("session.search", { query: " old message " });
		expect(response).toMatchObject({
			results: [{ session: { id: old?.id }, snippet: "old message" }],
			hasMore: false,
		});
		expect(JSON.stringify(response)).not.toContain("/other");
		expect(await request("session.open", undefined, old?.id)).toMatchObject({ session: { id: old?.id } });
		expect(await request("session.search", { query: "old", limit: 1 })).toMatchObject({ hasMore: true });
		for (const bad of [{ query: "  " }, { query: "old", limit: 0 }, { query: "a".repeat(201) }, { query: 1 }]) {
			await expect(request("session.search", bad)).rejects.toMatchObject({ code: "invalid_frame" });
		}
		mirror.stop();
	});

	it("opens, starts, pauses, resumes and clears one desktop goal without creating a prompt", async () => {
		const goal = {
			goalId: "g1",
			objective: "review docs",
			status: "active" as const,
			tokensUsed: 18,
			timeUsedSeconds: 1.3,
			continuationCount: 2,
			createdAt: "t",
			updatedAt: "u",
		};
		let state: CodingAgentGoalSnapshot = null;
		const { mirror, request, prompts, runtime, emitted } = harness({
			goals: {
				read: async () => state,
				begin: async (_id, action) => {
					state = { ...goal, objective: action.action === "start" ? action.objective : goal.objective };
					return { goal: state, completion: Promise.resolve() };
				},
				pause: async () => {
					state = { ...goal, status: "paused" };
					return state;
				},
				clear: async () => {
					state = null;
					return null;
				},
			},
		});
		await mirror.start();
		try {
			await request("session.list");
			const key = keyForPath(PROJECT_PATH);
			const act = (action: string, extra: Record<string, unknown> = {}) =>
				request("session.goal", { action, ...extra }, key);
			await expect(act("read")).resolves.toEqual({ status: "ok", goal: null });
			await expect(act("start", { objective: "  " })).rejects.toMatchObject({ code: "invalid_frame" });
			await expect(act("start", { objective: "  review docs " })).resolves.toMatchObject({
				status: "ok",
				goal: { goalId: "g1", objective: "review docs", status: "active" },
			});
			expect(prompts).toHaveLength(0);
			expect(await act("start", { objective: "wrong" })).toMatchObject({ status: "conflict" });
			expect(await act("pause", { goalId: "old", status: "active" })).toMatchObject({ status: "conflict" });
			runtime.streaming.add("rt-work");
			expect(await act("pause", { goalId: "g1", status: "active" })).toMatchObject({
				status: "ok",
				goal: { status: "paused" },
			});
			expect(await act("resume", { goalId: "g1", status: "paused" })).toEqual({ status: "busy" });
			runtime.streaming.clear();
			expect(await act("resume", { goalId: "g1", status: "paused" })).toMatchObject({
				status: "ok",
				goal: { status: "active" },
			});
			const blocked: CodingAgentGoalState = {
				...goal,
				status: "blocked",
				statusDetail:
					"No observable progress was produced for three consecutive goal continuations; review the goal before resuming",
			};
			state = blocked;
			runtime.emit("rt-work", {
				type: "session.extension",
				extensionId: "coding-agent.goal",
				event: "changed",
				payload: blocked,
			});
			expect(emitted.at(-1)).toMatchObject({
				name: "session.state",
				sessionId: key,
				payload: { goal: { status: "blocked", reason: "noProgress", tokensUsed: 18, continuationCount: 2 } },
			});
			const objective = "文".repeat(15_999);
			const detail = "a".repeat(1_999);
			state = { ...blocked, objective: `${objective}📚`, statusDetail: `${detail}📚` };
			expect(await act("read")).toMatchObject({
				goal: { objective: `${objective}…`, detail: `${detail}…`, truncated: true },
			});
			expect(await act("clear", { goalId: "g1", status: "active" })).toMatchObject({ status: "conflict" });
			expect(await act("clear", { goalId: "g1", status: "blocked" })).toEqual({ status: "ok", goal: null });
			runtime.emit("rt-work", {
				type: "session.extension",
				extensionId: "coding-agent.goal",
				event: "changed",
				payload: null,
			});
			expect(emitted.at(-1)?.payload).toMatchObject({ goal: null });
			runtime.queue = { paused: true, entries: [] };
			expect(await act("start", { objective: "later" })).toEqual({ status: "busy" });
			runtime.resolveSessionAccess.mockResolvedValue({
				readHistory: true,
				resume: false,
				rename: false,
				delete: false,
			});
			await expect(act("start", { objective: "later" })).rejects.toMatchObject({ code: "forbidden" });
		} finally {
			mirror.stop();
		}
	});

	it("selects project files before or after opening a chat and admits references with uploads and queued prompts", async () => {
		const ref = { path: "docs/main.ts", id: "selected", isDirectory: false };
		const search = vi.fn(async () => ({ entries: [ref], hasMore: false }));
		const resolve = vi.fn(async (cwd: string, items: unknown) => {
			if (cwd !== PROJECT_CWD || !Array.isArray(items) || items[0] !== ref)
				throw new RemoteOperationError("file_changed", "Reselect");
			return [{ kind: "file" as const, path: `${PROJECT_CWD}/docs/main.ts` }];
		});
		const { mirror, request, prompts, runtime } = harness({ fileReferences: { search, resolve } });
		await mirror.start();
		try {
			await request("session.list");
			const key = keyForPath(PROJECT_PATH);
			await expect(request("file.references", { projectCwd: "/unknown", query: "" })).rejects.toMatchObject({
				code: "not_found",
			});
			await expect(request("file.references", { projectCwd: PROJECT_CWD, query: "main" })).resolves.toMatchObject({
				entries: [ref],
			});
			await expect(request("file.references", { query: "main" }, key)).resolves.toMatchObject({ entries: [ref] });
			expect(search).toHaveBeenCalledWith(PROJECT_CWD, "main");
			const { uploadId } = (await request(
				"session.upload",
				{ kind: "file", name: "notes.txt", data: "YQ==" },
				key,
			)) as { uploadId: string };
			const payload = { text: "review", attachments: [uploadId], references: [ref] };
			await expect(request("session.prompt", { ...payload, references: [] }, key)).rejects.toMatchObject({
				code: "file_changed",
			});
			expect(prompts).toHaveLength(0);
			await request("session.prompt", payload, key);
			expect(prompts[0]?.attachments).toEqual([
				{ kind: "file", path: "/uploads/1/notes.txt" },
				{ kind: "file", path: `${PROJECT_CWD}/docs/main.ts` },
			]);
			runtime.streaming.add("rt-work");
			await request("session.prompt", { text: "later", streamingBehavior: "followUp", references: [ref] }, key);
			expect(runtime.queuePromptIfRunning).toHaveBeenCalledWith(
				"rt-work",
				expect.objectContaining({
					text: "later",
					attachments: [{ kind: "file", path: `${PROJECT_CWD}/docs/main.ts` }],
				}),
			);
			runtime.resolveSessionAccess.mockResolvedValue({
				readHistory: true,
				resume: false,
				rename: false,
				delete: false,
			});
			await expect(request("session.prompt", { text: "review", references: [ref] }, key)).rejects.toMatchObject({
				code: "forbidden",
			});
		} finally {
			mirror.stop();
		}
	});

	it("queues a running follow-up, mirrors the public queue and emits the user bubble only once committed", async () => {
		const { mirror, request, runtime, prompts, emitted } = harness();
		await mirror.start();
		const key = keyForPath(PROJECT_PATH);
		await request("session.list");
		await request("session.open", undefined, key);
		runtime.streaming.add("rt-work");
		const receipt = await request("session.prompt", { text: "later", streamingBehavior: "followUp" }, key);
		expect(receipt).toMatchObject({
			accepted: true,
			queued: true,
			queue: { entries: [{ id: "q", displayText: "later" }] },
		});
		expect(prompts).toHaveLength(0);
		expect(runtime.queuePromptIfRunning).toHaveBeenCalledWith(
			"rt-work",
			expect.objectContaining({ text: "later", streamingBehavior: "followUp" }),
		);
		expect(emitted.some((e) => e.name === "session.message")).toBe(false);
		runtime.emit("rt-work", {
			type: "queue.changed",
			paused: false,
			entries: [...runtime.queue.entries],
			snapshot: { hidden: "secret" },
		});
		expect(emitted.at(-1)?.payload).toMatchObject({ status: "running", queue: runtime.queue });
		expect(JSON.stringify(emitted)).not.toContain("secret");
		expect(await request("session.history", undefined, key)).toMatchObject({ state: { queue: runtime.queue } });
		const action = (action: string, itemId?: string) => request("session.queue", { action, itemId }, key);
		expect(await action("list")).toMatchObject(runtime.queue);
		await expect(action("remove", "gone")).rejects.toMatchObject({ code: "not_found" });
		expect(runtime.removeQueuedMessage).not.toHaveBeenCalled();
		expect(await action("guide", "q")).toMatchObject({ entries: [{ behavior: "steer" }] });
		expect(runtime.guideQueuedMessage).toHaveBeenCalledWith("rt-work", "q");
		runtime.queue = { paused: true, entries: runtime.queue.entries };
		expect(await action("resume")).toMatchObject({ paused: false });
		expect(await action("remove", "q")).toMatchObject({ entries: [] });
		const committed = {
			type: "conversation.message.appended" as const,
			turnId: "t",
			messageId: "m1",
			message: { role: "user" as const, content: "later", timestamp: 123 },
		};
		runtime.emit("rt-work", committed);
		runtime.emit("rt-work", committed);
		expect(emitted.filter((e) => e.name === "session.message")).toMatchObject([
			{ payload: { kind: "user", text: "later" } },
		]);
		mirror.stop();
	});

	it("recalls file, image, skill and context on the same phone, then sends an edited follow-up exactly once", async () => {
		const { mirror, request, runtime } = harness();
		const key = keyForPath(PROJECT_PATH);
		const original = {
			id: "rich",
			text: "read @/private/report.md",
			attachments: [
				{ kind: "file" as const, path: "/private/report.md" },
				{ kind: "directory" as const, path: "/private/docs" },
			],
			images: [{ type: "image" as const, mimeType: "image/png", data: "AQ==" }],
			context: [{ type: "capture", content: "local content", modelVisible: true, metadata: { url: "private URL" } }],
			promptRefs: [
				{ kind: "skill", name: "report" },
				{ kind: "skill", name: "check" },
			],
		};
		runtime.peekQueuedMessage.mockReturnValue(original);
		const phone = (method: RemoteRequest["method"], payload: unknown, device = "one", sessionId = key) =>
			mirror.handleRequest({ type: "request", method, requestId: "test", sessionId, payload }, device);
		await mirror.start();
		try {
			await request("session.list");
			await request("session.open", undefined, key);
			runtime.queue = {
				paused: false,
				entries: [
					{
						id: original.id,
						displayText: original.text,
						kind: "message",
						behavior: "followUp",
						canRecallAsText: false,
					},
				],
			};
			expect(JSON.stringify(await request("session.queue", { action: "list" }, key))).not.toContain("/private");
			expect(await request("session.queue.draft", { itemId: "rich" }, key)).toEqual({
				itemId: "rich",
				desktopOnly: true,
			});
			const payload = { itemId: "rich", includeAttachments: true };
			const preview = (await phone("session.queue.draft", payload)) as { materials: { id: string } };
			expect(preview).toMatchObject({
				itemId: "rich",
				text: "read @report.md",
				materials: {
					files: [
						{ kind: "file", name: "report.md" },
						{ kind: "directory", name: "docs" },
					],
					imageCount: 1,
					contextCount: 1,
					resourceCount: 2,
				},
			});
			expect(JSON.stringify(preview)).not.toMatch(/private|local content|AQ==/);
			const draftId = preview.materials.id;
			const remove = { action: "remove", itemId: "rich", draftId };
			const send = { text: "updated", streamingBehavior: "followUp", draftId };
			await expect(phone("session.prompt.recalled", send)).rejects.toMatchObject({ code: "not_found" });
			await expect(phone("session.queue", remove, "two")).rejects.toMatchObject({ code: "not_found" });
			runtime.peekQueuedMessage.mockReturnValueOnce({ ...original, text: "changed" });
			await expect(phone("session.queue", remove)).rejects.toMatchObject({ code: "busy" });
			expect(runtime.removeQueuedMessage).not.toHaveBeenCalled();
			await expect(phone("session.queue", remove)).resolves.toMatchObject({ entries: [] });
			expect(runtime.removeQueuedMessage).toHaveBeenCalledTimes(1);
			mirror.forgetDevice("one");
			await expect(phone("session.prompt.recalled", send, "two")).rejects.toMatchObject({ code: "not_found" });
			await expect(
				phone("session.prompt.recalled", send, "one", keyForPath(CONVERSATION_PATH)),
			).rejects.toMatchObject({ code: "not_found" });
			runtime.resolveSessionAccess.mockResolvedValueOnce({
				readHistory: true,
				resume: false,
				delete: false,
				rename: false,
			});
			await expect(phone("session.prompt.recalled", send)).rejects.toMatchObject({ code: "forbidden" });
			runtime.queue = { paused: true, entries: [] };
			await expect(phone("session.prompt.recalled", send)).rejects.toMatchObject({ code: "busy" });
			runtime.queue = { paused: false, entries: [] };
			expect(runtime.queuePromptIfRunning).not.toHaveBeenCalled();
			const upload = (await request("session.upload", { kind: "file", name: "extra.txt", data: "YQ==" }, key)) as {
				uploadId: string;
			};
			await expect(
				phone("session.prompt.recalled", { ...send, attachments: [upload.uploadId] }),
			).resolves.toMatchObject({ accepted: true, queued: true });
			expect(runtime.queuePromptIfRunning).toHaveBeenCalledWith("rt-work", {
				text: "updated",
				streamingBehavior: "followUp",
				context: original.context,
				images: original.images,
				promptRefs: original.promptRefs,
				attachments: [...original.attachments, { kind: "file", path: "/uploads/1/extra.txt" }],
			});
			await expect(phone("session.prompt.recalled", send)).rejects.toMatchObject({ code: "not_found" });
			expect(runtime.queuePromptIfRunning).toHaveBeenCalledTimes(1);
		} finally {
			mirror.stop();
		}
	});

	it("swaps only adjacent follow-ups and reads a complete plain draft before removal", async () => {
		const { mirror, request, runtime } = harness();
		await mirror.start();
		const key = keyForPath(PROJECT_PATH);
		await request("session.list");
		await request("session.open", undefined, key);
		const full = `${"  line\n".repeat(80)}tail `;
		const message = { kind: "message", behavior: "followUp", displayText: full, canRecallAsText: true } as const;
		runtime.queue = {
			paused: true,
			entries: [
				{ ...message, id: "s", behavior: "steer" },
				{ ...message, id: "1" },
				{ ...message, id: "2", canRecallAsText: undefined },
				{ ...message, id: "barrier", kind: "context_compaction" },
				...Array.from({ length: 51 }, (_, i) => ({ ...message, id: String(i + 3) })),
			],
		};
		const swap = (firstId: string, secondId: string) =>
			request("session.queue", { action: "swap", firstId, secondId }, key);
		const draft = (itemId: string) => request("session.queue.draft", { itemId }, key);
		const response = await swap("1", "2");
		expect(response).toMatchObject({ paused: true, hasMore: true });
		expect(JSON.stringify(response)).not.toContain("tail");
		expect(runtime.queue.entries.slice(0, 5).map((x) => x.id)).toEqual(["s", "2", "1", "barrier", "3"]);
		expect(runtime.queue.entries.at(-1)?.id).toBe("53");
		for (const [a, b] of [
			["1", "2"],
			["s", "2"],
			["1", "barrier"],
			["1", "3"],
			["gone", "3"],
			["52", "53"],
		]) {
			await expect(swap(a, b)).rejects.toBeInstanceOf(RemoteOperationError);
		}
		await expect(swap("1", "1")).rejects.toMatchObject({ code: "invalid_frame" });
		expect(runtime.reorderQueuedMessages).toHaveBeenCalledTimes(1);
		expect(await draft("1")).toEqual({ itemId: "1", text: full });
		expect(await draft("2")).toEqual({ itemId: "2", desktopOnly: true });
		await expect(draft("barrier")).rejects.toMatchObject({ code: "not_found" });
		await expect(draft("")).rejects.toMatchObject({ code: "invalid_frame" });
		expect(runtime.removeQueuedMessage).not.toHaveBeenCalled();
		runtime.resolveSessionAccess.mockResolvedValue({
			readHistory: true,
			resume: false,
			rename: false,
			delete: false,
		});
		await expect(draft("1")).rejects.toMatchObject({ code: "forbidden" });
		await expect(swap("2", "1")).rejects.toMatchObject({ code: "forbidden" });
		await expect(request("session.queue", { action: "remove", itemId: "1" }, key)).rejects.toMatchObject({
			code: "forbidden",
		});
		expect(runtime.removeQueuedMessage).not.toHaveBeenCalled();
		mirror.stop();
	});

	it("hands a follow-up to an idle session once and does not echo both admission and commitment", async () => {
		const { mirror, request, runtime, emitted, prompts } = harness();
		await mirror.start();
		await request("session.list");
		const key = keyForPath(PROJECT_PATH);
		runtime.queuePromptIfRunning.mockResolvedValueOnce({ status: "idle" });
		const { uploadId } = (await request("session.upload", { kind: "file", name: "one.txt", data: "YQ==" }, key)) as {
			uploadId: string;
		};
		const prompt = { text: "go", streamingBehavior: "followUp", attachments: [uploadId] };
		await expect(request("session.prompt", prompt, key)).resolves.toEqual({ accepted: true, queued: false });
		expect(prompts).toHaveLength(1);
		expect(prompts[0]?.attachments).toHaveLength(1);
		await expect(request("session.prompt", prompt, key)).rejects.toMatchObject({ code: "not_found" });
		const user = { role: "user" as const, content: "go", timestamp: 12 };
		runtime.messages.set("rt-work", [user]);
		runtime.emit("rt-work", { type: "session.lifecycle", phase: "agent_start" });
		runtime.emit("rt-work", {
			type: "conversation.message.appended",
			message: user,
			messageId: "first",
			turnId: "one",
		});
		runtime.emit("rt-work", {
			type: "conversation.message.appended",
			message: user,
			messageId: "second",
			turnId: "one",
		});
		expect(emitted.filter((e) => e.name === "session.message")).toMatchObject([
			{ payload: { text: "go", materials: [{ kind: "file", name: "one.txt" }] } },
			{ payload: { text: "go", materials: [] } },
		]);
		mirror.stop();
	});

	it("never runs invalid or paused queue actions and prioritizes a pending approval", async () => {
		const plans = new DesktopPlanReviewBroker();
		const { mirror, request, runtime, prompts } = harness({ planReviews: plans });
		await mirror.start();
		await request("session.list");
		const key = keyForPath(PROJECT_PATH);
		await request("session.open", undefined, key);
		for (const bad of [
			{ action: "now", itemId: "q" },
			{ action: "remove" },
			{ action: "guide", itemId: 42 },
			{ action: "resume", itemId: "q" },
		]) {
			await expect(request("session.queue", bad, key)).rejects.toMatchObject({ code: "invalid_frame" });
		}
		runtime.queue = { paused: true, entries: [{ id: "q", behavior: "followUp", displayText: "q" }] };
		await expect(request("session.queue", { action: "guide", itemId: "q" }, key)).rejects.toMatchObject({
			code: "busy",
		});
		await expect(
			request("session.prompt", { text: "go", streamingBehavior: "unexpected" }, key),
		).rejects.toMatchObject({ code: "invalid_frame" });
		await expect(
			request("session.prompt", { text: "later", streamingBehavior: "followUp" }, key),
		).rejects.toMatchObject({ code: "busy" });
		const decision = plans.handle({ sessionId: "rt-work", requestId: "p", plan: "check" });
		await expect(request("session.queue", { action: "resume" }, key)).rejects.toMatchObject({ code: "busy" });
		await expect(request("session.prompt", { text: "go", streamingBehavior: "followUp" }, key)).rejects.toMatchObject(
			{ code: "busy" },
		);
		expect(runtime.resumeQueue).not.toHaveBeenCalled();
		expect(runtime.guideQueuedMessage).not.toHaveBeenCalled();
		expect(runtime.queuePromptIfRunning).not.toHaveBeenCalled();
		expect(prompts).toHaveLength(0);
		plans.respond("p", { decision: "approve" });
		await decision;
		mirror.stop();
	});

	it("pages past 80 entries, filters before slicing, and keeps a bounded live first page", async () => {
		const { mirror, request, emitted, changeCatalog } = harness({}, 87);
		await mirror.start();
		const page = (before?: string) =>
			request("session.list", { before }) as Promise<{ sessions: { id: string }[]; hasMore: boolean }>;
		const first = await page();
		expect(first.sessions).toHaveLength(80);
		expect(first.hasMore).toBe(true);
		const second = await page(first.sessions.at(-1)?.id);
		expect(second.hasMore).toBe(false);
		expect(new Set([...first.sessions, ...second.sessions].map((s) => s.id)).size).toBe(89);
		expect(await page("removed")).toEqual({ sessions: [], hasMore: false });
		expect(await request("session.list", { projectCwd: PROJECT_CWD })).toMatchObject({
			sessions: [{ id: keyForPath(PROJECT_PATH) }],
		});
		expect(await request("project.list")).toMatchObject({ projects: [{ sessionCount: 88 }, { sessionCount: 1 }] });
		changeCatalog();
		await vi.waitFor(() => expect(emitted.find((e) => e.name === "session.list")?.payload).toMatchObject(first));
		mirror.stop();
	});

	it("notifies of a live plan, preserves it across updates, and resolves only the matching session", async () => {
		const plans = new DesktopPlanReviewBroker();
		const { mirror, request, emitted, runtime } = harness({ planReviews: plans });
		await mirror.start();
		const key = keyForPath(PROJECT_PATH);
		await request("session.list");
		await request("session.open", undefined, key);
		runtime.streaming.add("rt-work");
		const decision = plans.handle({ sessionId: "rt-work", requestId: "approve-me", plan: "Review exactly this" });
		const lastState = () => emitted.filter((e) => e.name === "session.state" && e.sessionId === key).at(-1)?.payload;
		const waiting = { status: "waiting_input", pendingPlanReview: true };
		await vi.waitFor(() => expect(lastState()).toMatchObject(waiting));
		expect(await request("session.history", undefined, key)).toMatchObject({ state: waiting });
		expect(await request("session.activity", undefined, key)).toMatchObject({
			plan: { content: "Review exactly this", pendingRequestId: "approve-me" },
		});
		const list = (await request("session.list")) as { sessions: unknown[] };
		expect(list.sessions[0]).toMatchObject({ id: key, ...waiting });
		runtime.emit("rt-work", { type: "usage.update" });
		expect(lastState()).toMatchObject(waiting);
		const response = { requestId: "approve-me", decision: "approve" };
		await expect(request("session.plan.respond", response, keyForPath(CONVERSATION_PATH))).rejects.toMatchObject({
			code: "not_found",
		});
		await request("session.plan.respond", response, key);
		await expect(decision).resolves.toEqual({ decision: "approve" });
		await vi.waitFor(() => expect(lastState()).toMatchObject({ status: "running" }));
		expect(lastState()).not.toHaveProperty("pendingPlanReview", true);
		await expect(request("session.plan.respond", response, key)).rejects.toMatchObject({ code: "not_found" });
		mirror.stop();
	});

	it("only publishes complete chunked attachments and binds continuations to one phone and session", async () => {
		const { mirror, request, uploads, prompts } = harness();
		await mirror.start();
		await request("session.list");
		const key = keyForPath(PROJECT_PATH);
		const send = (chunk: unknown, device = "p", sessionId = key) =>
			mirror.handleRequest(
				{
					type: "request",
					method: "session.upload",
					requestId: "r",
					sessionId,
					payload: { name: "spec.pdf", kind: "file", chunk },
				},
				device,
			);
		const chunk = Buffer.alloc(512 * 1024, 4);
		const piece = { offset: 0, total: 2 * chunk.length, data: chunk.toString("base64") };
		const { transferId } = (await send(piece)) as { transferId: string };
		expect(uploads).toHaveLength(0);
		const next = { ...piece, offset: chunk.length, transferId };
		await expect(send(next, "other")).rejects.toMatchObject({ code: "not_found" });
		await expect(send(next, "p", keyForPath(CONVERSATION_PATH))).rejects.toMatchObject({ code: "not_found" });
		await expect(send({ ...next, offset: 1 })).rejects.toMatchObject({ code: "invalid_frame" });
		const { uploadId } = (await send(next)) as { uploadId: string };
		await expect(send(next)).rejects.toMatchObject({ code: "not_found" });
		expect(uploads).toEqual([{ sessionKey: key, kind: "file", name: "spec.pdf", bytes: piece.total }]);
		await request("session.prompt", { text: "read", attachments: [uploadId] }, key);
		expect(prompts[0]?.attachments).toEqual([{ kind: "file", path: "/uploads/1/spec.pdf" }]);
		mirror.stop();
	});

	it("imports a 10 MiB knowledge file only after the final acknowledged range", async () => {
		const imported: Buffer[] = [];
		const { mirror } = harness({
			knowledge: {
				list: async () => ({ processing: false, bases: [] }),
				listDir: async (kbId, relPath) => ({ kbId, relPath, entries: [] }),
				scanNow: async () => ({ skipped: false }),
				createBase: async () => undefined,
				deleteTarget: async () => undefined,
				uploadFile: async (kbId, name, bytes) => {
					expect([kbId, name]).toEqual(["books", "handbook.pdf"]);
					imported.push(bytes);
				},
				readFile: async () => ({ name: "a.md", mimeType: "text/markdown", dataBase64: "", size: 0, isWiki: false }),
			},
		});
		await mirror.start();
		const send = (chunk: unknown, kbId = "books") =>
			mirror.handleRequest(
				{
					type: "request",
					method: "knowledge.upload",
					requestId: "r",
					payload: { name: "handbook.pdf", kbId, chunk },
				},
				"phone",
			);
		const total = 10 * 1024 * 1024;
		const part = 512 * 1024;
		let transferId: string | undefined;
		for (let offset = 0; offset < total; offset += part) {
			const data = Buffer.alloc(part, offset / part).toString("base64");
			const frame = { total, offset, transferId, data };
			if (offset === part) await expect(send(frame, "other")).rejects.toMatchObject({ code: "not_found" });
			expect(imported).toHaveLength(0);
			const result = await send(frame);
			if (offset + part === total) {
				expect(result).toEqual({ uploaded: true });
			} else {
				expect(result).toMatchObject({ transferId: transferId ?? expect.any(String), nextOffset: offset + part });
				transferId = (result as { transferId: string }).transferId;
			}
		}
		expect(imported).toHaveLength(1);
		expect(imported[0]?.byteLength).toBe(total);
		for (let offset = 0; offset < total; offset += part) {
			expect(imported[0]?.subarray(offset, offset + part).equals(Buffer.alloc(part, offset / part))).toBe(true);
		}
		mirror.stop();
	});

	it("lists sessions across the conversation root and every project with opaque ids", async () => {
		const { mirror, request, runtime } = harness();
		await mirror.start();
		runtime.running.add(PROJECT_PATH);
		const result = (await request("session.list")) as { sessions: Array<Record<string, unknown>> };
		expect(
			result.sessions.map((session) => [session.id, session.title, session.projectName, session.status]),
		).toEqual([
			[keyForPath(CONVERSATION_PATH), "整理周报", "对话", "idle"],
			[keyForPath(PROJECT_PATH), "修复登录页 bug", "project", "running"],
		]);
		expect(JSON.stringify(result)).not.toContain(".jsonl");
		const projects = (await request("project.list")) as { projects: Array<Record<string, unknown>> };
		expect(projects.projects.map((project) => [project.name, project.kind, project.sessionCount])).toEqual([
			["对话", "conversation", 1],
			["project", "project", 1],
		]);
		mirror.stop();
	});

	it("presents the same materials on a committed edit, a desktop replay and reopening history", async () => {
		const { mirror, request, emitted, runtime } = harness();
		await mirror.start();
		await request("session.list");
		const key = keyForPath(PROJECT_PATH);
		await request("session.open", undefined, key);
		const history: HistoryEntry[] = [];
		vi.spyOn(runtime, "getFullHistory").mockImplementation(() => history);
		const expected = [];
		for (const timestamp of [1001, 1002]) {
			const user = {
				role: "user" as const,
				timestamp,
				content: [
					{ type: "text" as const, text: ATTACHMENT_ONLY_PROMPT_TEXT },
					{ type: "image" as const, mimeType: "image/png", data: "secret" },
				],
			};
			const entryId = `user-${timestamp}`;
			runtime.messages.set("rt-work", [user]);
			history.push(
				{
					type: "prompt_attachments_marker",
					timestamp: "now",
					attachments: [{ kind: "file", path: `/private/${timestamp}.md` }],
				},
				{ type: "message", entryId, message: user },
			);
			if (timestamp === 1002) runtime.emit("rt-work", { type: "session.lifecycle", phase: "agent_start" });
			runtime.emit("rt-work", {
				type: "conversation.message.appended",
				turnId: "t",
				entryId,
				messageId: entryId,
				message: user,
			});
			expected.push({
				kind: "user",
				text: "",
				at: timestamp,
				materials: [{ kind: "file", name: `${timestamp}.md` }, { kind: "image" }],
			});
		}
		expect(emitted.filter((e) => e.name === "session.message").map((e) => e.payload)).toEqual(expected);
		expect(await request("session.history", { limit: 20 }, key)).toMatchObject({ entries: expected });
		mirror.stop();
	});

	it("keeps skills as text and echoes what the phone typed", async () => {
		const { mirror, request, emitted, prompts } = harness();
		await mirror.start();
		await request("session.list");
		const key = keyForPath(CONVERSATION_PATH);
		await request("session.open", undefined, key);

		await request("session.prompt", { text: '@skill:"pdf tools" 写周报' }, key);
		expect(prompts).toEqual([{ sessionId: "rt-chat", text: '@skill:"pdf tools" 写周报' }]);
		expect(emitted.find((event) => event.name === "session.message")?.payload).toMatchObject({
			kind: "user",
			text: '@skill:"pdf tools" 写周报',
		});
		mirror.stop();
	});

	it("lists skills scoped to a known project only, without needing a session", async () => {
		const { request, skillScopes } = harness();
		const result = (await request("skill.list", { cwd: PROJECT_CWD })) as { skills: Array<{ name: string }> };
		expect(result.skills.map((skill) => skill.name)).toEqual(["pdf"]);
		await request("skill.list", { cwd: "/etc" });
		await request("skill.list", { cwd: CONVERSATION_CWD });
		await request("skill.list");
		expect(skillScopes).toEqual([PROJECT_CWD, undefined, undefined, undefined]);
	});

	it("sends the first piece of a reply at once and batches the rest of each window", async () => {
		const { mirror, request, runtime, emitted } = harness();
		await mirror.start();
		await request("session.list");
		await request("session.open", undefined, keyForPath(CONVERSATION_PATH));
		const deltas = () =>
			emitted
				.filter((event) => (event.payload as { kind?: string }).kind === "assistant_delta")
				.map((event) => (event.payload as { text: string }).text);
		const say = (delta: string) =>
			runtime.emit("rt-chat", { channel: "assistant", type: "text_delta", contentIndex: 0, delta } as never);

		say("A");
		await Promise.resolve();
		expect(deltas()).toEqual(["A"]);
		say("B");
		say("C");
		await Promise.resolve();
		expect(deltas()).toEqual(["A"]);
		await flush();
		expect(deltas()).toEqual(["A", "BC"]);

		// After a quiet window the next piece is immediate again.
		await flush();
		say("D");
		await Promise.resolve();
		expect(deltas()).toEqual(["A", "BC", "D"]);
		mirror.stop();
	});

	it("runs a phone-originated turn: echoes the prompt, streams coalesced text and tool phases, ends the turn", async () => {
		const { mirror, request, runtime, emitted, prompts } = harness();
		await mirror.start();
		await request("session.list");
		const key = keyForPath(CONVERSATION_PATH);

		const opened = (await request("session.open", undefined, key)) as { state: { status: string; model?: string } };
		expect(opened.state).toMatchObject({ status: "idle", model: "Claude Fable 5.1" });

		await request("session.prompt", { text: "继续" }, key);
		expect(prompts).toEqual([{ sessionId: "rt-chat", text: "继续" }]);
		expect(
			emitted.map((event) => [
				event.name,
				(event.payload as { kind?: string; status?: string }).kind ?? (event.payload as { status?: string }).status,
			]),
		).toEqual([
			["session.message", "user"],
			["session.state", "running"],
		]);
		emitted.length = 0;

		// The runtime now reports the turn; the user message must not be echoed twice.
		runtime.messages.set("rt-chat", [{ role: "user", content: "继续", timestamp: 5 } as Message]);
		runtime.emit("rt-chat", { type: "session.lifecycle", phase: "agent_start" } as never);
		runtime.emit("rt-chat", { channel: "assistant", type: "text_delta", contentIndex: 0, delta: "好" } as never);
		runtime.emit("rt-chat", { channel: "assistant", type: "text_delta", contentIndex: 0, delta: "的" } as never);
		runtime.emit("rt-chat", { channel: "assistant", type: "text_delta", contentIndex: 0, delta: "，" } as never);
		runtime.emit("rt-chat", {
			type: "tool.start",
			toolCallId: "t1",
			toolName: "web_search",
			args: { q: "x" },
		} as never);
		runtime.emit("rt-chat", {
			type: "tool.end",
			toolCallId: "t1",
			toolName: "web_search",
			isError: false,
			result: "ok",
			durationMs: 12,
		} as never);
		runtime.emit("rt-chat", {
			channel: "assistant",
			type: "text_delta",
			contentIndex: 0,
			delta: "完成了。",
		} as never);
		runtime.emit("rt-chat", { type: "session.lifecycle", phase: "agent_end" } as never);
		await flush();

		const names = emitted
			.filter((event) => event.name !== "session.list")
			.map((event) => `${event.name}:${JSON.stringify(event.payload)}`);
		expect(names.filter((name) => name.includes('"kind":"user"'))).toEqual([]);
		// The first piece goes out at once; what follows inside the window is batched.
		expect(names).toContain('session.message:{"kind":"assistant_delta","text":"好"}');
		expect(names).toContain('session.message:{"kind":"assistant_delta","text":"的，"}');
		expect(names).toContain(
			'session.tool:{"toolCallId":"t1","toolName":"web_search","phase":"started","args":"{\\"q\\":\\"x\\"}"}',
		);
		expect(names).toContain('session.message:{"kind":"assistant_delta","text":"完成了。"}');
		expect(names.some((name) => name.startsWith('session.message:{"kind":"turn_end"'))).toBe(true);
		expect(names.at(-1)).toBe('session.state:{"status":"completed"}');
		expect(emitted.filter((event) => event.name !== "session.list").every((event) => event.sessionId === key)).toBe(
			true,
		);
		mirror.stop();
	});

	it("replays a desktop-originated user message and relays questions both ways", async () => {
		const { mirror, request, runtime, emitted, broker } = harness();
		await mirror.start();
		await request("session.list");
		const key = keyForPath(PROJECT_PATH);

		// The desktop window starts a turn: the mirror follows it via running-changed.
		runtime.messages.set("rt-work", [{ role: "user", content: "把测试跑一遍", timestamp: 10 } as Message]);
		runtime.setRunning(PROJECT_PATH, "rt-work", true);
		await flush();
		runtime.emit("rt-work", { type: "session.lifecycle", phase: "agent_start" } as never);
		await flush();
		expect(
			emitted.some(
				(event) => event.name === "session.message" && (event.payload as { text?: string }).text === "把测试跑一遍",
			),
		).toBe(true);
		expect(emitted.some((event) => event.name === "session.list")).toBe(true);
		emitted.length = 0;

		broker.setInteractiveHandler(() => new Promise(() => undefined));
		const pending = broker.handle({
			requestId: "q1",
			sessionId: "rt-work",
			questions: [{ question: "覆盖旧文件？", header: "确认", options: [{ label: "是", description: "" }] }],
		});
		await flush();
		expect(emitted.map((event) => event.name)).toEqual(["session.input", "session.state"]);
		expect(emitted[1]?.payload).toMatchObject({ status: "waiting_input", pendingQuestion: { requestId: "q1" } });

		// The turn keeps reporting usage while it waits; that must not tell the phone the question is gone.
		runtime.emit("rt-work", { type: "usage.update", contextPercent: 40 } as never);
		await flush();
		expect(emitted[2]).toMatchObject({
			name: "session.state",
			payload: { status: "waiting_input", contextPercent: 40, pendingQuestion: { requestId: "q1" } },
		});
		emitted.splice(2);

		await expect(
			request("session.respond", { requestId: "q1", cancelled: true, answers: [] }, keyForPath(CONVERSATION_PATH)),
		).rejects.toMatchObject({ code: "not_found" });

		await request(
			"session.respond",
			{ requestId: "q1", cancelled: false, answers: [{ question: "覆盖旧文件？", answers: ["是"] }] },
			key,
		);
		await expect(pending).resolves.toEqual({
			cancelled: false,
			answers: [{ question: "覆盖旧文件？", answers: ["是"] }],
		});
		await flush();
		expect(emitted.map((event) => event.name)).toEqual([
			"session.input",
			"session.state",
			"session.input",
			"session.state",
		]);
		expect(emitted[2]?.payload).toEqual({ kind: "resolved", requestId: "q1" });
		expect(emitted[3]?.payload).not.toHaveProperty("pendingQuestion");

		await request("session.abort", undefined, key);
		expect(runtime.aborted).toEqual(["rt-work"]);
		mirror.stop();
	});

	it("hands a prompt the pictures and files the phone uploaded first, each upload used once", async () => {
		const { mirror, request, prompts, uploads } = harness();
		await mirror.start();
		await request("session.list");
		const key = keyForPath(CONVERSATION_PATH);
		const photo = (await request(
			"session.upload",
			{
				kind: "image",
				name: "photo.jpg",
				mimeType: "image/jpeg",
				data: Buffer.from("jpeg bytes").toString("base64"),
			},
			key,
		)) as { uploadId: string };
		const notes = (await request(
			"session.upload",
			{ kind: "file", name: "notes.txt", mimeType: "text/plain", data: Buffer.from("hello").toString("base64") },
			key,
		)) as { uploadId: string };
		expect(uploads).toEqual([
			{ sessionKey: key, kind: "image", name: "photo.jpg", bytes: 10 },
			{ sessionKey: key, kind: "file", name: "notes.txt", bytes: 5 },
		]);

		await request("session.prompt", { text: "看看这些", attachments: [photo.uploadId, notes.uploadId] }, key);
		expect(prompts).toEqual([
			{
				sessionId: "rt-chat",
				text: "看看这些",
				attachments: [
					{ kind: "image", path: "/uploads/1/photo.jpg" },
					{ kind: "file", path: "/uploads/2/notes.txt" },
				],
			},
		]);
		await expect(
			request("session.prompt", { text: "again", attachments: [photo.uploadId] }, key),
		).rejects.toMatchObject({ code: "not_found" });
		mirror.stop();
	});

	it("keeps an upload usable when the prompt is refused as busy, and gives it to only one prompt after that", async () => {
		const { mirror, request, prompts, runtime } = harness();
		await mirror.start();
		await request("session.list");
		const key = keyForPath(CONVERSATION_PATH);
		const { uploadId } = (await request(
			"session.upload",
			{ kind: "file", name: "notes.txt", mimeType: "text/plain", data: Buffer.from("hello").toString("base64") },
			key,
		)) as { uploadId: string };
		const send = () => request("session.prompt", { text: "看看这个", attachments: [uploadId] }, key);

		runtime.streaming.add("rt-chat");
		await expect(send()).rejects.toMatchObject({ code: "busy" });
		await expect(send()).rejects.toMatchObject({ code: "busy" });
		expect(prompts).toEqual([]);

		runtime.streaming.delete("rt-chat");
		const [first, second] = await Promise.allSettled([send(), send()]);
		expect(first).toMatchObject({ status: "fulfilled", value: { accepted: true } });
		expect(second).toMatchObject({ status: "rejected", reason: { code: "not_found" } });
		expect(prompts).toEqual([
			{
				sessionId: "rt-chat",
				text: "看看这个",
				attachments: [{ kind: "file", path: "/uploads/1/notes.txt" }],
			},
		]);
		mirror.stop();
	});

	it("refuses uploads that are empty, oversized, or used from another session", async () => {
		const { mirror, request } = harness();
		await mirror.start();
		await request("session.list");
		const chat = keyForPath(CONVERSATION_PATH);
		const work = keyForPath(PROJECT_PATH);
		await expect(request("session.upload", { kind: "file", name: "x", data: "" }, chat)).rejects.toMatchObject({
			code: "invalid_frame",
		});
		const huge = Buffer.alloc(800 * 1024).toString("base64");
		await expect(request("session.upload", { kind: "file", name: "x", data: huge }, chat)).rejects.toMatchObject({
			code: "invalid_frame",
		});
		const upload = (await request(
			"session.upload",
			{ kind: "file", name: "a.txt", mimeType: "text/plain", data: Buffer.from("a").toString("base64") },
			chat,
		)) as { uploadId: string };
		await expect(
			request("session.prompt", { text: "hi", attachments: [upload.uploadId] }, work),
		).rejects.toMatchObject({ code: "not_found" });
		mirror.stop();
	});

	it("lists models with the desktop's thinking menu and switches model and level", async () => {
		const { mirror, request, runtime } = harness();
		await mirror.start();
		await request("session.list");
		const key = keyForPath(CONVERSATION_PATH);
		const listed = (await request("model.list", undefined, key)) as { models: Array<Record<string, unknown>> };
		expect(listed.models.map((model) => [model.key, model.name, model.thinkingLevels, model.supportsImage])).toEqual([
			["anthropic/claude-fable-5-1", "Claude Fable 5.1", ["off", "low", "medium", "high"], true],
			["zai/glm-5", "GLM 5", ["none", "minimal", "low", "medium", "high", "max"], false],
			["local/tiny", "tiny", [], false],
		]);

		const configured = (await request("session.configure", { modelKey: "zai/glm-5", thinkingLevel: "max" }, key)) as {
			state: Record<string, unknown>;
		};
		expect(runtime.settings).toEqual([
			{ sessionId: "rt-chat", patch: { modelKey: "zai/glm-5", thinkingLevel: "max" } },
		]);
		expect(configured.state).toMatchObject({ modelKey: "zai/glm-5", thinkingLevel: "max" });
		await expect(request("session.configure", { modelKey: "nope/none" }, key)).rejects.toMatchObject({
			code: "not_found",
		});
		runtime.streaming.add("rt-chat");
		await expect(request("session.configure", { thinkingLevel: "low" }, key)).rejects.toMatchObject({ code: "busy" });
		mirror.stop();
	});

	it("rejects prompts for busy sessions and unknown ids with protocol-mappable errors", async () => {
		const { mirror, request, runtime } = harness();
		await mirror.start();
		await request("session.list");
		const key = keyForPath(CONVERSATION_PATH);
		await request("session.open", undefined, key);
		runtime.streaming.add("rt-chat");
		await expect(request("session.prompt", { text: "again" }, key)).rejects.toMatchObject({ code: "busy" });
		await expect(request("session.open", undefined, "nope")).rejects.toMatchObject({ code: "not_found" });
		mirror.stop();
	});

	it("renames a session the way the sidebar does and returns the new title", async () => {
		const { mirror, request, names } = harness();
		await mirror.start();
		await request("session.list");
		const key = keyForPath(PROJECT_PATH);
		const renamed = (await request("session.rename", { title: "  修登录页  " }, key)) as {
			session: { title: string };
		};
		expect(names.get(PROJECT_PATH)).toBe("修登录页");
		expect(renamed.session.title).toBe("修登录页");
		await expect(request("session.rename", { title: "   " }, key)).rejects.toMatchObject({ code: "invalid_frame" });
		mirror.stop();
	});

	it("pins and unpins through the desktop's pins and keeps pinned sessions listed", async () => {
		const { mirror, request, emitted } = harness();
		await mirror.start();
		await request("session.list");
		const key = keyForPath(PROJECT_PATH);
		const pinned = (await request("session.pin", { pinned: true }, key)) as { session: { pinnedAt?: number } };
		expect(pinned.session.pinnedAt).toBe(1);
		await flush();
		expect(emitted.some((event) => event.name === "session.list")).toBe(true);
		const unpinned = (await request("session.pin", { pinned: false }, key)) as { session: { pinnedAt?: number } };
		expect(unpinned.session.pinnedAt).toBeUndefined();
		mirror.stop();
	});

	it("tells the phone when the desktop pins, renames or deletes a session", async () => {
		const { mirror, request, emitted, pins, changeCatalog } = harness();
		await mirror.start();
		await request("session.list");
		pins.set(CONVERSATION_PATH, 7);
		changeCatalog();
		await flush();
		const lists = emitted.filter((event) => event.name === "session.list");
		expect(lists).toHaveLength(1);
		const sessions = (lists[0]?.payload as { sessions: Array<{ id: string; pinnedAt?: number }> }).sessions;
		expect(sessions.find((session) => session.id === keyForPath(CONVERSATION_PATH))?.pinnedAt).toBe(7);
		mirror.stop();
	});

	it("deletes an idle session and forgets it, but refuses one mid-turn", async () => {
		const { mirror, request, runtime, deleted } = harness();
		await mirror.start();
		await request("session.list");
		const chat = keyForPath(CONVERSATION_PATH);
		await request("session.open", undefined, chat);
		runtime.streaming.add("rt-chat");
		await expect(request("session.delete", undefined, chat)).rejects.toMatchObject({ code: "busy" });
		expect(deleted.size).toBe(0);
		runtime.streaming.delete("rt-chat");
		expect(await request("session.delete", undefined, chat)).toEqual({ deleted: true });
		expect([...deleted]).toEqual([CONVERSATION_PATH]);
		await expect(request("session.open", undefined, chat)).rejects.toMatchObject({ code: "not_found" });
		const list = (await request("session.list")) as { sessions: Array<{ id: string }> };
		expect(list.sessions.map((session) => session.id)).toEqual([keyForPath(PROJECT_PATH)]);
		mirror.stop();
	});

	it("answers file requests against the session's own working directory, not its project", async () => {
		const { request, fileCalls } = harness();
		await request("session.list");
		const key = keyForPath(CONVERSATION_PATH);
		await request("file.list", { path: "out" }, key);
		await request("file.read", { path: "a.md", offset: 0 }, key);
		await expect(request("file.stat", { path: "~/.ssh/id_rsa" }, key)).rejects.toMatchObject({ code: "forbidden" });
		expect(fileCalls).toEqual([
			{ method: "list", cwd: `${CONVERSATION_CWD}/chat`, payload: { path: "out" } },
			{ method: "read", cwd: `${CONVERSATION_CWD}/chat`, payload: { path: "a.md", offset: 0 } },
			{ method: "stat", cwd: `${CONVERSATION_CWD}/chat`, payload: { path: "~/.ssh/id_rsa" } },
		]);
		await expect(request("file.list", {}, "unknown")).rejects.toMatchObject({ code: "not_found" });
	});

	it("restricts file operations to this pairing and rechecks permission before changing the session directory", async () => {
		let granted = true;
		let revokeDuringRequest = false;
		const run = vi.fn(async (_cwd: string, _payload: unknown, guard: () => void) => {
			if (revokeDuringRequest) granted = false;
			guard();
			return { status: "changed" as const, path: "notes" };
		});
		const { mirror, request, runtime } = harness({
			deviceStatus: (id) => ({
				fileManagement: id === "phone" && granted,
				deviceName: "device",
				lanEndpoints: [],
				relayEnabled: false,
				runningSessionCount: 0,
			}),
			fileManagement: { run },
		});
		await request("session.list");
		const sessionId = keyForPath(CONVERSATION_PATH);
		const payload = { action: "createFolder", directory: "", name: "notes", cwd: "/other" };
		const manage = (deviceId: string) =>
			mirror.handleRequest({ type: "request", method: "file.manage", requestId: "m", sessionId, payload }, deviceId);
		await expect(manage("wrong")).rejects.toMatchObject({ code: "forbidden" });
		expect(await manage("phone")).toEqual({ status: "changed", path: "notes" });
		expect(run).toHaveBeenCalledWith(`${CONVERSATION_CWD}/chat`, payload, expect.any(Function));
		revokeDuringRequest = true;
		await expect(manage("phone")).rejects.toMatchObject({ code: "forbidden" });
		granted = true;
		runtime.resolveSessionAccess.mockResolvedValue({
			readHistory: true,
			resume: false,
			rename: false,
			delete: false,
		});
		await expect(manage("phone")).rejects.toMatchObject({ code: "forbidden" });
		expect(run).toHaveBeenCalledTimes(2);
	});

	it("uses the live session directory for edits and Git diffs and rechecks session access", async () => {
		const snapshot = { text: "a", version: "a".repeat(64) };
		const save = vi.fn(async () => ({ version: "b".repeat(64) }));
		const edit = vi.fn(async () => snapshot);
		const gitDiff = vi.fn(async () => ({
			path: "a.md",
			staged: "",
			unstaged: "+b",
			truncated: false,
			binary: false,
		}));
		const { request, runtime } = harness({ fileEditor: { edit, save }, gitDiff });
		const id = keyForPath(CONVERSATION_PATH);
		const cwd = `${CONVERSATION_CWD}/chat`;
		const path = "a.md";
		await request("session.list");
		await expect(request("file.edit", { path, cwd: "/other" }, id)).resolves.toEqual(snapshot);
		expect(edit).toHaveBeenCalledWith(cwd, { path });
		await expect(request("file.save", { path, ...snapshot, text: "b", force: true }, id)).resolves.toEqual({
			version: "b".repeat(64),
		});
		expect(save).toHaveBeenCalledWith(cwd, { path, version: snapshot.version, text: "b" }, expect.any(Function));
		await expect(request("project.git.diff", { path, cwd: "/other" }, id)).resolves.toMatchObject({ unstaged: "+b" });
		expect(gitDiff).toHaveBeenCalledWith(cwd, path);
		runtime.resolveSessionAccess.mockResolvedValue({
			readHistory: true,
			resume: false,
			rename: false,
			delete: false,
		});
		await expect(request("file.save", { ...snapshot, path }, id)).rejects.toMatchObject({ code: "forbidden" });
		expect(save).toHaveBeenCalledTimes(1);
		runtime.resolveSessionAccess.mockResolvedValue(undefined);
		for (const method of ["file.edit", "file.save", "project.git.diff"] as const) {
			await expect(request(method, { path, cwd })).rejects.toMatchObject({ code: "not_found" });
			await expect(request(method, { path }, id)).rejects.toMatchObject({ code: "forbidden" });
		}
		expect(gitDiff).toHaveBeenCalledTimes(1);
	});

	it("answers tool.result with the whole result that history only previews", async () => {
		const { mirror, request, runtime } = harness();
		await mirror.start();
		await request("session.list");
		const key = keyForPath(CONVERSATION_PATH);
		await request("session.open", undefined, key);
		const text = JSON.stringify({ results: Array.from({ length: 100 }, (_, id) => ({ id, name: `小区 ${id}` })) });
		runtime.messages.set("rt-chat", [
			{
				role: "toolResult",
				toolCallId: "t1",
				toolName: "jsk_focus_parcels",
				content: [{ type: "text", text }],
				isError: false,
				timestamp: 5,
			} as Message,
		]);

		expect(await request("tool.result", { toolCallId: "t1" }, key)).toEqual({
			toolCallId: "t1",
			toolName: "jsk_focus_parcels",
			result: text,
			isError: false,
		});
		await expect(request("tool.result", { toolCallId: "t9" }, key)).rejects.toMatchObject({ code: "not_found" });
		await expect(request("tool.result", {}, key)).rejects.toMatchObject({ code: "invalid_frame" });
		await expect(request("tool.result", { toolCallId: "t1" }, "unknown")).rejects.toMatchObject({
			code: "not_found",
		});
		mirror.stop();
	});

	it("uses the current library profile for a new project chat before sending its first prompt", async () => {
		const reviewer = {
			id: "review",
			name: "Reviewer",
			libraryHandle: "reviewer",
			role: "",
			description: "Review changes",
		};
		let available = [reviewer];
		const { mirror, request, createdProfiles, prompts } = harness({ sessionAgents: async () => available });
		await mirror.start();
		const send = (payload: unknown) =>
			mirror.handleRequest({ type: "request", requestId: "a", method: "session.agent.create", payload }, "phone");
		const catalog = await mirror.handleRequest(
			{ type: "request", requestId: "c", method: "session.agents" },
			"phone",
		);
		expect(catalog).toEqual({ agents: [reviewer] });
		const input = { agentProfileId: reviewer.id, projectCwd: PROJECT_CWD };
		await expect(request("session.agent.create", input)).rejects.toMatchObject({ code: "forbidden" });
		for (const invalid of [{}, { agentProfileId: " " }, { ...input, projectCwd: 2 }, { ...input, spaceId: {} }]) {
			await expect(send(invalid)).rejects.toMatchObject({ code: "invalid_frame" });
		}
		await expect(send({ ...input, projectCwd: "/unknown" })).rejects.toMatchObject({ code: "not_found" });
		await expect(send({ ...input, agentProfileId: "team-copy" })).rejects.toMatchObject({ code: "not_found" });
		available = [];
		await expect(send(input)).rejects.toMatchObject({ code: "not_found" });
		expect(createdProfiles).toEqual([]);
		available = [reviewer];
		const result = (await send(input)) as { agentProfileId: string; session: { id: string; projectCwd: string } };
		expect(result.agentProfileId).toBe(reviewer.id);
		expect(result.session.projectCwd).toBe(PROJECT_CWD);
		expect(createdProfiles).toEqual([reviewer.id]);
		await request("session.prompt", { text: "Read changes" }, result.session.id);
		expect(prompts).toMatchObject([{ sessionId: "rt-new", text: "Read changes" }]);
		mirror.stop();
	});

	it("creates a session in the conversation root by default and returns its summary", async () => {
		const { mirror, request } = harness();
		await mirror.start();
		const created = (await request("session.create")) as { session: { id: string; projectName: string } };
		expect(created.session.projectName).toBe("对话");
		expect(created.session.id).toMatch(/^[0-9a-f]{24}$/);
		mirror.stop();
	});

	it("coalesces rapid toolcall_delta and tool.update events and preserves final toolcall_end / tool.end", async () => {
		const { mirror, request, runtime, emitted } = harness();
		await mirror.start();
		await request("session.list");
		const key = keyForPath(CONVERSATION_PATH);
		await request("session.open", undefined, key);
		emitted.length = 0;

		for (let i = 1; i <= 20; i += 1) {
			runtime.emit("rt-chat", {
				channel: "assistant",
				type: "toolcall_delta",
				contentIndex: 0,
				partial: {
					content: [{ type: "toolCall", id: "tc-1", name: "write", arguments: { step: i } }],
				},
			} as never);
		}
		// Leading edge sends the first chunk immediately; intermediate bursts wait for the coalesce window.
		const toolEventsBeforeEnd = emitted.filter((e) => e.name === "session.tool");
		expect(toolEventsBeforeEnd).toHaveLength(1);
		expect(toolEventsBeforeEnd[0]?.payload).toMatchObject({
			toolCallId: "tc-1",
			phase: "generating",
			args: '{"step":1}',
		});

		// toolcall_end drops the pending intermediate delta and emits the final arguments once.
		runtime.emit("rt-chat", {
			channel: "assistant",
			type: "toolcall_end",
			contentIndex: 0,
			partial: {
				content: [{ type: "toolCall", id: "tc-1", name: "write", arguments: { step: 21 } }],
			},
		} as never);
		await flush();
		const generating = emitted
			.filter((e) => e.name === "session.tool")
			.map((e) => (e.payload as { args?: string }).args);
		expect(generating).toEqual(['{"step":1}', '{"step":21}']);

		// Rapid tool.update bursts also coalesce to leading + trailing latest snapshot.
		emitted.length = 0;
		for (let i = 1; i <= 15; i += 1) {
			runtime.emit("rt-chat", {
				channel: "runtime",
				type: "tool.update",
				toolCallId: "tc-1",
				toolName: "bash",
				partialResult: `line ${i}`,
			} as never);
		}
		expect(emitted.filter((e) => e.name === "session.tool")).toHaveLength(1);
		await flush();
		const updated = emitted
			.filter((e) => e.name === "session.tool")
			.map((e) => (e.payload as { result?: string }).result);
		expect(updated).toEqual(["line 1", "line 15"]);
		mirror.stop();
	});

	it("stops cleanly and no longer reacts to runtime events", async () => {
		const { mirror, request, runtime, emitted } = harness();
		await mirror.start();
		await request("session.list");
		await request("session.open", undefined, keyForPath(CONVERSATION_PATH));
		mirror.stop();
		emitted.length = 0;
		runtime.emit("rt-chat", { channel: "assistant", type: "text_delta", contentIndex: 0, delta: "late" } as never);
		runtime.setRunning(PROJECT_PATH, "rt-work", true);
		await flush();
		expect(emitted).toEqual([]);
	});

	it("coalesces task updates only for paired phones that requested them and releases listeners", async () => {
		const send = vi.fn(async () => undefined);
		const listeners = new Set<() => void>();
		const change = () => {
			for (const listener of listeners) listener();
		};
		const { mirror, request } = harness({
			emitTo: send,
			automations: {
				onChanged: (listener) => {
					listeners.add(listener);
					return () => listeners.delete(listener);
				},
				models: () => [],
				list: async () => [],
				toggle: vi.fn(),
				runNow: vi.fn(),
				abort: vi.fn(),
				create: vi.fn(),
				update: vi.fn(),
				sessionCandidates: vi.fn(),
				history: vi.fn(),
				projectHistory: vi.fn(),
				delete: vi.fn(),
			},
		});
		const list = (phone: string, payload?: unknown) =>
			mirror.handleRequest({ type: "request", requestId: "query", method: "automation.list", payload }, phone);
		vi.useFakeTimers();
		try {
			await mirror.start();
			await expect(request("automation.list", { watch: true })).rejects.toMatchObject({ code: "forbidden" });
			await expect(list("old", { watch: 1 })).rejects.toMatchObject({ code: "invalid_frame" });
			await expect(list("old")).resolves.toEqual({ tasks: [] });
			await list("one", { watch: true });
			await list("one", { watch: true });
			await list("two", { watch: true });
			change();
			change();
			mirror.forgetDevice("one");
			await vi.runOnlyPendingTimersAsync();
			expect(send.mock.calls).toEqual([["two", "automation.changed"]]);
			await list("two", { watch: false });
			change();
			await vi.runOnlyPendingTimersAsync();
			expect(send).toHaveBeenCalledTimes(1);
			await list("one", { watch: true });
			change();
			await vi.runOnlyPendingTimersAsync();
			expect(send).toHaveBeenLastCalledWith("one", "automation.changed");
			change();
			mirror.stop();
			expect(listeners.size).toBe(0);
			await vi.runOnlyPendingTimersAsync();
			expect(send).toHaveBeenCalledTimes(2);
		} finally {
			mirror.stop();
			vi.useRealTimers();
		}
	});

	it("opens the most recent accessible automation chat without returning a path or using stale handles", async () => {
		const archived = new Map<string, unknown>();
		let removed = false;
		const project = keyForPath(PROJECT_PATH);
		const chat = keyForPath(CONVERSATION_PATH);
		const candidates = vi.fn(async (id: string) => (id === "empty" ? [] : ["missing", project, chat]));
		const { mirror, request, runtime, deleted, unreadableProjects } = harness({
			archives: { list: () => archived, onChanged: () => () => {} },
			worktrees: { label: (cwd) => (cwd === PROJECT_CWD && removed ? { removed: true } : undefined) },
			automations: {
				onChanged: () => () => {},
				models: () => [],
				list: vi.fn(),
				runNow: vi.fn(),
				abort: vi.fn(),
				update: vi.fn(),
				toggle: vi.fn(),
				history: vi.fn(),
				projectHistory: vi.fn(),
				delete: vi.fn(),
				create: vi.fn(),
				sessionCandidates: candidates,
			},
		});
		await mirror.start();
		const latest = (id: string) =>
			mirror.handleRequest(
				{ type: "request", requestId: "r", method: "automation.latest", payload: { id } },
				"phone",
			);
		await expect(request("automation.latest", { id: "task" })).rejects.toMatchObject({ code: "forbidden" });
		await expect(latest("  ")).rejects.toMatchObject({ code: "invalid_frame" });
		expect(candidates).not.toHaveBeenCalled();
		await expect(latest("empty")).resolves.toEqual({ session: null });
		const result = await latest("task");
		expect(result).toMatchObject({ session: { id: project, projectCwd: PROJECT_CWD } });
		expect(JSON.stringify(result)).not.toContain(".jsonl");
		await expect(request("session.open", undefined, project)).resolves.toMatchObject({ session: { id: project } });
		archived.set(PROJECT_PATH, {});
		await expect(latest("task")).resolves.toMatchObject({ session: { id: chat } });
		archived.clear();
		removed = true;
		await expect(latest("task")).resolves.toMatchObject({ session: { id: chat } });
		removed = false;
		runtime.resolveSessionAccess.mockResolvedValueOnce(undefined);
		await expect(latest("task")).resolves.toMatchObject({ session: { id: chat } });
		deleted.add(PROJECT_PATH);
		deleted.add(CONVERSATION_PATH);
		await expect(latest("task")).resolves.toEqual({ session: null });
		deleted.delete(PROJECT_PATH);
		unreadableProjects.add(PROJECT_CWD);
		await expect(latest("task")).rejects.toMatchObject({ code: "internal_error", retryable: true });
		unreadableProjects.clear();
		await expect(latest("task")).resolves.toMatchObject({ session: { id: project } });
		mirror.stop();
	});

	it("creates a dedicated conversation only on the first run without accepting a target from the phone", async () => {
		const create = vi.fn();
		const { mirror, request } = harness({
			automations: {
				onChanged: () => () => {},
				models: () => [],
				list: vi.fn(),
				runNow: vi.fn(),
				abort: vi.fn(),
				update: vi.fn(),
				toggle: vi.fn(),
				sessionCandidates: vi.fn(),
				history: vi.fn(),
				projectHistory: vi.fn(),
				delete: vi.fn(),
				create,
			},
		});
		await mirror.start();
		const payload = {
			name: "Daily",
			prompt: "Check",
			scheduleKind: "daily",
			hour: 9,
			minute: 15,
			agentProfileId: "review",
		};
		const send = (fields: object, sessionId?: string) =>
			mirror.handleRequest(
				{
					type: "request",
					requestId: "r",
					method: "automation.dedicate",
					payload: { ...payload, ...fields },
					sessionId,
				},
				"phone",
			);
		await expect(request("automation.dedicate", payload)).rejects.toMatchObject({ code: "forbidden" });
		await expect(send({ projectCwd: "/unknown" })).rejects.toMatchObject({ code: "not_found" });
		await expect(send({}, keyForPath(PROJECT_PATH))).rejects.toMatchObject({ code: "invalid_frame" });
		for (const fields of [
			{ sessionPath: PROJECT_PATH },
			{ sessionId: "abc" },
			{ boundSessionId: "abc" },
			{ runTarget: {} },
			{ agentProfileId: " " },
			{ hour: 25 },
		]) {
			await expect(send(fields)).rejects.toMatchObject({ code: "invalid_frame" });
		}
		expect(create).not.toHaveBeenCalled();
		await send({ projectCwd: PROJECT_CWD });
		expect(create).toHaveBeenCalledWith(expect.objectContaining({ ...payload, projectCwd: PROJECT_CWD }), {
			projectCwd: PROJECT_CWD,
			sessionPath: null,
		});
		await send({});
		expect(create).toHaveBeenLastCalledWith(expect.objectContaining(payload), {
			projectCwd: undefined,
			sessionPath: null,
		});
		mirror.stop();
	});

	it("retargets by explicit mode, validates the project and resolves only the paired phone's session key", async () => {
		const archived = new Map<string, unknown>();
		const update = vi.fn(async () => undefined);
		const { mirror, request, runtime } = harness({
			archives: { list: () => archived, onChanged: () => () => {} },
			automations: {
				onChanged: () => () => {},
				models: () => [],
				list: vi.fn(),
				runNow: vi.fn(),
				abort: vi.fn(),
				update,
				toggle: vi.fn(),
				history: vi.fn(),
				projectHistory: vi.fn(),
				delete: vi.fn(),
				create: vi.fn(),
				sessionCandidates: vi.fn(),
			},
		});
		await mirror.start();
		await request("session.list");
		const key = keyForPath(PROJECT_PATH);
		const fields = { id: "task", updatedAt: 55, name: "Daily", prompt: "Inspect", projectCwd: PROJECT_CWD };
		const send = (patch: object, sessionId?: string) =>
			mirror.handleRequest(
				{
					type: "request",
					method: "automation.retarget",
					requestId: "task",
					sessionId,
					payload: { ...fields, ...patch },
				},
				"phone",
			);
		await expect(request("automation.retarget", { ...fields, target: "fresh" })).rejects.toMatchObject({
			code: "forbidden",
		});
		for (const bad of [
			{},
			{ target: "none" },
			{ target: "fresh", sessionPath: PROJECT_PATH },
			{ target: "dedicated", runTarget: {} },
			{ target: "existing", projectCwd: null },
			{ target: "existing", agentProfileId: "profile" },
			{ target: "existing", sessionId: key },
			{ target: "existing", boundSessionId: key },
		]) {
			await expect(send(bad, key)).rejects.toMatchObject({ code: "invalid_frame" });
		}
		await expect(send({ target: "fresh" }, key)).rejects.toMatchObject({ code: "invalid_frame" });
		await expect(send({ target: "existing" })).rejects.toMatchObject({ code: "invalid_frame" });
		await expect(send({ target: "fresh", projectCwd: "/unknown" })).rejects.toMatchObject({ code: "not_found" });
		await expect(send({ target: "existing" }, keyForPath(CONVERSATION_PATH))).rejects.toMatchObject({
			code: "forbidden",
		});
		archived.set(PROJECT_PATH, {});
		await expect(send({ target: "existing" }, key)).rejects.toMatchObject({ code: "forbidden" });
		archived.clear();
		runtime.resolveSessionAccess.mockResolvedValueOnce(undefined);
		await expect(send({ target: "existing" }, key)).rejects.toMatchObject({ code: "forbidden" });
		expect(update).not.toHaveBeenCalled();
		await expect(send({ target: "existing" }, key)).resolves.toEqual({ conflict: true });
		expect(update).toHaveBeenLastCalledWith(fields, {
			mode: "same-session",
			projectCwd: PROJECT_CWD,
			sessionPath: PROJECT_PATH,
		});
		await send({ target: "dedicated", agentProfileId: "author" });
		expect(update).toHaveBeenLastCalledWith(
			{ ...fields, agentProfileId: "author" },
			{ mode: "same-session", projectCwd: PROJECT_CWD, sessionPath: null },
		);
		await send({ target: "fresh" });
		expect(update).toHaveBeenLastCalledWith(fields, { mode: "new-session", projectCwd: PROJECT_CWD });
		mirror.stop();
	});

	it("binds only a visible resumable chat from the selected project and never accepts a phone-supplied session path", async () => {
		const archived = new Map<string, unknown>();
		let removed = false;
		const create = vi.fn(async () => ({
			id: "periodic",
			name: "Summary",
			prompt: "Summarize",
			enabled: true,
			scheduleKind: "daily" as const,
			scheduleSummary: "09:00",
			projectCwd: PROJECT_CWD,
			projectName: "Project",
			running: false,
			targetMode: "same-session" as const,
			boundSessionId: keyForPath(PROJECT_PATH),
		}));
		const { mirror, request, runtime, deleted } = harness({
			archives: { list: () => archived, onChanged: () => () => {} },
			worktrees: { label: (cwd) => (cwd === PROJECT_CWD && removed ? { removed: true } : undefined) },
			automations: {
				onChanged: () => () => {},
				models: () => [],
				list: vi.fn(),
				runNow: vi.fn(),
				abort: vi.fn(),
				update: vi.fn(),
				toggle: vi.fn(),
				sessionCandidates: vi.fn(),
				history: vi.fn(),
				projectHistory: vi.fn(),
				delete: vi.fn(),
				create,
			},
		});
		await mirror.start();
		const key = keyForPath(PROJECT_PATH);
		const page = (await request("session.list")) as { sessions: { id: string; canBindAutomation?: boolean }[] };
		expect(page.sessions.find((s) => s.id === key)?.canBindAutomation).toBe(true);
		const payload = {
			name: "Summary",
			prompt: "Summarize",
			projectCwd: PROJECT_CWD,
			scheduleKind: "daily",
			hour: 9,
			minute: 0,
		};
		const bind = (sessionId: string, fields: unknown = payload) =>
			mirror.handleRequest(
				{ type: "request", method: "automation.bind", sessionId, payload: fields, requestId: "r" },
				"phone",
			);
		await expect(bind(key, { ...payload, projectCwd: undefined })).rejects.toMatchObject({ code: "invalid_frame" });
		await expect(bind(key, { ...payload, sessionPath: CONVERSATION_PATH })).rejects.toMatchObject({
			code: "invalid_frame",
		});
		await expect(bind(key, { ...payload, agentProfileId: "review" })).rejects.toMatchObject({
			code: "invalid_frame",
		});
		await expect(bind(PROJECT_PATH)).rejects.toMatchObject({ code: "not_found" });
		await expect(bind(keyForPath(CONVERSATION_PATH))).rejects.toMatchObject({ code: "forbidden" });
		await expect(request("automation.bind", payload, key)).rejects.toMatchObject({ code: "forbidden" });
		runtime.resolveSessionAccess.mockResolvedValueOnce({
			readHistory: true,
			resume: false,
			rename: false,
			delete: false,
		});
		await expect(bind(key)).rejects.toMatchObject({ code: "forbidden" });
		archived.set(PROJECT_PATH, {});
		await expect(bind(key)).rejects.toMatchObject({ code: "forbidden" });
		archived.clear();
		removed = true;
		await expect(bind(key)).rejects.toMatchObject({ code: "forbidden" });
		removed = false;
		deleted.add(PROJECT_PATH);
		await expect(bind(key)).rejects.toMatchObject({ code: "not_found" });
		deleted.clear();
		expect(create).not.toHaveBeenCalled();
		const result = await bind(key);
		expect(result).toMatchObject({ task: { targetMode: "same-session", boundSessionId: key } });
		expect(JSON.stringify(result)).not.toContain(PROJECT_PATH);
		expect(create).toHaveBeenCalledWith(payload, { projectCwd: PROJECT_CWD, sessionPath: PROJECT_PATH });
		mirror.stop();
	});

	it("handles automation.* requests and validates payloads", async () => {
		const tasks: Array<{
			id: string;
			name: string;
			prompt: string;
			enabled: boolean;
			scheduleKind: "daily";
			scheduleSummary: string;
			projectCwd: string;
			projectName: string;
			running: boolean;
		}> = [];
		const ran: [string, number | undefined][] = [];
		const { mirror, request } = harness({
			automations: {
				onChanged: () => () => {},
				models: () => [
					{
						key: "local/pro",
						provider: "local",
						name: "Pro",
						thinkingLevels: ["off", "high"],
						supportsImage: false,
					},
				],
				list: async () => [...tasks],
				toggle: async (id, enabled) => {
					const found = tasks.find((t) => t.id === id);
					if (!found) throw new RemoteOperationError("not_found", "missing");
					found.enabled = enabled;
					return { ...found };
				},
				runNow: async (id, updatedAt) => {
					ran.push([id, updatedAt]);
				},
				abort: async (id, runId) => id === "auto-1" && runId === "r1",
				create: async (input) => {
					const created = {
						id: "auto-1",
						name: input.name,
						prompt: input.prompt,
						enabled: input.enabled ?? true,
						scheduleKind: "daily" as const,
						scheduleSummary: "Daily 09:00",
						projectCwd: input.projectCwd ?? CONVERSATION_CWD,
						projectName: "Conversations",
						running: false,
					};
					tasks.push(created);
					return created;
				},
				update: async ({ id, updatedAt, name, prompt }) => {
					const task = tasks.find((candidate) => candidate.id === id);
					if (!task || updatedAt !== 21) return undefined;
					task.name = name;
					task.prompt = prompt;
					return { ...task, updatedAt: 22 };
				},
				sessionCandidates: vi.fn(),
				projectHistory: async (cwd, before) => ({
					records: [
						{
							id: before ? "older" : "latest",
							taskName: cwd === PROJECT_CWD ? "Work" : "Chats",
							status: "success",
							startedAt: 8,
						},
					],
					hasMore: !before,
				}),
				history: async (id) => ({
					records: [{ id: `r-${id}`, status: "failed", startedAt: 7, error: "Failure" }],
					hasMore: false,
				}),
				delete: async (id) => {
					const idx = tasks.findIndex((t) => t.id === id);
					if (idx >= 0) tasks.splice(idx, 1);
				},
			},
		});
		await mirror.start();

		const expertTask = { name: "Review", prompt: "Summarize", scheduleKind: "daily" };
		const forPhone = (method: "automation.create" | "automation.update", payload: unknown) =>
			mirror.handleRequest({ type: "request", requestId: "review", method, payload }, "phone");
		for (const agentProfileId of [null, "", " ", " a", 1, { id: "review" }]) {
			await expect(forPhone("automation.create", { ...expertTask, agentProfileId })).rejects.toMatchObject({
				code: "invalid_frame",
			});
		}
		await expect(
			forPhone("automation.update", {
				...expertTask,
				id: "a",
				updatedAt: 1,
				agentProfileId: 3,
			}),
		).rejects.toMatchObject({ code: "invalid_frame" });
		await expect(request("automation.create", { ...expertTask, agentProfileId: "a" })).rejects.toMatchObject({
			code: "forbidden",
		});
		expect(tasks).toHaveLength(0);
		await expect(request("automation.models")).resolves.toMatchObject({
			models: [{ key: "local/pro", thinkingLevels: ["off", "high"] }],
		});
		const custom = { scheduleKind: "custom", cron: "30 8 * * 1-5" };
		await expect(request("automation.preview", custom)).resolves.toMatchObject({
			timeZone: Intl.DateTimeFormat().resolvedOptions().timeZone,
			nextRunAt: expect.any(Number),
		});
		for (const cron of [null, 42, "0 12 * *", "0 9 * * * *", "65 7 * * 1", "0 0 31 2 *", "invalid 9 * * *"]) {
			const timing = { ...custom, cron };
			const fields = { name: "Bad schedule", prompt: "Review" };
			await expect(request("automation.preview", timing)).rejects.toMatchObject({ code: "invalid_frame" });
			await expect(request("automation.create", { ...fields, ...timing })).rejects.toMatchObject({
				code: "invalid_frame",
			});
			await expect(request("automation.update", { ...fields, id: "a", updatedAt: 1, timing })).rejects.toMatchObject(
				{
					code: "invalid_frame",
				},
			);
		}
		expect(tasks).toEqual([]);
		const hourly = { scheduleKind: "hourly", minute: 23 };
		await expect(request("automation.preview", hourly)).resolves.toMatchObject({
			timeZone: Intl.DateTimeFormat().resolvedOptions().timeZone,
			nextRunAt: expect.any(Number),
		});
		await expect(request("automation.preview", { ...hourly, minute: 60 })).rejects.toMatchObject({
			code: "invalid_frame",
		});
		await expect(request("automation.preview", { scheduleKind: "interval", everyMinutes: 15 })).rejects.toMatchObject(
			{ code: "invalid_frame" },
		);
		expect(tasks).toEqual([]);
		const basic = { name: "Brief", prompt: "Review", scheduleKind: "daily" };
		for (const time of [
			{ scheduleKind: "hourly" },
			{ scheduleKind: "monthly", hour: 0, monthDays: [1], lastDay: true },
			{ scheduleKind: "monthly", hour: 9, minute: 0, monthDays: [], lastDay: false },
		])
			await expect(request("automation.create", { ...basic, ...time })).rejects.toMatchObject({
				code: "invalid_frame",
			});
		for (const model of [
			null,
			{},
			{ key: " " },
			{ key: "model", reasoning: false },
			{ key: "model", prompt: "other" },
		]) {
			await expect(request("automation.create", { ...basic, model })).rejects.toMatchObject({
				code: "invalid_frame",
			});
		}
		await expect(
			request("automation.update", {
				...basic,
				id: "auto-1",
				updatedAt: 21,
				model: { key: "model", reasoning: "" },
			}),
		).rejects.toMatchObject({ code: "invalid_frame" });

		const created = (await request("automation.create", {
			name: "Morning brief",
			prompt: "Summarize updates",
			scheduleKind: "daily",
			hour: 9,
			minute: 0,
		})) as { task: { id: string; enabled: boolean } };
		expect(created.task.id).toBe("auto-1");
		expect(created.task.enabled).toBe(true);

		const patch = {
			id: "auto-1",
			updatedAt: 21,
			name: "Evening",
			prompt: "Summarize",
			timing: { scheduleKind: "daily", hour: 19, minute: 15 },
		};
		await expect(
			request("automation.update", { ...patch, timing: { scheduleKind: "weekly", weekdays: [] } }),
		).rejects.toMatchObject({ code: "invalid_frame" });
		await expect(request("automation.update", { ...patch, projectCwd: "/unknown" })).rejects.toMatchObject({
			code: "not_found",
		});
		await expect(request("automation.update", patch)).resolves.toMatchObject({
			task: { name: "Evening", updatedAt: 22 },
		});
		await expect(request("automation.update", { ...patch, updatedAt: 20 })).resolves.toEqual({ conflict: true });
		const projectHistory = (payload: unknown, sessionId?: string) =>
			mirror.handleRequest(
				{ type: "request", requestId: "runs", method: "automation.project.history", payload, sessionId },
				"phone",
			);
		await expect(request("automation.project.history", { projectCwd: PROJECT_CWD })).rejects.toMatchObject({
			code: "forbidden",
		});
		for (const invalid of [
			{},
			{ projectCwd: "  " },
			{ projectCwd: 1 },
			{ projectCwd: PROJECT_CWD, before: null },
			{ projectCwd: PROJECT_CWD, id: "x" },
		]) {
			await expect(projectHistory(invalid)).rejects.toMatchObject({ code: "invalid_frame" });
		}
		await expect(projectHistory({ projectCwd: PROJECT_CWD }, "s")).rejects.toMatchObject({ code: "invalid_frame" });
		await expect(projectHistory({ projectCwd: "/unknown" })).rejects.toMatchObject({ code: "not_found" });
		await expect(projectHistory({ projectCwd: PROJECT_CWD })).resolves.toMatchObject({
			records: [{ taskName: "Work" }],
			hasMore: true,
		});
		await expect(projectHistory({ projectCwd: CONVERSATION_CWD, before: "latest" })).resolves.toMatchObject({
			records: [{ taskName: "Chats", id: "older" }],
			hasMore: false,
		});
		await expect(request("automation.history", { id: "auto-1" })).resolves.toMatchObject({
			records: [{ id: "r-auto-1", status: "failed" }],
		});
		await expect(request("automation.history", { id: "auto-1", before: 42 })).rejects.toMatchObject({
			code: "invalid_frame",
		});
		const list = (await request("automation.list")) as { tasks: Array<{ id: string }> };
		expect(list.tasks).toHaveLength(1);

		const toggled = (await request("automation.toggle", { id: "auto-1", enabled: false })) as {
			task: { enabled: boolean };
		};
		expect(toggled.task.enabled).toBe(false);

		await expect(request("automation.run", { id: "auto-1" })).resolves.toEqual({ accepted: true });
		for (const updatedAt of [null, -1, 1.2, "1", Number.MAX_SAFE_INTEGER + 1]) {
			await expect(request("automation.run", { id: "auto-1", updatedAt })).rejects.toMatchObject({
				code: "invalid_frame",
			});
		}
		await expect(request("automation.run", { id: "auto-1", updatedAt: 7 })).resolves.toEqual({ accepted: true });
		for (const runId of [undefined, "", " ", 12]) {
			await expect(request("automation.abort", { id: "auto-1", runId })).rejects.toMatchObject({
				code: "invalid_frame",
			});
		}
		await expect(request("automation.abort", { id: "auto-1", runId: "stale" })).resolves.toEqual({ accepted: false });
		await expect(request("automation.abort", { id: "auto-1", runId: "r1" })).resolves.toEqual({ accepted: true });
		expect(ran).toEqual([
			["auto-1", undefined],
			["auto-1", 7],
		]);

		await expect(
			request("automation.create", { name: "", prompt: "x", scheduleKind: "daily" }),
		).rejects.toMatchObject({
			code: "invalid_frame",
		});

		await expect(request("automation.delete", { id: "auto-1" })).resolves.toEqual({ deleted: true });
		const once = {
			name: "Prepare",
			prompt: "Write agenda",
			scheduleKind: "once",
			at: Date.now() + 3600_000,
			projectCwd: PROJECT_CWD,
		};
		await expect(request("automation.create", { ...once, at: Date.now() - 1 })).rejects.toMatchObject({
			code: "invalid_frame",
		});
		await expect(request("automation.create", { ...once, at: undefined })).rejects.toMatchObject({
			code: "invalid_frame",
		});
		await expect(request("automation.create", { ...once, projectCwd: "/unknown" })).rejects.toMatchObject({
			code: "not_found",
		});
		await expect(
			request("automation.create", { ...once, scheduleKind: "weekly", weekdays: [] }),
		).rejects.toMatchObject({ code: "invalid_frame" });
		await expect(request("automation.create", once)).resolves.toMatchObject({ task: { projectCwd: PROJECT_CWD } });
		await request("automation.delete", { id: "auto-1" });
		const afterDelete = (await request("automation.list")) as { tasks: unknown[] };
		expect(afterDelete.tasks).toHaveLength(0);
		mirror.stop();
	});

	it("restricts batch configuration and recovery to paired phones, local sources and valid selections", async () => {
		const updateProject = vi.fn(async () => ({ projectId: "batch", updatedAt: 9 }));
		const recover = vi.fn(async () => ({ affectedTaskIds: ["t"] }));
		const { request, mirror } = harness({
			listProjects: async () => [
				{ cwd: PROJECT_CWD, name: "One" },
				{ cwd: CONVERSATION_CWD, name: "Chats" },
			],
			batchTasks: { listProjects: async () => [], updateProject, recover, runAction: vi.fn() },
		});
		const revision = { projectId: "batch", updatedAt: 8 };
		const configuration = { skills: ["review"], timeoutMinutes: 30, artifactPatterns: ["*.md"], notifyEnabled: true };
		const input = {
			...revision,
			prompt: "Review",
			folders: [PROJECT_CWD],
			concurrency: 2,
			executionMode: "sandbox",
			configuration,
		};
		const send = (method: "batch.update" | "batch.recover", payload: object) =>
			mirror.handleRequest({ type: "request", requestId: "batch", method, payload }, "phone");
		await expect(request("batch.update", input)).rejects.toMatchObject({ code: "forbidden" });
		for (const folder of [CONVERSATION_CWD, "/unknown", "ssh://example/a"]) {
			await expect(send("batch.update", { ...input, folders: [folder] })).rejects.toThrow();
		}
		for (const bad of [
			{ skills: ["a", "a"] },
			{ skills: Array.from({ length: 9 }, (_, i) => String(i)) },
			{ timeoutMinutes: 10081 },
			{ notifyEnabled: "yes" },
			{ artifactPatterns: [null] },
		]) {
			await expect(
				send("batch.update", { ...input, configuration: { ...configuration, ...bad } }),
			).rejects.toMatchObject({ code: "invalid_frame" });
		}
		expect(updateProject).not.toHaveBeenCalled();
		await expect(send("batch.update", input)).resolves.toEqual({ projectId: "batch", updatedAt: 9 });
		expect(updateProject).toHaveBeenCalledWith(input);
		for (const bad of [
			{ action: "resume", taskId: "t", text: " " },
			{ action: "retry", taskIds: ["t", "t"] },
			{ action: "reset", taskIds: [] },
		]) {
			await expect(send("batch.recover", { ...revision, ...bad })).rejects.toMatchObject({ code: "invalid_frame" });
		}
		expect(recover).not.toHaveBeenCalled();
		await expect(
			send("batch.recover", { ...revision, action: "resume", taskId: "t", text: " Review logs " }),
		).resolves.toEqual({ affectedTaskIds: ["t"] });
		expect(recover).toHaveBeenCalledWith({ ...revision, action: "resume", taskId: "t", text: "Review logs" });
	});

	it("creates pending batches only from the selected local projects and never starts them implicitly", async () => {
		const createProject = vi.fn(async () => ({ projectId: "bp-2" }));
		const runAction = vi.fn(async () => {});
		const { request } = harness({
			listProjects: async () => [
				{ cwd: PROJECT_CWD, name: "One" },
				{ cwd: "/other", name: "Two" },
				{ cwd: "ssh://host/path", name: "Remote" },
			],
			batchTasks: { listProjects: async () => [], createProject, runAction },
		});
		const payload = {
			name: "Reports",
			prompt: "Write notes",
			folders: [PROJECT_CWD, "/other"],
			executionMode: "sandbox",
			concurrency: 2,
		};
		for (const bad of [
			{ name: "../reports" },
			{ folders: [] },
			{ folders: [PROJECT_CWD, PROJECT_CWD] },
			{ folders: ["ssh://host/path"] },
			{ concurrency: 65 },
			{ executionMode: null },
		]) {
			await expect(request("batch.create", { ...payload, ...bad })).rejects.toMatchObject({ code: "invalid_frame" });
		}
		await expect(request("batch.create", { ...payload, folders: ["/unknown"] })).rejects.toMatchObject({
			code: "not_found",
		});
		expect(createProject).not.toHaveBeenCalled();
		await expect(request("batch.create", { ...payload, modelKey: "ignored" })).resolves.toEqual({
			projectId: "bp-2",
		});
		expect(createProject).toHaveBeenCalledWith(payload);
		expect(runAction).not.toHaveBeenCalled();
		await expect(request("batch.action", { action: "start_project", projectId: "bp-2" })).resolves.toEqual({
			ok: true,
		});
		expect(runAction).toHaveBeenCalledWith("start_project", "bp-2", undefined);
	});

	it("returns not_found when automations or memory adapters are absent", async () => {
		const { mirror, request } = harness();
		await mirror.start();
		await expect(request("automation.list")).rejects.toMatchObject({ code: "not_found" });
		await expect(request("memory.read")).rejects.toMatchObject({ code: "not_found" });
		mirror.stop();
	});

	it("reads and writes user and project memory with scope validation", async () => {
		const store = new Map<string, string>([["user", "prefer concise replies"]]);
		const { mirror, request } = harness({
			memory: {
				read: async (cwd) => ({
					user: { content: store.get("user") ?? "", exists: store.has("user"), label: "MEMORY.md" },
					...(cwd ? { project: { content: store.get(cwd) ?? "", exists: store.has(cwd), label: "project" } } : {}),
				}),
				write: async (scope, content, cwd) => {
					store.set(scope === "user" ? "user" : (cwd ?? ""), content);
				},
			},
		});
		await mirror.start();

		const initial = (await request("memory.read", { cwd: PROJECT_CWD })) as {
			user: { content: string };
			project?: { content: string; exists: boolean };
		};
		expect(initial.user.content).toBe("prefer concise replies");
		expect(initial.project?.exists).toBe(false);

		await expect(request("memory.write", { scope: "user", content: "use Chinese" })).resolves.toEqual({
			saved: true,
		});
		await expect(
			request("memory.write", { scope: "project", cwd: PROJECT_CWD, content: "run vitest" }),
		).resolves.toEqual({ saved: true });
		await expect(request("memory.write", { scope: "project", content: "no cwd" })).rejects.toMatchObject({
			code: "invalid_frame",
		});
		await expect(
			request("memory.write", { scope: "project", cwd: "/unknown/path", content: "blocked" }),
		).rejects.toMatchObject({ code: "invalid_frame" });

		const updated = (await request("memory.read", { cwd: PROJECT_CWD })) as {
			user: { content: string };
			project?: { content: string };
		};
		expect(updated.user.content).toBe("use Chinese");
		expect(updated.project?.content).toBe("run vitest");
		mirror.stop();
	});

	it("serves resource.list aggregated through files.stat with category and query filters", async () => {
		const { mirror, runtime, request } = harness({
			files: {
				list: async () => ({ path: "", entries: [] }),
				stat: async (_cwd, payload) => {
					const target = String((payload as { path?: string }).path ?? "");
					if (target === "report.pdf") {
						return {
							file: {
								name: "report.pdf",
								path: "report.pdf",
								displayPath: "report.pdf",
								isDirectory: false,
								size: 2048,
								modifiedAt: 9000,
								mimeType: "application/pdf",
							},
						};
					}
					if (target === "banner.png") {
						return {
							file: {
								name: "banner.png",
								path: "banner.png",
								displayPath: "banner.png",
								isDirectory: false,
								size: 4096,
								modifiedAt: 10000,
								mimeType: "image/png",
							},
						};
					}
					throw new RemoteOperationError("forbidden", "blocked");
				},
				read: async () => ({ data: "", offset: 0, totalSize: 0, modifiedAt: 1, mimeType: "text/plain" }),
			},
		});
		runtime.readSessionHistoryFromFile = (path?: string) =>
			path === CONVERSATION_PATH
				? {
						history: [
							{
								type: "message",
								message: {
									role: "assistant",
									content: [
										{ type: "text", text: "See [report](report.pdf) and [secret](~/.ssh/id_rsa)" },
										{ type: "toolCall", id: "t-img", name: "write", arguments: { outputPath: "banner.png" } },
									],
									timestamp: 9500,
									model: "test",
									provider: "test",
									api: "openai-responses",
									usage: {
										input: 0,
										output: 0,
										cacheRead: 0,
										cacheWrite: 0,
										totalTokens: 0,
										cost: { input: 0, output: 0, cacheRead: 0, cacheWrite: 0, total: 0 },
									},
									stopReason: "stop",
								},
							},
						],
					}
				: { history: [] };
		await mirror.start();

		const all = (await request("resource.list")) as { items: Array<{ name: string; category: string }> };
		expect(all.items.map((item) => item.name)).toEqual(["banner.png", "report.pdf"]);

		const docs = (await request("resource.list", { category: "document", query: "rep" })) as {
			items: Array<{ name: string }>;
		};
		expect(docs.items.map((item) => item.name)).toEqual(["report.pdf"]);
		mirror.stop();
	});

	it("serves session.activity, knowledge.*, team.*, batch.*, archive, space, and skill.uninstall", async () => {
		const archivedMap = new Map<string, { archivedAt: number; title?: string }>();
		const spaceAssignments = new Map<string, string>();
		const uninstalled: string[] = [];
		const updateMembers = vi.fn(async (_payload: unknown) => ({ saved: true as const }));
		const sendTeam = vi.fn(async () => {});
		const manage = vi.fn(async (_payload: unknown) => ({ saved: true as const }));
		const batchActions: Array<{ action: string; projectId: string; taskId?: string }> = [];
		const { mirror, runtime, request } = harness({
			archives: {
				list: () => archivedMap,
				set: (p, archived, title) => {
					if (archived) archivedMap.set(p, { archivedAt: 1234, title });
					else archivedMap.delete(p);
				},
				onChanged: () => () => {},
			},
			spaces: {
				read: async () => ({
					spaces: [{ id: "sp-1", name: "Work", icon: { kind: "emoji", value: "💼" } }],
					projects: {},
					conversations: Object.fromEntries(spaceAssignments),
				}),
				assignConversation: async (p, spaceId) => {
					spaceAssignments.set(p, spaceId);
				},
				removeConversation: async (p) => {
					spaceAssignments.delete(p);
				},
			},
			knowledge: {
				list: async () => ({
					processing: false,
					bases: [{ id: "default_kb", name: "Personal", isDefault: true, updatedAt: 1, fileCount: 1 }],
				}),
				records: async (id) => ({
					record: {
						id: id ?? "a".repeat(24),
						updatedAt: 12,
						items: [{ kind: "timeout", text: "" }],
						truncated: false,
					},
				}),
				listDir: async (kbId, relPath) => ({
					kbId,
					relPath,
					entries: [
						{
							id: "note.md",
							name: "note.md",
							type: "file",
							size: 12,
							childCount: 0,
							status: "processed",
							hasWiki: true,
						},
					],
				}),
				scanNow: async () => ({ skipped: false }),
				createBase: async () => {},
				deleteTarget: async () => {
					throw new Error("Batch operations must never use whole-library deletion");
				},
				batch: async (payload) => {
					expect(payload).toMatchObject({
						kbId: "default_kb",
						relPath: "",
						action: "deleteWiki",
						items: [{ id: "note.md" }],
					});
					return { applied: ["note.md"], failed: [] };
				},
				readFile: async () => ({
					name: "note.md",
					mimeType: "text/markdown",
					dataBase64: Buffer.from("# Hello").toString("base64"),
					size: 7,
					isWiki: true,
				}),
			},
			teams: {
				updateMembers,
				manage,
				catalog: async () => ({
					agents: [{ id: "a1", name: "Planner", role: "Lead", description: "Plans work" }],
					teams: [
						{
							id: "t1",
							name: "Core Team",
							description: "Ships features",
							leaderMemberId: "m1",
							members: [{ id: "m1", handle: "planner", name: "Planner", role: "Lead", isLeader: true }],
						},
					],
					sessions: [],
				}),
				getSession: async (sessionId) => ({
					session: {
						id: sessionId,
						teamId: "t1",
						teamName: "Core Team",
						title: "Sprint 1",
						coordinationSessionPath: "/c",
						updatedAt: 10,
					},
					messages: [{ id: "m-1", role: "user", content: "hi", timestamp: 10 }],
					activities: [],
				}),
				createSession: async (teamId) => ({
					session: {
						id: "ts-1",
						teamId,
						teamName: "Core Team",
						title: "New",
						coordinationSessionPath: "/c",
						updatedAt: 11,
					},
					messages: [],
					activities: [],
				}),
				sendMessage: sendTeam,
				abortSession: async () => {},
			},
			batchTasks: {
				listProjects: async () => [
					{
						id: "bp-1",
						name: "Docs Batch",
						prompt: "Summarize",
						concurrency: 2,
						total: 1,
						completed: 0,
						running: 0,
						failed: 1,
						pending: 0,
						paused: 0,
						updatedAt: 50,
						tasks: [{ id: "bt-1", name: "doc-a", status: "failed", error: "timeout", updatedAt: 50 }],
					},
				],
				runAction: async (action, projectId, taskId) => {
					batchActions.push({ action, projectId, taskId });
				},
			},
			uninstallSkill: async (name) => {
				uninstalled.push(name);
			},
		});
		runtime.readSessionHistoryFromFile = () => ({
			history: [
				{
					type: "message",
					message: {
						role: "assistant",
						content: [
							{
								type: "toolCall",
								id: "td-1",
								name: "TodoWrite",
								arguments: { todos: [{ id: "1", content: "Ship", status: "in_progress" }] },
							},
						],
						timestamp: 100,
						model: "test",
						provider: "test",
						api: "openai-responses",
						usage: {
							input: 0,
							output: 0,
							cacheRead: 0,
							cacheWrite: 0,
							totalTokens: 0,
							cost: { input: 0, output: 0, cacheRead: 0, cacheWrite: 0, total: 0 },
						},
						stopReason: "stop",
					},
				},
			],
		});
		await mirror.start();

		const sessions = (await request("session.list")) as { sessions: Array<{ id: string }> };
		const sid = sessions.sessions[0]?.id as string;

		const act = (await request("session.activity", undefined, sid)) as { todos: Array<{ content: string }> };
		expect(act.todos[0]?.content).toBe("Ship");

		const kbList = (await request("knowledge.list")) as { bases: Array<{ id: string }> };
		expect(kbList.bases[0]?.id).toBe("default_kb");
		await expect(request("knowledge.records")).resolves.toMatchObject({ record: { items: [{ kind: "timeout" }] } });
		for (const payload of ["not a record", null, []]) {
			await expect(request("knowledge.records", payload)).rejects.toMatchObject({ code: "invalid_frame" });
		}
		for (const id of ["", 123, "/work/processing/log", "a".repeat(25)]) {
			await expect(request("knowledge.records", { id })).rejects.toMatchObject({ code: "invalid_frame" });
		}
		const kbFile = (await request("knowledge.read", { kbId: "default_kb", relPath: "note.md", wiki: true })) as {
			isWiki: boolean;
		};
		expect(kbFile.isWiki).toBe(true);
		await expect(
			request("knowledge.batch", {
				kbId: "default_kb",
				relPath: "",
				action: "deleteWiki",
				items: [{ id: "note.md", revision: "a".repeat(64) }],
			}),
		).resolves.toEqual({ applied: ["note.md"], failed: [] });

		const catalog = (await request("team.catalog")) as { teams: Array<{ id: string }> };
		expect(catalog.teams[0]?.id).toBe("t1");
		const changes = {
			teamId: "t1",
			expectedRevision: 1,
			members: [{ kind: "existing", memberId: "m1", leader: true }],
			removedMemberIds: [],
		};
		await expect(request("team.members.update", changes)).resolves.toEqual({ saved: true });
		expect(updateMembers).toHaveBeenCalledWith(changes);
		const createAgent = { action: "createAgent", name: "Mobile", mentionHandle: "mobile", description: "Helper" };
		await expect(request("team.manage", createAgent)).resolves.toEqual({ saved: true });
		expect(manage).toHaveBeenCalledWith(createAgent);
		const createdTeam = (await request("team.session.create", { teamId: "t1" })) as { session: { id: string } };
		expect(createdTeam.session.id).toBe("ts-1");
		const upload = (await mirror.handleRequest(
			{
				type: "request",
				method: "team.session.upload",
				sessionId: "ts-1",
				requestId: "upload",
				payload: { kind: "file", name: "note.txt", data: Buffer.from("a").toString("base64") },
			},
			"phone",
		)) as { uploadId: string };
		const send = (deviceId: string, sessionId: string) =>
			mirror.handleRequest(
				{
					type: "request",
					method: "team.session.send",
					requestId: "send",
					payload: {
						sessionId,
						text: "Check @planner",
						targetMemberIds: ["m1"],
						memberMentions: [{ participantId: "m1", handle: "planner", start: 6, end: 14 }],
						attachments: [upload.uploadId],
					},
				},
				deviceId,
			);
		await expect(send("other", "ts-1")).rejects.toMatchObject({ code: "not_found" });
		await expect(send("phone", "ts-2")).rejects.toMatchObject({ code: "not_found" });
		await expect(send("phone", "ts-1")).resolves.toEqual({ accepted: true });
		expect(sendTeam).toHaveBeenCalledWith(
			"ts-1",
			"Check @planner",
			["m1"],
			[{ kind: "file", path: "/uploads/1/note.txt" }],
			[{ participantId: "m1", handle: "planner", start: 6, end: 14 }],
		);
		await expect(
			request("team.session.send", {
				sessionId: "ts-1",
				text: "Check @planner",
				targetMemberIds: ["m1"],
				memberMentions: [{ participantId: "m1", handle: "planner", start: -1, end: 14 }],
			}),
		).rejects.toMatchObject({ code: "invalid_frame" });
		await expect(send("phone", "ts-1")).rejects.toMatchObject({ code: "not_found" });
		await expect(request("team.session.send", { sessionId: "ts-1", text: "go" })).resolves.toEqual({
			accepted: true,
		});

		await expect(
			request("batch.action", { action: "retry_task", projectId: "bp-1", taskId: "bt-1" }),
		).resolves.toEqual({ ok: true });
		expect(batchActions).toEqual([{ action: "retry_task", projectId: "bp-1", taskId: "bt-1" }]);
		await expect(request("batch.action", { action: "retry_task", projectId: "bp-1" })).rejects.toMatchObject({
			code: "invalid_frame",
		});

		await expect(request("session.space", { spaceId: "sp-1" }, sid)).resolves.toEqual({ spaceId: "sp-1" });
		await expect(request("session.archive", { archived: true }, sid)).resolves.toEqual({ archived: true });
		const archived = (await request("session.archived.list")) as { sessions: Array<{ path: string }> };
		expect(archived.sessions).toHaveLength(1);
		await expect(request("session.archive", { archived: false, path: archived.sessions[0]?.path })).resolves.toEqual({
			archived: false,
		});

		await expect(request("skill.uninstall", { name: "custom-skill" })).resolves.toEqual({ uninstalled: true });
		expect(uninstalled).toEqual(["custom-skill"]);
		mirror.stop();
	});

	it("supports plan review, activity controls, retry/compact, knowledge/team/space/skill/git extensions", async () => {
		const respondedPlans: Array<{ requestId: string; result: unknown }> = [];
		const knowledgeEvents: string[] = [];
		const teamEvents: string[] = [];
		const spaceEvents: string[] = [];
		const skillEvents: string[] = [];
		const batchActions: Array<{ action: string; projectId: string; taskId?: string }> = [];
		const retried: string[] = [];
		const compacted: string[] = [];
		const extCalls: Array<{ id: string; input: unknown }> = [];

		const { mirror, runtime, request } = harness({
			planReviews: {
				listPending: () => [{ requestId: "pr-1", sessionId: "rt-chat", plan: "Draft" }],
				respond: (requestId, result) => {
					respondedPlans.push({ requestId, result });
				},
				onReviewAsked: () => () => undefined,
				onReviewResolved: () => () => undefined,
			},
			knowledge: {
				list: async () => ({ processing: false, bases: [] }),
				listDir: async (kbId, relPath) => ({ kbId, relPath, entries: [] }),
				scanNow: async () => ({ skipped: false }),
				retryFailed: async () => {
					knowledgeEvents.push("retry");
					return { skipped: false };
				},
				createBase: async () => undefined,
				renameTarget: async (kbId, newName, relPath) => {
					knowledgeEvents.push(`rename:${kbId}:${relPath ?? ""}:${newName}`);
				},
				uploadFile: async (kbId, name, bytes) => {
					knowledgeEvents.push(`upload:${kbId}:${name}:${bytes.byteLength}`);
				},
				deleteTarget: async () => undefined,
				readFile: async () => ({ name: "a.md", mimeType: "text/markdown", dataBase64: "", size: 0, isWiki: false }),
			},
			teams: {
				catalog: async () => ({ agents: [], teams: [], sessions: [] }),
				getSession: async () => ({
					session: {
						id: "ts-1",
						teamId: "t1",
						teamName: "T",
						title: "S",
						coordinationSessionPath: "",
						updatedAt: 1,
					},
					messages: [],
					activities: [],
				}),
				createSession: async () => ({
					session: {
						id: "ts-1",
						teamId: "t1",
						teamName: "T",
						title: "S",
						coordinationSessionPath: "",
						updatedAt: 1,
					},
					messages: [],
					activities: [],
				}),
				sendMessage: async () => undefined,
				abortSession: async () => undefined,
				renameSession: async (sid, title) => {
					teamEvents.push(`rename:${sid}:${title}`);
				},
				deleteSession: async (sid) => {
					teamEvents.push(`delete:${sid}`);
				},
			},
			spaces: {
				read: async () => ({
					spaces: [{ id: "sp-1", name: "Work", icon: { kind: "emoji", value: "📁" } }],
					projects: {},
					conversations: {},
				}),
				assignConversation: async () => undefined,
				create: async (name) => {
					spaceEvents.push(`create:${name}`);
					return { id: "sp-2", name, icon: { kind: "emoji", value: "📁" } };
				},
				rename: async (id, name) => {
					spaceEvents.push(`rename:${id}:${name}`);
				},
				delete: async (id) => {
					spaceEvents.push(`delete:${id}`);
				},
			},
			batchTasks: {
				listProjects: async () => [],
				runAction: async (action, projectId, taskId) => {
					batchActions.push({ action, projectId, taskId });
				},
			},
			toggleSkill: async (name) => {
				skillEvents.push(`toggle:${name}`);
				return { enabled: false };
			},
			installSkill: async (slug) => {
				skillEvents.push(`install:${slug}`);
			},
			gitStatus: async () => ({
				isRepo: true,
				branch: "moulimouli/dev",
				entries: [{ path: "README.md", status: " M" }],
			}),
		});
		runtime.retry = async (sid) => {
			retried.push(sid);
		};
		runtime.queueSessionContextCompaction = async (sid) => {
			compacted.push(sid);
			return true;
		};
		runtime.invokeSessionExtension = async (_sid, token, input) => {
			extCalls.push({ id: token.id, input });
			return [] as never;
		};
		runtime.invokeSessionExtensionSync = (_sid, token, input) => {
			extCalls.push({ id: token.id, input });
			return { permissionMode: "plan" } as never;
		};
		await mirror.start();

		const sessions = (await request("session.list")) as { sessions: Array<{ id: string }> };
		const sid = sessions.sessions[0]?.id as string;

		await expect(
			request("session.plan.respond", { requestId: "pr-1", decision: "approve", feedback: "ok" }, sid),
		).resolves.toEqual({ responded: true });
		expect(respondedPlans).toEqual([{ requestId: "pr-1", result: { decision: "approve", feedback: "ok" } }]);

		await expect(request("session.activity.action", { action: "kill_task", taskId: "cmd-1" }, sid)).resolves.toEqual({
			ok: true,
		});
		await expect(request("session.activity.action", { action: "clear_todos" }, sid)).resolves.toEqual({ ok: true });
		await expect(
			request("session.activity.action", { action: "set_permission_mode", permissionMode: "plan" }, sid),
		).resolves.toEqual({ ok: true });
		expect(extCalls.some((c) => c.id.endsWith("tasks.kill"))).toBe(true);
		expect(extCalls.some((c) => c.id.endsWith("clear"))).toBe(true);
		expect(extCalls.some((c) => c.id.endsWith("set-permission-mode"))).toBe(true);

		await expect(request("session.retry", undefined, sid)).resolves.toEqual({ accepted: true });
		await expect(request("session.compact", undefined, sid)).resolves.toEqual({ queued: true });
		expect(retried).toHaveLength(1);
		expect(compacted).toHaveLength(1);

		await expect(request("knowledge.retry")).resolves.toEqual({ skipped: false });
		await expect(
			request("knowledge.rename", { kbId: "default_kb", relPath: "a.md", newName: "b.md" }),
		).resolves.toEqual({
			renamed: true,
		});
		await expect(
			request("knowledge.upload", {
				kbId: "default_kb",
				name: "../evil/hello.txt",
				data: Buffer.from("hi").toString("base64"),
			}),
		).resolves.toEqual({ uploaded: true });
		expect(knowledgeEvents).toEqual(["retry", "rename:default_kb:a.md:b.md", "upload:default_kb:hello.txt:2"]);

		await expect(request("team.session.rename", { sessionId: "ts-1", title: "Release" })).resolves.toEqual({
			renamed: true,
		});
		await expect(request("team.session.delete", { sessionId: "ts-1" })).resolves.toEqual({ deleted: true });
		expect(teamEvents).toEqual(["rename:ts-1:Release", "delete:ts-1"]);

		await expect(
			request("batch.action", { action: "resume_task", projectId: "bp-1", taskId: "t1" }),
		).resolves.toEqual({
			ok: true,
		});
		await expect(
			request("batch.action", { action: "delete_task", projectId: "bp-1", taskId: "t1" }),
		).resolves.toEqual({
			ok: true,
		});
		await expect(request("batch.action", { action: "delete_project", projectId: "bp-1" })).resolves.toEqual({
			ok: true,
		});
		expect(batchActions).toHaveLength(3);

		await expect(request("space.create", { name: "Personal" })).resolves.toMatchObject({
			space: { id: "sp-2", name: "Personal" },
		});
		await expect(request("space.rename", { id: "sp-2", name: "Side" })).resolves.toEqual({ renamed: true });
		await expect(request("space.delete", { id: "sp-2" })).resolves.toEqual({ deleted: true });
		expect(spaceEvents).toEqual(["create:Personal", "rename:sp-2:Side", "delete:sp-2"]);

		await expect(request("skill.toggle", { name: "my-skill" })).resolves.toEqual({ enabled: false });
		await expect(request("skill.install", { slug: "pdf-tools" })).resolves.toEqual({ installed: true });
		expect(skillEvents).toEqual(["toggle:my-skill", "install:pdf-tools"]);

		const git = (await request("project.git.status", undefined, sid)) as { branch?: string; entries: unknown[] };
		expect(git.branch).toBe("moulimouli/dev");
		expect(git.entries).toHaveLength(1);
		mirror.stop();
	});
});

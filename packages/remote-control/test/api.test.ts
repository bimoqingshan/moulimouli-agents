import { describe, expect, expectTypeOf, it } from "vitest";
import type { RemoteRequestPayloads } from "../src/index.js";
import {
	REMOTE_MAX_UPLOAD_BYTES,
	readAutomationHistory,
	readAutomationTask,
	readAutomationTiming,
	readBatchProjectSummaries,
	readDeviceStatus,
	readFileChunk,
	readFileEntries,
	readFileInfo,
	readGitStatus,
	readKnowledgeDirResponse,
	readKnowledgeRecord,
	readMessageEvent,
	readModelOptions,
	readQuestionRequest,
	readScreenCursor,
	readScreenStatus,
	readSessionQueue,
	readSessionSearchResults,
	readSessionState,
	readSessionSummaries,
	readTeamCatalogResponse,
	readToolEvent,
	readTranscriptEntries,
} from "../src/index.js";

describe("remote api payload readers", () => {
	it("recognizes new workspace features only when present and preserves read-only teams", () => {
		const flags = {
			automationManagement: true,
			batchCreate: true,
			batchConfiguration: true,
			teamMembers: true,
			teamManagement: true,
			teamAttachments: true,
		};
		expect(readDeviceStatus({ deviceName: "Desk", ...flags })).toMatchObject(flags);
		expect(readDeviceStatus({ deviceName: "Desk" })?.teamMembers).toBeUndefined();
		const member = {
			id: "m",
			handle: "lead",
			name: "Lead",
			isLeader: true,
			bindingKind: "reference",
			responsibility: "Ship",
		};
		const team = { id: "t", editableRevision: 4, members: [member] };
		const agent = {
			id: "a",
			libraryHandle: "lead",
			editableRevision: 1,
			deleteImpact: [{ teamId: "t", teamName: "Team", teamRevision: 4, deletesTeam: true }],
		};
		expect(
			readTeamCatalogResponse({ agents: [{ ...agent, deleteImpact: [null] }] }).agents[0]?.editableRevision,
		).toBeUndefined();
		const catalog = readTeamCatalogResponse({
			agents: [agent],
			teams: [team, { id: "r" }, { ...team, id: "bad", members: [member, null] }],
		});
		expect(catalog).toMatchObject({ agents: [agent], teams: [team, { id: "r" }, { id: "bad" }] });
		expect(catalog.teams.slice(1).every((item) => item.editableRevision === undefined)).toBe(true);
		expect(readBatchProjectSummaries({ projects: [{ id: "p", executionMode: "sandbox" }] })[0]?.executionMode).toBe(
			"sandbox",
		);
	});
	it("keeps the original automation creation time independent of edits and accepts older desktops", () => {
		const task = { id: "id", name: "Digest", updatedAt: 900 };
		expect(readAutomationTask({ ...task, createdAt: 100 })).toMatchObject({ createdAt: 100, updatedAt: 900 });
		expect(readAutomationTask(task)).toMatchObject(task);
		expect(readAutomationTask(task)?.createdAt).toBeUndefined();
		for (const createdAt of [null, "12", -1, 1.5, Number.MAX_SAFE_INTEGER + 1]) {
			expect(readAutomationTask({ ...task, createdAt })?.createdAt).toBeUndefined();
		}
	});
	it("reads only safe automation policy fields and distinguishes unavailable from disabled", () => {
		const task = { id: "id", name: "Digest" };
		const policy = { precheckTimeoutSeconds: 30, notifyClaw: true, webhooks: { count: 2, when: "failure" } };
		expect(readAutomationTask(task)?.policy).toBeUndefined();
		expect(readAutomationTask({ ...task, policy: { notifyClaw: false } })?.policy).toEqual({ notifyClaw: false });
		expect(
			readAutomationTask({
				...task,
				policy: { ...policy, command: "private", webhooks: { ...policy.webhooks, ids: ["private"] } },
			})?.policy,
		).toEqual(policy);
		for (const invalid of [
			null,
			{},
			{ notifyClaw: "yes" },
			{ ...policy, precheckTimeoutSeconds: 0 },
			{ ...policy, precheckTimeoutSeconds: 3601 },
			{ ...policy, precheckTimeoutSeconds: 0.3 },
			{ ...policy, precheckTimeoutSeconds: "30" },
			{ ...policy, webhooks: { count: 0, when: "success" } },
			{ ...policy, webhooks: { count: 2, when: "other" } },
		])
			expect(readAutomationTask({ ...task, policy: invalid })).toBeUndefined();
	});

	it("keeps the exact automation schedule and returns a usable history cursor", () => {
		const timing = { scheduleKind: "weekly", weekdays: [0, 4], hour: 9, minute: 7 };
		const task = {
			id: "a",
			name: "Digest",
			updatedAt: 4,
			timing,
			targetMode: "same-session",
			scheduleKind: "weekly",
		};
		expect(readAutomationTask(task)).toMatchObject(task);
		expect(readAutomationTiming({ ...timing, weekdays: [4, 4] })).toBeUndefined();
		expect(readAutomationTiming({ scheduleKind: "once", at: 0 })).toBeUndefined();
		expect(readAutomationTiming({ scheduleKind: "interval", everyMinutes: 1 })).toEqual({
			scheduleKind: "interval",
			everyMinutes: 1,
		});
		const history = {
			records: [{ id: "r", startedAt: 2222, status: "missed", reason: "system-sleep", missedCount: 3 }],
			hasMore: true,
		};
		expect(readAutomationHistory(history)).toMatchObject(history);
		expect(readAutomationHistory({ records: [], hasMore: true })).toBeUndefined();
		expect(readDeviceStatus({ deviceName: "PC" })?.automationManagement).toBeUndefined();
	});
	it("reads elapsed time, missed range and delivery failure independently of the result", () => {
		const row = { id: "r", startedAt: 2222, status: "success" };
		const records = [
			{ ...row, durationMs: 0, notificationFailed: true },
			{ ...row, id: "m", status: "missed", missedCount: 3, missedUntil: 4444 },
			{ ...row, id: "old" },
		];
		const result = readAutomationHistory({ records, hasMore: false });
		expect(result?.records).toMatchObject(records);
		expect(result?.records[2].durationMs).toBeUndefined();
		expect(result?.records[2].notificationFailed).toBeUndefined();
		for (const fields of [
			{ durationMs: -1 },
			{ durationMs: "25" },
			{ durationMs: 0.5 },
			{ durationMs: Number.MAX_SAFE_INTEGER + 1 },
			{ notificationFailed: "yes" },
			{ status: "missed", notificationFailed: true },
			{ missedUntil: 4444 },
			{ status: "missed", missedUntil: 1111 },
			{ status: "missed", missedUntil: "4444" },
		])
			expect(readAutomationHistory({ records: [{ ...row, ...fields }], hasMore: false })).toBeUndefined();
	});

	it("only exposes the current automation run for an active task on a supporting computer", () => {
		const task = { name: "Summary", id: "one", running: true, runId: "r1" };
		expect(readDeviceStatus({ deviceName: "PC", automationAbort: true })?.automationAbort).toBe(true);
		expect(readDeviceStatus({ deviceName: "PC", automationAbort: "true" })?.automationAbort).toBeUndefined();
		expect(readDeviceStatus({ deviceName: "PC" })?.automationAbort).toBeUndefined();
		expect(readAutomationTask(task)).toMatchObject(task);
		expect(readAutomationTask({ ...task, running: false })?.runId).toBeUndefined();
		expect(readAutomationTask({ ...task, runId: " " })?.runId).toBeUndefined();
	});
	it("does not infer deletion from support for editing message versions", () => {
		expect(readDeviceStatus({ deviceName: "PC", messageVersions: true })?.messageDeletion).toBeUndefined();
		expect(readDeviceStatus({ deviceName: "PC", messageDeletion: "true" })?.messageDeletion).toBeUndefined();
		expect(readDeviceStatus({ deviceName: "PC", messageDeletion: true })?.messageDeletion).toBe(true);
	});

	it("only advertises sessionTimeline on explicit support", () => {
		expect(readDeviceStatus({ deviceName: "PC", sessionTimeline: true })?.sessionTimeline).toBe(true);
		expect(readDeviceStatus({ deviceName: "PC" })?.sessionTimeline).toBeUndefined();
		expect(readDeviceStatus({ deviceName: "PC", sessionTimeline: "yes" })?.sessionTimeline).toBeUndefined();
	});

	it.each([
		"sessionExportHtml",
		"knowledgeSettings",
		"automationNotifications",
		"desktopIntegrations",
		"desktopSsh",
		"sessionTerminal",
		"sessionDiagnostics",
	] as const)("exposes %s only when explicitly supported", (feature) => {
		expect(readDeviceStatus({ deviceName: "PC", [feature]: true })?.[feature]).toBe(true);
		expect(readDeviceStatus({ deviceName: "PC", [feature]: false })?.[feature]).toBe(false);
		expect(readDeviceStatus({ deviceName: "PC" })?.[feature]).toBeUndefined();
		expect(readDeviceStatus({ deviceName: "PC", [feature]: "yes" })?.[feature]).toBeUndefined();
	});

	it("only advertises sessionExport on explicit support", () => {
		expect(readDeviceStatus({ deviceName: "PC", sessionExport: true })?.sessionExport).toBe(true);
		expect(readDeviceStatus({ deviceName: "PC" })?.sessionExport).toBeUndefined();
		expect(readDeviceStatus({ deviceName: "PC", sessionExport: "yes" })?.sessionExport).toBeUndefined();
	});

	it("allows explicit automation targets and only exposes bound session IDs on same-session tasks", () => {
		const session = { id: "chat", projectCwd: "/work" };
		const [allowed, old, malformed] = readSessionSummaries({
			sessions: [{ ...session, canBindAutomation: true }, session, { ...session, canBindAutomation: "true" }],
		});
		expect(allowed.canBindAutomation).toBe(true);
		expect(old.canBindAutomation).toBeUndefined();
		expect(malformed.canBindAutomation).toBeUndefined();
		const task = { id: "r", name: "Check", boundSessionId: "chat", targetMode: "same-session" };
		expect(readAutomationTask(task)?.boundSessionId).toBe("chat");
		expect(readAutomationTask({ ...task, targetMode: "new-session" })?.boundSessionId).toBeUndefined();
		expect(readAutomationTask({ ...task, boundSessionId: " " })?.boundSessionId).toBeUndefined();
	});

	it("only advertises automationBinding on explicit support", () => {
		expect(readDeviceStatus({ deviceName: "PC", automationBinding: true })?.automationBinding).toBe(true);
		expect(readDeviceStatus({ deviceName: "PC" })?.automationBinding).toBeUndefined();
		expect(readDeviceStatus({ deviceName: "PC", automationBinding: "yes" })?.automationBinding).toBeUndefined();
	});

	it("only advertises sessionAgents on explicit support", () => {
		expect(readDeviceStatus({ deviceName: "PC", sessionAgents: true })?.sessionAgents).toBe(true);
		expect(readDeviceStatus({ deviceName: "PC" })?.sessionAgents).toBeUndefined();
		expect(readDeviceStatus({ deviceName: "PC", sessionAgents: "yes" })?.sessionAgents).toBeUndefined();
	});

	it("keeps an explicit automation model and rejects a corrupt selection", () => {
		const task = { id: "t", name: "Read docs", model: { key: "local/pro", reasoning: "max" } };
		expect(readAutomationTask(task)?.model).toEqual(task.model);
		expect(readAutomationTask({ ...task, model: { key: "local/base" } })?.model).toEqual({ key: "local/base" });
		for (const model of [
			null,
			{ key: " " },
			{ reasoning: "high" },
			{ key: "m", reasoning: 3 },
			{ key: "m", reasoning: "" },
		]) {
			expect(readAutomationTask({ ...task, model })).toBeUndefined();
		}
	});

	it("keeps an expert reference even without a current library name and rejects malformed selections", () => {
		const task = { id: "a", name: "Report", agentProfileId: "editor" };
		expect(readAutomationTask({ ...task, agentName: "Editor" })).toMatchObject({ ...task, agentName: "Editor" });
		expect(readAutomationTask(task)?.agentProfileId).toBe("editor");
		for (const agentProfileId of [null, 3, " ", " expert", { id: "x" }]) {
			expect(readAutomationTask({ ...task, agentProfileId })).toBeUndefined();
		}
		expect(readAutomationTask({ id: "a", name: "Report", agentName: "Pretend" })?.agentName).toBeUndefined();
	});

	it("only advertises automationModels on explicit support", () => {
		expect(readDeviceStatus({ deviceName: "PC", automationModels: true })?.automationModels).toBe(true);
		expect(readDeviceStatus({ deviceName: "PC" })?.automationModels).toBeUndefined();
		expect(readDeviceStatus({ deviceName: "PC", automationModels: "yes" })?.automationModels).toBeUndefined();
	});

	it("keeps existing create defaults but requires the new calendar fields for create and bind", () => {
		type Draft = { name: string; prompt: string };
		type Create = RemoteRequestPayloads["automation.create"];
		type Bind = RemoteRequestPayloads["automation.bind"];
		expectTypeOf<Draft & { scheduleKind: "daily" }>().toExtend<Create>();
		expectTypeOf<Draft & { scheduleKind: "hourly"; minute: number }>().toExtend<Create>();
		expectTypeOf<Draft & { scheduleKind: "hourly" }>().not.toExtend<Create>();
		type Monthly = Draft & { scheduleKind: "monthly"; projectCwd: string; hour: number; minute: number };
		expectTypeOf<Monthly & { monthDays: number[]; lastDay: boolean }>().toExtend<Bind>();
		expectTypeOf<Monthly & { monthDays: number[] }>().not.toExtend<Bind>();
		expectTypeOf<Monthly & { lastDay: boolean }>().not.toExtend<Bind>();
	});

	it("round-trips calendar times and requires distinct month days or an explicit last day", () => {
		const hourly = { scheduleKind: "hourly", minute: 0 };
		expect(readAutomationTiming(hourly)).toEqual(hourly);
		for (const minute of [undefined, -1, 60, 0.5, "59"])
			expect(readAutomationTiming({ ...hourly, minute })).toBeUndefined();
		const monthly = { scheduleKind: "monthly", monthDays: [1, 28, 31], lastDay: true, hour: 23, minute: 59 };
		expect(readAutomationTiming(monthly)).toEqual(monthly);
		expect(readAutomationTiming({ ...monthly, monthDays: [] })).toEqual({ ...monthly, monthDays: [] });
		expect(readAutomationTask({ id: "t", name: "Month", scheduleKind: "monthly", timing: monthly })?.timing).toEqual(
			monthly,
		);
		for (const monthDays of [undefined, "last", [0], [1, 1], [2.5], [32], ["31"]]) {
			expect(readAutomationTiming({ ...monthly, monthDays })).toBeUndefined();
		}
		for (const patch of [{ monthDays: [], lastDay: false }, { lastDay: 1 }, { hour: 24 }, { minute: 60 }]) {
			expect(readAutomationTiming({ ...monthly, ...patch })).toBeUndefined();
		}
	});

	it("keeps the five-field expression independent from preset fields and display summaries", () => {
		type Cron = { scheduleKind: "custom"; cron: string };
		type Draft = { name: string; prompt: string; projectCwd: string };
		expectTypeOf<Cron>().toExtend<RemoteRequestPayloads["automation.preview"]>();
		expectTypeOf<Draft & Cron>().toExtend<RemoteRequestPayloads["automation.create"]>();
		expectTypeOf<Draft & Cron>().toExtend<RemoteRequestPayloads["automation.bind"]>();
		expectTypeOf<Draft & Cron>().toExtend<RemoteRequestPayloads["automation.dedicate"]>();
		expectTypeOf<Draft & { scheduleKind: "custom" }>().not.toExtend<RemoteRequestPayloads["automation.create"]>();
		expectTypeOf<Draft & Cron & { hour: number }>().not.toExtend<RemoteRequestPayloads["automation.create"]>();
		expectTypeOf<Cron & { monthDays: number[] }>().not.toExtend<RemoteRequestPayloads["automation.preview"]>();
		expectTypeOf<Draft & { scheduleKind: "daily"; cron: string }>().not.toExtend<
			RemoteRequestPayloads["automation.create"]
		>();
		expectTypeOf<{ scheduleKind: "hourly"; minute: number; cron: string }>().not.toExtend<
			RemoteRequestPayloads["automation.preview"]
		>();
		const timing = { scheduleKind: "custom", cron: "*/15 8-18 * * 1-5" };
		const task = { id: "t", name: "Audit", scheduleKind: "custom", scheduleSummary: "Custom" };
		expect(readAutomationTiming({ scheduleKind: "custom", cron: "  */15  8-18\t* * 1-5  " })).toEqual(timing);
		expect(readAutomationTask({ ...task, timing })?.timing).toEqual(timing);
		expect(readAutomationTask(task)?.timing).toBeUndefined();
		for (const cron of [undefined, null, "", 9, "0 12 * *", "0 0 9 * * *", "@daily"]) {
			expect(readAutomationTiming({ ...timing, cron })).toBeUndefined();
		}
		expect(readAutomationTiming({ ...timing, hour: 9 })).toBeUndefined();
		expect(readAutomationTiming({ ...timing, scheduleKind: "hourly", minute: 10 })).toBeUndefined();
	});

	it("only advertises automationCalendar on explicit support", () => {
		expect(readDeviceStatus({ deviceName: "PC", automationCalendar: true })?.automationCalendar).toBe(true);
		expect(readDeviceStatus({ deviceName: "PC" })?.automationCalendar).toBeUndefined();
		expect(readDeviceStatus({ deviceName: "PC", automationCalendar: "yes" })?.automationCalendar).toBeUndefined();
	});

	it("only advertises automationAgents on explicit support", () => {
		expect(readDeviceStatus({ deviceName: "PC", automationAgents: true })?.automationAgents).toBe(true);
		expect(readDeviceStatus({ deviceName: "PC" })?.automationAgents).toBeUndefined();
		expect(readDeviceStatus({ deviceName: "PC", automationAgents: "yes" })?.automationAgents).toBeUndefined();
	});

	it("only advertises automationDedicated on explicit support", () => {
		expect(readDeviceStatus({ deviceName: "PC", automationDedicated: true })?.automationDedicated).toBe(true);
		expect(readDeviceStatus({ deviceName: "PC" })?.automationDedicated).toBeUndefined();
		expect(readDeviceStatus({ deviceName: "PC", automationDedicated: "yes" })?.automationDedicated).toBeUndefined();
	});

	it("accepts project history only with a task name on each recent run", () => {
		const item = { id: "job/run", taskName: "Daily", startedAt: 7, status: "success", notificationFailed: true };
		const page = { records: [item], hasMore: true };
		expect(readAutomationHistory(page, "project")).toMatchObject(page);
		for (const taskName of [undefined, null, " ", 3]) {
			expect(readAutomationHistory({ ...page, records: [{ ...item, taskName }] }, "project")).toBeUndefined();
		}
		expect(readAutomationHistory({ ...page, records: [item, item] }, "project")).toBeUndefined();
		expect(
			readAutomationHistory({ ...page, records: [item, { ...item, id: "next", startedAt: 8 }] }, "project"),
		).toBeUndefined();
		expect(
			readAutomationHistory(
				{ ...page, records: Array.from({ length: 21 }, (_, i) => ({ ...item, id: String(i) })) },
				"project",
			),
		).toBeUndefined();
		expect(readDeviceStatus({ deviceName: "PC", automationProjectHistory: true })?.automationProjectHistory).toBe(
			true,
		);
		expect(
			readDeviceStatus({ deviceName: "PC", automationProjectHistory: 1 })?.automationProjectHistory,
		).toBeUndefined();
	});

	it("only advertises automationEvents on explicit support", () => {
		expect(readDeviceStatus({ deviceName: "PC", automationEvents: true })?.automationEvents).toBe(true);
		expect(readDeviceStatus({ deviceName: "PC" })?.automationEvents).toBeUndefined();
		expect(readDeviceStatus({ deviceName: "PC", automationEvents: "true" })?.automationEvents).toBeUndefined();
	});

	it("only advertises automationLatest on explicit support", () => {
		expect(readDeviceStatus({ deviceName: "PC", automationLatest: true })?.automationLatest).toBe(true);
		expect(readDeviceStatus({ deviceName: "PC" })?.automationLatest).toBeUndefined();
		expect(readDeviceStatus({ deviceName: "PC", automationLatest: "yes" })?.automationLatest).toBeUndefined();
	});

	it("only advertises automationRetarget on explicit support", () => {
		expect(readDeviceStatus({ deviceName: "PC", automationRetarget: true })?.automationRetarget).toBe(true);
		expect(readDeviceStatus({ deviceName: "PC" })?.automationRetarget).toBeUndefined();
		expect(readDeviceStatus({ deviceName: "PC", automationRetarget: "yes" })?.automationRetarget).toBeUndefined();
	});

	it("only advertises automationCron on explicit support", () => {
		expect(readDeviceStatus({ deviceName: "PC", automationCron: true })?.automationCron).toBe(true);
		expect(readDeviceStatus({ deviceName: "PC" })?.automationCron).toBeUndefined();
		expect(readDeviceStatus({ deviceName: "PC", automationCron: "yes" })?.automationCron).toBeUndefined();
	});

	it("only advertises taskOutput on explicit support", () => {
		expect(readDeviceStatus({ deviceName: "PC", taskOutput: true })?.taskOutput).toBe(true);
		expect(readDeviceStatus({ deviceName: "PC" })?.taskOutput).toBeUndefined();
		expect(readDeviceStatus({ deviceName: "PC", taskOutput: "true" })?.taskOutput).toBeUndefined();
	});

	it("only advertises queueAttachments on explicit support", () => {
		expect(readDeviceStatus({ deviceName: "PC", queueAttachments: true })?.queueAttachments).toBe(true);
		expect(readDeviceStatus({ deviceName: "PC" })?.queueAttachments).toBeUndefined();
		expect(readDeviceStatus({ deviceName: "PC", queueAttachments: "true" })?.queueAttachments).toBeUndefined();
	});

	it("preserves record identity and distinguishes missing knowledge history from malformed replies", () => {
		const record = {
			id: "a".repeat(24),
			updatedAt: 123,
			olderId: "b".repeat(24),
			truncated: false,
			items: [{ kind: "rate", text: "" }],
		};
		expect(readDeviceStatus({ deviceName: "Mac", knowledgeRecords: true })?.knowledgeRecords).toBe(true);
		expect(readDeviceStatus({ deviceName: "Mac" })?.knowledgeRecords).toBeUndefined();
		expect(readKnowledgeRecord({ record })).toMatchObject(record);
		expect(readKnowledgeRecord({ record: null })).toBeNull();
		expect(readKnowledgeRecord({ record: null }, record.id)).toBeUndefined();
		expect(readKnowledgeRecord({ record }, record.olderId)).toBeUndefined();
		for (const patch of [
			{ id: "/log" },
			{ truncated: "false" },
			{ updatedAt: -1 },
			{ items: [{ kind: "unknown", text: "" }] },
			{ items: Array(65).fill(record.items[0]) },
		]) {
			expect(readKnowledgeRecord({ record: { ...record, ...patch } })).toBeUndefined();
		}
	});
	it("keeps valid knowledge selection revisions and leaves older or malformed entries read-only", () => {
		const revision = "a4".repeat(32);
		const folder = readKnowledgeDirResponse({
			kbId: "library",
			relPath: "",
			entries: [
				{ id: "notes", type: "directory", hasWiki: true, revision },
				{ id: "old.md" },
				{ id: "bad.md", revision: "x".repeat(64) },
				{ id: "short.md", revision: "abcd" },
			],
		});
		expect(folder.entries[0]).toMatchObject({ id: "notes", hasWiki: true, revision });
		expect(folder.entries.slice(1).every((entry) => entry.revision === undefined)).toBe(true);
	});

	it("only advertises knowledgeBatch on explicit support", () => {
		expect(readDeviceStatus({ deviceName: "PC", knowledgeBatch: true })?.knowledgeBatch).toBe(true);
		expect(readDeviceStatus({ deviceName: "PC" })?.knowledgeBatch).toBeUndefined();
		expect(readDeviceStatus({ deviceName: "PC", knowledgeBatch: "true" })?.knowledgeBatch).toBeUndefined();
	});

	it("distinguishes omitted goals from clears and accepts only valid session goal facts", () => {
		const goal = {
			goalId: "g",
			objective: "Finish",
			status: "paused",
			tokensUsed: 2,
			timeUsedSeconds: 1.5,
			continuationCount: 1,
			reason: "restored",
		};
		expect(readDeviceStatus({ deviceName: "PC", goalMode: true })).toMatchObject({ goalMode: true });
		expect(readSessionState({ status: "idle", goal })).toMatchObject({ goal });
		expect(readSessionState({ status: "idle", goal: null })).toHaveProperty("goal", null);
		for (const invalid of [
			undefined,
			{},
			{ ...goal, continuationCount: -1 },
			{ ...goal, status: "stopping" },
			{ ...goal, tokensUsed: "yes" },
		]) {
			expect(readSessionState({ status: "idle", goal: invalid })).not.toHaveProperty("goal");
		}
	});

	it("never infers file management from project management, editing or a truthy string", () => {
		const record = { deviceName: "PC", projectManagement: true, fileWrite: true };
		expect(readDeviceStatus(record)?.fileManagement).toBeUndefined();
		expect(readDeviceStatus({ ...record, fileManagement: "true" })?.fileManagement).toBeUndefined();
		for (const fileManagement of [false, true])
			expect(readDeviceStatus({ ...record, fileManagement })?.fileManagement).toBe(fileManagement);
	});

	it("requires explicit support for project references", () => {
		expect(readDeviceStatus({ deviceName: "PC", fileReferences: true })).toMatchObject({ fileReferences: true });
		expect(readDeviceStatus({ deviceName: "PC", fileReferences: "yes" })).not.toHaveProperty("fileReferences");
	});

	it("only enables file editing and Git review when advertised and preserves partial lists", () => {
		const flags = {
			deviceName: "PC",
			fileWrite: true,
			gitDiff: true,
			pushRoute: `pr_${"b".repeat(32)}`,
			pushEnabled: true,
		};
		expect(readDeviceStatus({ ...flags, pushRoute: "invalid" })).not.toHaveProperty("pushEnabled");
		expect(readDeviceStatus(flags)).toMatchObject(flags);
		expect(readDeviceStatus({ ...flags, fileWrite: false })).toMatchObject({ fileWrite: false });
		for (const status of [
			{ deviceName: "PC", fileRead: true },
			{ ...flags, fileWrite: "yes", gitDiff: 1 },
		]) {
			expect(readDeviceStatus(status)).not.toHaveProperty("fileWrite");
			expect(readDeviceStatus(status)).not.toHaveProperty("gitDiff");
		}
		const partial = { isRepo: true, entries: [{ path: "docs/a.md", status: " M" }], truncated: true };
		expect(readGitStatus(partial)).toEqual(partial);
		expect(readGitStatus({ ...partial, truncated: 1 })).not.toHaveProperty("truncated");
	});

	it("keeps queue deltas distinct from snapshots and rejects malformed entries", () => {
		const entry = { id: "item", behavior: "followUp", kind: "message", displayText: "hello" };
		const snapshot = { paused: false, entries: [entry] };
		expect(readSessionState({ status: "running" })).not.toHaveProperty("queue");
		expect(readSessionState({ status: "idle", historyChanged: true })).toMatchObject({ historyChanged: true });
		expect(readSessionState({ status: "idle", historyChanged: "true" })).not.toHaveProperty("historyChanged");
		expect(readSessionState({ queue: { ...snapshot, snapshot: "hidden" } }).queue).toEqual(snapshot);
		expect(readSessionQueue({ paused: true, entries: [] })).toEqual({ paused: true, entries: [] });
		for (const invalid of [
			{ ...entry, id: "" },
			{ ...entry, id: " " },
			{ ...entry, id: "x".repeat(257) },
			{ ...entry, kind: "unknown" },
			{ ...entry, behavior: "now" },
			{ ...entry, displayText: 1 },
		]) {
			expect(readSessionQueue({ paused: true, entries: [invalid] })).toBeUndefined();
		}
		expect(readSessionQueue({ paused: false, entries: [entry, entry] })).toBeUndefined();
		expect(readSessionQueue({ paused: "true", entries: [] })).toBeUndefined();
	});

	it("accepts search hits only with a usable summary and a snippet", () => {
		const hit = { session: { id: "same", projectCwd: "/work" }, snippet: "match" };
		expect(
			readSessionSearchResults({
				results: [null, hit, hit, { session: {} }, { session: hit.session, snippet: 0 }],
				hasMore: true,
			}),
		).toMatchObject({ results: [hit], hasMore: true });
		expect(readSessionSearchResults({ results: [], hasMore: "false" })).toBeUndefined();
		const flags = {
			deviceName: "PC",
			sessionSearch: true,
			sessionTags: true,
			advancedSearch: true,
			sessionQueue: true,
		};
		expect(readDeviceStatus(flags)).toMatchObject(flags);
		expect(readDeviceStatus({ deviceName: "PC", sessionSearch: "true", sessionQueue: 1 })).not.toHaveProperty(
			"sessionQueue",
		);
	});

	it("exposes pending reviews without treating untrusted values as a decision", () => {
		const pending = { status: "waiting_input", pendingPlanReview: true };
		expect(readSessionState(pending)).toMatchObject(pending);
		expect(readSessionSummaries({ sessions: [{ id: "s", projectCwd: "/p", ...pending }] }).at(0)).toMatchObject(
			pending,
		);
		expect(readSessionState({ pendingPlanReview: "true" })).not.toHaveProperty("pendingPlanReview", true);
		expect(readDeviceStatus({ deviceName: "PC", chunkedUploads: true })).toMatchObject({ chunkedUploads: true });
	});

	it("keeps well-formed session summaries and drops malformed ones", () => {
		expect(
			readSessionSummaries({
				sessions: [
					{ id: "a", projectCwd: "/p", projectName: "P", title: "T", updatedAt: 5, status: "running", live: true },
					{ id: "b" },
					"junk",
				],
			}),
		).toEqual([
			{
				id: "a",
				projectCwd: "/p",
				projectName: "P",
				title: "T",
				preview: undefined,
				updatedAt: 5,
				status: "running",
				live: true,
				pinnedAt: undefined,
			},
		]);
		expect(readSessionSummaries(undefined)).toEqual([]);
	});

	it("reads the pin time only when it is a number", () => {
		const [pinned, unpinned] = readSessionSummaries({
			sessions: [
				{ id: "a", projectCwd: "/p", pinnedAt: 42 },
				{ id: "b", projectCwd: "/p", pinnedAt: "yesterday" },
			],
		});
		expect(pinned?.pinnedAt).toBe(42);
		expect(unpinned?.pinnedAt).toBeUndefined();
	});

	it("normalizes unknown statuses to idle and parses nested question requests", () => {
		const state = readSessionState({
			status: "weird",
			pendingQuestion: {
				requestId: "q1",
				questions: [
					{ question: "Deploy?", header: "Deploy", options: [{ label: "Yes" }, { nope: 1 }], multiSelect: false },
				],
			},
		});
		expect(state.status).toBe("idle");
		expect(state.pendingQuestion).toEqual({
			requestId: "q1",
			questions: [
				{ question: "Deploy?", header: "Deploy", options: [{ label: "Yes", description: "" }], multiSelect: false },
			],
		});
		expect(readQuestionRequest({ requestId: "q" })).toBeUndefined();
	});

	it("reads the model and thinking level a session runs with", () => {
		const state = readSessionState({
			status: "idle",
			model: "Claude Fable 5.1",
			modelKey: "anthropic/claude-fable-5-1",
			thinkingLevel: "high",
		});
		expect(state).toMatchObject({ modelKey: "anthropic/claude-fable-5-1", thinkingLevel: "high" });
		expect(readSessionState({ status: "idle" }).modelKey).toBeUndefined();
	});

	it("keeps model options with a key and their thinking levels", () => {
		expect(
			readModelOptions({
				models: [
					{
						key: "anthropic/claude-fable-5-1",
						name: "Claude Fable 5.1",
						provider: "anthropic",
						thinkingLevels: ["off", "low", 3, "high"],
						defaultThinkingLevel: "high",
						supportsImage: true,
					},
					{ key: "local/llama" },
					{ name: "no key" },
				],
			}),
		).toEqual([
			{
				key: "anthropic/claude-fable-5-1",
				name: "Claude Fable 5.1",
				provider: "anthropic",
				thinkingLevels: ["off", "low", "high"],
				defaultThinkingLevel: "high",
				supportsImage: true,
			},
			{
				key: "local/llama",
				name: "local/llama",
				provider: "local",
				thinkingLevels: [],
				defaultThinkingLevel: undefined,
				supportsImage: false,
			},
		]);
		expect(readModelOptions(undefined)).toEqual([]);
	});

	it("caps one upload well inside a sealed frame", () => {
		// base64 grows by 4/3 and the frame is sealed JSON; ~1.05 MB of plaintext fits the relay.
		expect(Math.ceil(REMOTE_MAX_UPLOAD_BYTES / 3) * 4).toBeLessThan(1_000_000);
	});

	it("reads authoritative user materials in both histories and events without treating legacy messages as empty lists", () => {
		const user = { kind: "user", text: "", at: 12 };
		const materials = [
			{ kind: "image" },
			{ kind: "file", name: "notes.md" },
			{ kind: "directory", name: "specs" },
			{ kind: "reference", name: "review" },
		];
		for (const parts of [materials, []]) {
			const event = { ...user, materials: parts };
			expect(readMessageEvent(event)).toEqual(event);
			expect(readTranscriptEntries({ entries: [{ ...event, id: "turn" }] })).toEqual([{ ...event, id: "turn" }]);
		}
		expect(readMessageEvent(user)).toEqual(user);
		expect(readTranscriptEntries({ entries: [{ ...user, id: "old" }] })).toEqual([{ ...user, id: "old" }]);
		for (const invalid of [
			null,
			[{ kind: "file", name: "/hidden/source.md" }],
			[{ kind: "directory", name: "C:\\hidden" }],
			[{ kind: "reference" }],
			[{ kind: "image", name: null }],
			Array(101).fill({ kind: "image" }),
		]) {
			const event = { ...user, materials: invalid };
			expect(readMessageEvent(event)).toBeUndefined();
			expect(
				readTranscriptEntries({
					entries: [
						{ ...event, id: "turn" },
						{ ...user, id: "ok" },
					],
				}),
			).toEqual([{ ...user, id: "ok" }]);
		}
	});

	it("reads message, tool and transcript payloads", () => {
		expect(readMessageEvent({ kind: "assistant_delta", text: "hi" })).toEqual({
			kind: "assistant_delta",
			text: "hi",
		});
		expect(readMessageEvent({ kind: "nope" })).toBeUndefined();
		expect(readToolEvent({ toolCallId: "t", toolName: "read", phase: "started", args: "{}" })).toMatchObject({
			toolName: "read",
			phase: "started",
		});
		expect(
			readTranscriptEntries({
				entries: [
					{ kind: "user", id: "1", text: "hello" },
					{ kind: "assistant", id: "2", text: "hey", toolCalls: [{ toolCallId: "t", toolName: "read" }, {}] },
					{ kind: "unknown", id: "3" },
				],
			}),
		).toEqual([
			{ kind: "user", id: "1", text: "hello", at: undefined },
			{
				kind: "assistant",
				id: "2",
				text: "hey",
				thinking: undefined,
				toolCalls: [
					{
						toolCallId: "t",
						toolName: "read",
						args: undefined,
						result: undefined,
						isError: false,
						durationMs: undefined,
					},
				],
				at: undefined,
				error: undefined,
			},
		]);
	});

	it("reads file entries, keeping the session directory's own empty path", () => {
		expect(
			readFileEntries({
				path: "",
				entries: [
					{ name: "out", path: "out", isDirectory: true, size: 0, modifiedAt: 3 },
					{ name: "a.md", path: "a.md", size: 12 },
					{ path: "nameless" },
					"junk",
				],
			}),
		).toEqual([
			{ name: "out", path: "out", isDirectory: true, size: 0, modifiedAt: 3 },
			{ name: "a.md", path: "a.md", isDirectory: false, size: 12, modifiedAt: 0 },
		]);
		expect(readFileEntries(undefined)).toEqual([]);
	});

	it("reads a file description and a chunk", () => {
		expect(
			readFileInfo({
				file: { name: "x.html", path: "~/Desktop/x.html", size: 5, modifiedAt: 9, mimeType: "text/html" },
			}),
		).toEqual({
			name: "x.html",
			path: "~/Desktop/x.html",
			isDirectory: false,
			size: 5,
			modifiedAt: 9,
			mimeType: "text/html",
			displayPath: "~/Desktop/x.html",
		});
		expect(readFileInfo({})).toBeUndefined();
		expect(readFileChunk({ data: "aGk=", offset: 0, totalSize: 2, modifiedAt: 9, mimeType: "text/plain" })).toEqual({
			data: "aGk=",
			offset: 0,
			totalSize: 2,
			modifiedAt: 9,
			mimeType: "text/plain",
		});
		expect(readFileChunk({ data: "aGk=" })).toBeUndefined();
	});

	it("treats a desktop that does not mention fileRead as unable to serve files", () => {
		const base = { deviceName: "Mac", lanEndpoints: [], relayEnabled: true, runningSessionCount: 0 };
		expect(readDeviceStatus({ ...base, fileRead: true })?.fileRead).toBe(true);
		expect(readDeviceStatus(base)?.fileRead).toBe(false);
	});

	it("treats a desktop that does not mention screen as streaming whenever P2P is up", () => {
		const base = { deviceName: "Mac", lanEndpoints: [], relayEnabled: true, runningSessionCount: 0 };
		expect(readDeviceStatus({ ...base, screen: true })?.screen).toBe(true);
		expect(readDeviceStatus(base)?.screen).toBe(false);
	});

	it("treats a desktop that does not mention toolResult as unable to answer tool.result", () => {
		const base = { deviceName: "Mac", lanEndpoints: [], relayEnabled: true, runningSessionCount: 0 };
		expect(readDeviceStatus({ ...base, toolResult: true })?.toolResult).toBe(true);
		expect(readDeviceStatus(base)?.toolResult).toBe(false);
	});

	it("treats a desktop that does not mention actions as unable to answer action.run", () => {
		const base = { deviceName: "Mac", lanEndpoints: [], relayEnabled: true, runningSessionCount: 0 };
		expect(readDeviceStatus({ ...base, actions: true })?.actions).toBe(true);
		expect(readDeviceStatus(base)?.actions).toBe(false);
	});

	it("reads the pointer's shape and keeps its hot spot inside the image", () => {
		expect(
			readScreenCursor({ image: "iVBOR", width: 28, height: 40, hotspotX: 5, hotspotY: 50, screenWidth: 1512 }),
		).toEqual({ image: "iVBOR", width: 28, height: 40, hotspotX: 5, hotspotY: 40, screenWidth: 1512 });
		expect(readScreenCursor({ image: "iVBOR", width: 0, height: 40, screenWidth: 1512 })).toBeUndefined();
		expect(readScreenCursor({ width: 28, height: 40, screenWidth: 1512 })).toBeUndefined();
	});

	it("reads the screen status and degrades states it does not know", () => {
		expect(readScreenStatus({ screen: "streaming", input: "ready" })).toEqual({
			screen: "streaming",
			input: "ready",
		});
		expect(readScreenStatus({ screen: "permission_denied", input: "permission_denied" })).toEqual({
			screen: "permission_denied",
			input: "permission_denied",
		});
		expect(readScreenStatus({ screen: "hdr", input: "gamepad" })).toEqual({
			screen: "unavailable",
			input: "unsupported",
		});
		expect(readScreenStatus({ screen: "streaming" })).toBeUndefined();
		expect(readScreenStatus("streaming")).toBeUndefined();
	});
});

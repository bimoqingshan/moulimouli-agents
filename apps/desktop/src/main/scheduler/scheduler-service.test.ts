import { mkdtemp, rm, writeFile } from "node:fs/promises";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { beforeEach, describe, expect, it, vi } from "vitest";
import type { ScheduledTask, TaskExecutionRecord } from "../../shared/automation.js";
import { remoteAutomationNotifications } from "../remote-control/remote-automation-notifications.js";
import {
	createRemoteAutomations,
	parseAutomationUpdate,
	parseRemoteAutomation,
	previewAutomation,
} from "../remote-control/remote-automations.js";
import { keyForPath } from "../remote-control/remote-transcript.js";

const stored = vi.hoisted(() => ({ tasks: [] as ScheduledTask[], records: [] as TaskExecutionRecord[] }));

vi.mock("../app-monitor/app-monitor-service.js", () => ({ recordAutomationTaskCreated: vi.fn() }));
vi.mock("./task-executor.js", () => ({
	abortTask: vi.fn(),
	AutomationAlreadyRunningError: class extends Error {},
	executeTask: vi.fn(),
	isTaskRunning: () => false,
}));
vi.mock("./task-storage.js", () => ({
	deleteRecordsBySessionPaths: vi.fn(async () => []),
	deleteTaskRecords: vi.fn(),
	generateId: () => "task-1",
	loadAutomationSessionLinks: vi.fn(async () => []),
	loadRecords: vi.fn(async (id: string) => stored.records.filter((record) => record.taskId === id)),
	loadTasks: async () => stored.tasks,
	mutateTasks: async <T>(mutate: (tasks: ScheduledTask[]) => T) => mutate(stored.tasks),
}));

import { SchedulerService } from "./scheduler-service.js";
import { abortTask, executeTask } from "./task-executor.js";

function service() {
	return new SchedulerService({
		getRuntime: vi.fn(),
		syncTask: vi.fn(),
		unscheduleTask: vi.fn(),
		isKnownProject: async () => true,
		sameProjectPath: (a, b) => a === b,
		conversationCwd: "C:/home/.astravia/conversation",
	});
}

describe("SchedulerService", () => {
	beforeEach(() => {
		stored.tasks = [];
		stored.records = [];
	});

	it("configures delivery from a phone without exposing credentials, changing the prompt or running the schedule", async () => {
		const scheduler = service();
		const task = await scheduler.createTask({
			name: "Digest",
			prompt: "Summarize",
			schedule: { kind: "daily", hour: 9, minute: 0 },
			runTarget: { mode: "new-session" },
			enabled: false,
			precheck: { command: "private command" },
		});
		const targets = [
			{
				id: "one",
				name: "Editors",
				enabled: true,
				updatedAt: "1",
				urlMask: "private",
				dingtalk: { atMobiles: ["private"] },
			},
		];
		let approve = false;
		const handle = remoteAutomationNotifications({
			scheduler,
			endpoints: () => targets,
			confirm: async () => approve,
		});
		const get = () => handle({ action: "get", id: task.id }, () => true, new AbortController().signal);
		const initial = await get();
		expect(initial).toMatchObject({
			status: "ready",
			settings: { notification: null, notifyClaw: false, webhooks: [{ name: "Editors" }] },
		});
		expect(JSON.stringify(initial)).not.toContain("private");
		const notification = { when: "failure", webhookIds: ["one"], template: "{{name}} · {{error}}" };
		const save = { action: "save", id: task.id, updatedAt: task.updatedAt, notification, notifyClaw: true };
		const change = (patch: object = {}) => handle({ ...save, ...patch }, () => true, new AbortController().signal);
		await expect(change()).resolves.toEqual({ status: "cancelled" });
		expect(await scheduler.getTask(task.id)).toEqual(task);
		approve = true;
		for (const patch of [
			{ precheck: { command: "new" } },
			{ notification: { ...notification, url: "https://example.invalid" } },
			{ notification: { ...notification, webhookIds: ["one", "one"] } },
			{ notification: { ...notification, template: "x".repeat(8193) } },
			{ notification: { ...notification, when: "maybe" } },
			{ notification: undefined },
		]) {
			await expect(change(patch)).rejects.toMatchObject({ code: "invalid_frame" });
		}
		await expect(change({ notification: { ...notification, webhookIds: ["missing"] } })).resolves.toEqual({
			status: "conflict",
		});
		targets[0]!.enabled = false;
		await expect(change()).resolves.toEqual({ status: "conflict" });
		targets[0]!.enabled = true;
		await expect(change()).resolves.toMatchObject({ status: "saved", settings: { notification, notifyClaw: true } });
		const saved = await scheduler.getTask(task.id);
		expect(saved).toMatchObject({
			notification,
			notifyClaw: true,
			prompt: task.prompt,
			precheck: task.precheck,
			enabled: false,
		});
		await expect(change()).resolves.toEqual({ status: "conflict" });
		approve = false;
		await expect(get()).resolves.toEqual({ status: "cancelled" });
		approve = true;
		await expect(get()).resolves.toMatchObject({ status: "ready", settings: { notification } });
		await expect(
			change({ updatedAt: saved.updatedAt, notification: null, notifyClaw: false }),
		).resolves.toMatchObject({ status: "saved", settings: { notification: null, notifyClaw: false } });
		expect((await scheduler.getTask(task.id)).notification).toBeUndefined();
	});

	it("rechecks notification recipients and phone access after approval before writing", async () => {
		const scheduler = service();
		const task = await scheduler.createTask({
			name: "Report",
			prompt: "Read",
			schedule: { kind: "daily", hour: 0, minute: 0 },
			runTarget: { mode: "new-session" },
			enabled: false,
		});
		let endpoint = { id: "one", name: "Team", enabled: true, updatedAt: "1" };
		let authorized = true;
		const request = {
			action: "save",
			id: task.id,
			updatedAt: task.updatedAt,
			notifyClaw: false,
			notification: { webhookIds: ["one"], when: "always", template: "{{reply}}" },
		};
		const handle = remoteAutomationNotifications({
			scheduler,
			endpoints: () => [endpoint],
			confirm: async (_name, _input, recipients) => {
				expect(recipients).toEqual(["Team"]);
				if (endpoint.updatedAt === "1") endpoint = { ...endpoint, updatedAt: "2" };
				else authorized = false;
				return true;
			},
		});
		const save = () => handle(request, () => authorized, new AbortController().signal);
		await expect(save()).resolves.toEqual({ status: "conflict" });
		await expect(save()).resolves.toEqual({ status: "cancelled" });
		expect(await scheduler.getTask(task.id)).toEqual(task);
	});

	it("puts automations without a project into the default conversation", async () => {
		const task = await service().createTask({
			name: "Daily",
			prompt: "Summarize",
			schedule: { kind: "daily", hour: 9, minute: 0 },
			runTarget: { mode: "same-session", sessionPath: null },
			enabled: true,
		});

		expect(task.runTarget).toEqual({
			mode: "same-session",
			projectCwd: "C:/home/.astravia/conversation",
			sessionPath: null,
		});
	});

	it("stores the reviewed session, preserves it on edit and only exposes its opaque ID", async () => {
		const dir = await mkdtemp(join(tmpdir(), "mobile-automation-"));
		try {
			const path = join(dir, "private.jsonl");
			await writeFile(path, "");
			const svc = service();
			const mobile = createRemoteAutomations(svc, {
				agents: async () => [],
				models: () => [],
				getRunningTask: () => undefined,
				isConversationCwd: () => false,
				conversationName: () => "Conversation",
			});
			const input = {
				name: "Review",
				prompt: "Check the last update",
				projectCwd: dir,
				scheduleKind: "daily" as const,
				hour: 7,
				minute: 15,
			};
			const task = await mobile.create(input, { projectCwd: dir, sessionPath: path });
			const { createdAt } = await svc.getTask(task.id);
			expect(task.createdAt).toBe(createdAt);
			expect(task).toMatchObject({ projectCwd: dir, targetMode: "same-session", boundSessionId: keyForPath(path) });
			const edited = await mobile.update({
				id: task.id,
				updatedAt: task.updatedAt!,
				name: "Review again",
				prompt: "Check the last update",
			});
			expect(edited?.boundSessionId).toBe(keyForPath(path));
			expect(edited?.createdAt).toBe(createdAt);
			expect((await svc.getTask(task.id)).runTarget).toEqual({
				mode: "same-session",
				projectCwd: dir,
				sessionPath: path,
			});
			const listed = await mobile.list();
			expect(listed[0].boundSessionId).toBe(keyForPath(path));
			expect(listed[0].createdAt).toBe(createdAt);
			expect((await mobile.toggle(task.id, false)).createdAt).toBe(createdAt);
			expect(JSON.stringify(listed)).not.toContain("private.jsonl");
			await rm(path);
			await expect(mobile.create(input, { projectCwd: dir, sessionPath: path })).rejects.toMatchObject({
				code: "not_found",
			});
			expect(await mobile.list()).toHaveLength(1);
		} finally {
			await rm(dir, { recursive: true, force: true });
		}
	});

	it("persists a pending dedicated chat and rejects an edit from before the first binding", async () => {
		const svc = service();
		const mobile = createRemoteAutomations(svc, {
			agents: async () => [
				{ id: "review", name: "Editor", libraryHandle: "editor", role: "", description: "Check" },
			],
			models: () => [],
			getRunningTask: () => undefined,
			isConversationCwd: () => true,
			conversationName: () => "Conversation",
		});
		const created = await mobile.create(
			{
				name: "Daily",
				prompt: "Check",
				agentProfileId: "review",
				scheduleKind: "daily",
				hour: 9,
				minute: 0,
			},
			{ sessionPath: null },
		);
		expect(created).toMatchObject({
			targetMode: "same-session",
			projectCwd: "C:/home/.astravia/conversation",
			agentName: "Editor",
		});
		expect(created.boundSessionId).toBeUndefined();
		const original = await svc.getTask(created.id);
		expect(original.runTarget).toMatchObject({ sessionPath: null });
		const edited = await mobile.update({
			id: created.id,
			updatedAt: created.updatedAt!,
			name: "Weekly",
			prompt: "Check",
			agentProfileId: null,
		});
		expect(edited?.agentProfileId).toBeUndefined();
		expect(edited?.targetMode).toBe("same-session");
		const path = "C:/sessions/dedicated.jsonl";
		stored.tasks[0] = {
			...stored.tasks[0],
			updatedAt: edited!.updatedAt! + 1,
			runTarget: { mode: "same-session", projectCwd: original.runTarget.projectCwd, sessionPath: path },
		};
		const change = {
			id: created.id,
			updatedAt: edited!.updatedAt!,
			name: "Daily",
			prompt: "Inspect",
			agentProfileId: "review",
		};
		expect(await mobile.update(change)).toBeUndefined();
		const [bound] = await mobile.list();
		expect(bound.boundSessionId).toBe(keyForPath(path));
		expect(JSON.stringify(bound)).not.toContain("dedicated.jsonl");
		await expect(mobile.update({ ...change, updatedAt: bound.updatedAt! })).rejects.toMatchObject({
			code: "invalid_frame",
		});
	});

	it("moves an existing task across chat modes in one revision and keeps notifications and its disabled state", async () => {
		const svc = service();
		const dir = await mkdtemp(join(tmpdir(), "automation-target-"));
		const path = join(dir, "conversation.jsonl");
		try {
			await writeFile(path, "");
			const mobile = createRemoteAutomations(svc, {
				agents: async () => [
					{ id: "review", name: "Editor", libraryHandle: "editor", role: "", description: "Review" },
				],
				models: () => [],
				getRunningTask: () => undefined,
				isConversationCwd: () => false,
				conversationName: () => "Conversation",
			});
			const original = await svc.createTask({
				name: "Review",
				prompt: "Report",
				enabled: true,
				runTarget: { mode: "new-session", projectCwd: "/work" },
				schedule: { kind: "daily", hour: 9, minute: 0 },
				agentProfileId: "review",
				notifyClaw: true,
				precheck: { command: "check" },
			});
			const edit = {
				id: original.id,
				name: "New report",
				prompt: "Review",
				updatedAt: original.updatedAt,
				projectCwd: dir,
			};
			const existing = { mode: "same-session" as const, projectCwd: dir, sessionPath: path };
			const bound = await mobile.update(edit, existing);
			expect(bound).toMatchObject({
				id: original.id,
				projectCwd: dir,
				targetMode: "same-session",
				boundSessionId: keyForPath(path),
				agentProfileId: "review",
			});
			expect(await mobile.update(edit, { mode: "new-session", projectCwd: dir })).toBeUndefined();
			expect((await svc.getTask(original.id)).runTarget).toEqual(existing);
			await svc.handleSessionsDeleted((p) => p === path);
			const [paused] = await mobile.list();
			expect(paused.suspendedReason).toBe("session-deleted");
			const pending = await mobile.update(
				{ ...edit, updatedAt: paused.updatedAt!, agentProfileId: null },
				{ ...existing, sessionPath: null },
			);
			expect(pending).toMatchObject({ targetMode: "same-session", enabled: false });
			expect(pending?.suspendedReason).toBeUndefined();
			expect(pending?.boundSessionId).toBeUndefined();
			expect(pending?.agentProfileId).toBeUndefined();
			const fresh = await mobile.update(
				{ ...edit, updatedAt: pending!.updatedAt!, agentProfileId: "review" },
				{ mode: "new-session", projectCwd: dir },
			);
			expect(fresh?.targetMode).toBe("new-session");
			expect(fresh?.policy).toEqual({ precheckTimeoutSeconds: 30, notifyClaw: true });
			expect(await svc.getTask(original.id)).toMatchObject({
				enabled: false,
				agentProfileId: "review",
				notifyClaw: true,
				precheck: { command: "check" },
				schedule: original.schedule,
				runTarget: { mode: "new-session", projectCwd: dir },
			});
		} finally {
			await rm(dir, { recursive: true, force: true });
		}
	});

	it("summarizes inherited settings across mobile reads and edits without sending configuration", async () => {
		const svc = service();
		const mobile = createRemoteAutomations(svc, {
			agents: async () => [],
			models: () => [],
			getRunningTask: () => undefined,
			isConversationCwd: () => true,
			conversationName: () => "Conversation",
		});
		const task = await svc.createTask({
			name: "Notes",
			prompt: "Report",
			enabled: true,
			schedule: { kind: "daily", hour: 9, minute: 0 },
			runTarget: { mode: "new-session" },
			precheck: { command: "private-check" },
			notification: {
				webhookIds: ["private-a", "private-b", "private-b"],
				when: "failure",
				template: "private-template",
			},
			notifyClaw: true,
		});
		const policy = { precheckTimeoutSeconds: 30, notifyClaw: true, webhooks: { count: 2, when: "failure" } };
		const [listed] = await mobile.list();
		const stopped = await mobile.toggle(task.id, false);
		const edit = { id: task.id, updatedAt: stopped.updatedAt!, name: "Revised", prompt: "Summarize" };
		const changed = await mobile.update(parseAutomationUpdate(edit));
		for (const result of [listed, stopped, changed]) {
			expect(result?.policy).toEqual(policy);
			expect(JSON.stringify(result)).not.toContain("private-");
		}
		expect(await svc.getTask(task.id)).toMatchObject({ notification: task.notification, precheck: task.precheck });
		await svc.updateTask(task.id, {
			precheck: { command: "private-other", timeoutSeconds: 77 },
			notification: null,
			notifyClaw: false,
		});
		expect((await mobile.list())[0].policy).toEqual({ precheckTimeoutSeconds: 77, notifyClaw: false });
		const newTask = await mobile.create({ scheduleKind: "daily", hour: 10, minute: 0, name: "New", prompt: "Notes" });
		expect(newTask.policy).toEqual({ notifyClaw: false });
		for (const key of ["policy", "precheck", "notifyClaw", "notification"]) {
			expect(() => parseAutomationUpdate({ ...edit, [key]: null })).toThrow();
			expect(() =>
				parseRemoteAutomation({ scheduleKind: "daily", name: "New", prompt: "Review", [key]: true }),
			).toThrow();
		}
	});

	it("signals changes from desktop edits to the phone without requiring a renderer", async () => {
		const svc = service();
		const mobile = createRemoteAutomations(svc, {
			agents: async () => [],
			models: () => [],
			getRunningTask: () => undefined,
			isConversationCwd: () => true,
			conversationName: () => "Conversation",
		});
		const changed = vi.fn();
		const stop = mobile.onChanged(changed);
		const task = await svc.createTask({
			name: "Daily",
			prompt: "Check notes",
			enabled: true,
			schedule: { kind: "daily", hour: 9, minute: 0 },
			runTarget: { mode: "new-session" },
		});
		expect((await mobile.list()).map((row) => row.name)).toEqual(["Daily"]);
		await svc.setEnabled(task.id, false);
		expect((await mobile.list())[0].enabled).toBe(false);
		expect(changed.mock.calls).toEqual([[], []]);
		stop();
		await svc.deleteTask(task.id);
		expect(changed).toHaveBeenCalledTimes(2);
		expect(await mobile.list()).toEqual([]);
	});

	it("uses a bound target exclusively and finds recent chats past a full page of missed runs", async () => {
		const svc = service();
		const mobile = createRemoteAutomations(svc, {
			agents: async () => [],
			models: () => [],
			getRunningTask: () => undefined,
			isConversationCwd: () => true,
			conversationName: () => "Conversation",
		});
		const draft = { name: "Review", prompt: "Summarize", scheduleKind: "daily" as const, hour: 9, minute: 0 };
		const task = await mobile.create(draft);
		expect(await mobile.sessionCandidates(task.id)).toEqual([]);
		const recent = "/project/recent.jsonl";
		const older = "/project/older.jsonl";
		stored.records = Array.from({ length: 25 }, (_, i) => ({
			id: `r${i}`,
			taskId: task.id,
			status: i < 22 ? "missed" : "success",
			startedAt: 100 - i,
			completedAt: null,
			prompt: "",
			responsePreview: "",
			...(i >= 22 ? { sessionPath: i < 24 ? recent : older } : {}),
		}));
		expect(await mobile.sessionCandidates(task.id)).toEqual([keyForPath(recent), keyForPath(older)]);
		await svc.updateTask(task.id, { runTarget: { mode: "same-session", sessionPath: null } });
		expect(await mobile.sessionCandidates(task.id)).toEqual([]);
		await svc.updateTask(task.id, { enabled: false, runTarget: { mode: "same-session", sessionPath: older } });
		expect(await mobile.sessionCandidates(task.id)).toEqual([keyForPath(older)]);
		await expect(mobile.sessionCandidates("gone")).rejects.toMatchObject({ code: "not_found" });
	});

	it("keeps the scheduled skill and body through mobile create, rename, replace and remove", async () => {
		const svc = service();
		const mobile = createRemoteAutomations(svc, {
			agents: async () => [],
			models: () => [],
			getRunningTask: () => undefined,
			isConversationCwd: () => true,
			conversationName: () => "Conversation",
		});
		const body = "Review the notes\nMention @skill:other in the summary";
		const prompt = `@skill:"Weekly report" ${body}`;
		const created = await mobile.create(parseRemoteAutomation({ name: "Review", scheduleKind: "daily", prompt }));
		expect((await svc.getTask(created.id)).prompt).toBe(prompt);
		for (const next of [prompt, `@skill:pdf ${body}`, body]) {
			const [current] = await mobile.list();
			const saved = await mobile.update(
				parseAutomationUpdate({ id: created.id, updatedAt: current.updatedAt, name: "Notes", prompt: next }),
			);
			expect(saved?.prompt).toBe(next);
			expect((await svc.getTask(created.id)).prompt).toBe(next);
		}
	});

	it("previews short months and saves hourly and month-end schedules on the desktop calendar", async () => {
		const svc = service();
		const mobile = createRemoteAutomations(svc, {
			agents: async () => [],
			models: () => [],
			getRunningTask: () => undefined,
			isConversationCwd: () => false,
			conversationName: () => "Conversation",
		});
		const hourly = { scheduleKind: "hourly" as const, minute: 15 };
		const monthly = { scheduleKind: "monthly" as const, monthDays: [31], lastDay: false, hour: 9, minute: 30 };
		const feb = (year: number) => new Date(year, 1, 1, 10, 2).getTime();
		expect(previewAutomation(hourly, feb(2027)).nextRunAt).toBe(new Date(2027, 1, 1, 10, 15).getTime());
		expect(previewAutomation(monthly, feb(2027)).nextRunAt).toBe(new Date(2027, 2, 31, 9, 30).getTime());
		const both = { ...monthly, lastDay: true };
		expect(previewAutomation(both, feb(2027)).nextRunAt).toBe(new Date(2027, 1, 28, 9, 30).getTime());
		expect(previewAutomation(both, feb(2028)).nextRunAt).toBe(new Date(2028, 1, 29, 9, 30).getTime());
		expect(previewAutomation(both, new Date(2027, 2, 31, 9, 30).getTime()).nextRunAt).toBe(
			new Date(2027, 3, 30, 9, 30).getTime(),
		);
		expect(await svc.listTasks()).toHaveLength(0);
		const fields = { name: "Hourly", prompt: "Report" };
		const task = await mobile.create({ ...fields, ...hourly });
		expect(task.timing).toEqual(hourly);
		expect((await svc.getTask(task.id)).schedule).toEqual({ kind: "hourly", minute: 15 });
		const changed = await mobile.update({ ...fields, id: task.id, updatedAt: task.updatedAt!, timing: both });
		expect(changed?.timing).toEqual(both);
		expect((await svc.getTask(task.id)).schedule).toEqual({
			kind: "monthly",
			days: [31, "last"],
			hour: 9,
			minute: 30,
		});
		const [listed] = await mobile.list();
		expect(listed.timing).toEqual(both);
		expect(listed.nextRunAt).toBeDefined();
	});

	it("previews, creates, preserves, edits and replaces a phone cron plan in the desktop time zone", async () => {
		const scheduler = service();
		const phone = createRemoteAutomations(scheduler, {
			agents: async () => [],
			models: () => [],
			getRunningTask: () => undefined,
			isConversationCwd: () => false,
			conversationName: () => "Conversation",
		});
		const fields = { name: "Morning", prompt: "Review", projectCwd: "/docs" };
		const cron = { scheduleKind: "custom" as const, cron: "*/15 8-18 * * 1-5" };
		const friday = new Date(2027, 0, 8, 18, 45).getTime();
		expect(previewAutomation(cron, friday)).toEqual({
			nextRunAt: new Date(2027, 0, 11, 8, 0).getTime(),
			timeZone: Intl.DateTimeFormat().resolvedOptions().timeZone,
		});
		expect(await scheduler.listTasks()).toEqual([]);
		const task = await phone.create(parseRemoteAutomation({ ...fields, ...cron, cron: "  */15  8-18 * * 1-5 " }));
		expect(task.timing).toEqual(cron);
		expect((await scheduler.getTask(task.id)).schedule).toEqual({ kind: "custom", cron: cron.cron });
		const renamed = await phone.update(
			parseAutomationUpdate({ ...fields, name: "Check", id: task.id, updatedAt: task.updatedAt }),
		);
		expect(renamed?.timing).toEqual(cron);
		const last = { scheduleKind: "custom" as const, cron: "5 17 L * *" };
		expect(previewAutomation(last, new Date(2028, 1, 1).getTime()).nextRunAt).toBe(
			new Date(2028, 1, 29, 17, 5).getTime(),
		);
		const patch = { ...fields, id: task.id, updatedAt: renamed?.updatedAt };
		const changed = await phone.update(parseAutomationUpdate({ ...patch, timing: last }));
		expect(changed?.timing).toEqual(last);
		expect((await phone.list())[0]).toMatchObject({
			scheduleKind: "custom",
			timing: last,
			nextRunAt: expect.any(Number),
		});
		expect(await phone.update(parseAutomationUpdate({ ...patch, timing: cron }))).toBeUndefined();
		const daily = { scheduleKind: "daily", hour: 9, minute: 0 };
		const updated = await phone.update(
			parseAutomationUpdate({ ...patch, updatedAt: changed?.updatedAt, timing: daily }),
		);
		expect(updated?.timing).toEqual(daily);
	});

	it("keeps scheduled tasks visible and stoppable when the expert directory cannot be read", async () => {
		const svc = service();
		const mobile = createRemoteAutomations(svc, {
			agents: async () => {
				throw new Error("Directory unavailable");
			},
			models: () => [],
			getRunningTask: () => undefined,
			isConversationCwd: () => true,
			conversationName: () => "Conversation",
		});
		const task = await svc.createTask({
			name: "Report",
			prompt: "Check",
			enabled: true,
			schedule: { kind: "daily", hour: 10, minute: 0 },
			runTarget: { mode: "new-session" },
			agentProfileId: "review",
		});
		const [listed] = await mobile.list();
		expect(listed.agentProfileId).toBe("review");
		expect(listed.agentName).toBeUndefined();
		const paused = await mobile.toggle(task.id, false);
		expect(paused.enabled).toBe(false);
		const change = { id: task.id, name: "New", prompt: "Check", updatedAt: paused.updatedAt! };
		await expect(mobile.update({ ...change, agentProfileId: "other" })).rejects.toThrow();
		expect((await svc.getTask(task.id)).agentProfileId).toBe("review");
		expect((await mobile.update({ ...change, agentProfileId: null }))?.agentProfileId).toBeUndefined();
	});

	it("checks expert choices against the library and preserves an unavailable selection until explicitly cleared", async () => {
		const svc = service();
		const reviewer = {
			id: "review",
			name: "Editor",
			libraryHandle: "editor",
			role: "",
			description: "Check reports",
		};
		const writer = { ...reviewer, id: "writer", name: "Author", libraryHandle: "author" };
		let library = [reviewer, writer];
		const mobile = createRemoteAutomations(svc, {
			agents: async () => library,
			models: () => [],
			getRunningTask: () => undefined,
			isConversationCwd: () => true,
			conversationName: () => "Conversation",
		});
		const draft = {
			name: "Summary",
			prompt: "Review the changes",
			scheduleKind: "daily" as const,
			hour: 8,
			minute: 15,
		};
		await expect(mobile.create({ ...draft, agentProfileId: "team-only" })).rejects.toMatchObject({
			code: "not_found",
		});
		expect(await svc.listTasks()).toHaveLength(0);
		const made = await mobile.create({ ...draft, agentProfileId: reviewer.id });
		expect(made).toMatchObject({ agentProfileId: reviewer.id, agentName: reviewer.name });
		expect((await svc.getTask(made.id)).agentProfileId).toBe(reviewer.id);
		expect(JSON.stringify(made)).not.toContain(reviewer.description);
		const base = { name: "Updated", prompt: draft.prompt, id: made.id, updatedAt: made.updatedAt! };
		const changed = await mobile.update({ ...base, agentProfileId: writer.id });
		expect(changed).toMatchObject({ agentProfileId: writer.id, agentName: writer.name });
		library = [];
		const [listed] = await mobile.list();
		expect(listed.agentProfileId).toBe(writer.id);
		expect(listed.agentName).toBeUndefined();
		const edit = { ...base, updatedAt: listed.updatedAt! };
		await expect(mobile.update({ ...edit, agentProfileId: reviewer.id })).rejects.toMatchObject({
			code: "not_found",
		});
		const kept = await mobile.update(edit);
		expect(kept?.agentProfileId).toBe(writer.id);
		const plain = await mobile.update({ ...base, updatedAt: kept!.updatedAt!, agentProfileId: null });
		expect(plain?.agentProfileId).toBeUndefined();
		expect((await svc.getTask(made.id)).agentProfileId).toBeUndefined();
	});

	it("creates, preserves, replaces and clears a phone-selected task model against the live catalog", async () => {
		const svc = service();
		const advanced = {
			key: "local/pro",
			provider: "local",
			name: "Pro",
			thinkingLevels: ["off", "high"],
			supportsImage: true,
		};
		const basic = { ...advanced, key: "local/basic", name: "Basic", thinkingLevels: [] };
		let models = [advanced, basic];
		const mobile = createRemoteAutomations(svc, {
			agents: async () => [],
			models: () => models,
			getRunningTask: () => undefined,
			isConversationCwd: () => false,
			conversationName: () => "Conversation",
		});
		const input = { name: "Review", prompt: "Check docs", scheduleKind: "daily" as const, hour: 12, minute: 15 };
		const model = { key: advanced.key, reasoning: "high" };
		await expect(mobile.create({ ...input, model: { key: "gone" } })).rejects.toMatchObject({ code: "not_found" });
		await expect(mobile.create({ ...input, model: { key: basic.key, reasoning: "high" } })).rejects.toMatchObject({
			code: "invalid_frame",
		});
		expect(await svc.listTasks()).toHaveLength(0);
		const created = await mobile.create({ ...input, model });
		expect(created.model).toEqual(model);
		expect((await svc.getTask(created.id)).model).toEqual(model);
		models = [basic];
		const [listed] = await mobile.list();
		expect(listed.model).toEqual(model);
		const patch = { id: created.id, updatedAt: listed.updatedAt!, name: "Docs", prompt: "Review" };
		await expect(mobile.update({ ...patch, model })).rejects.toMatchObject({ code: "not_found" });
		const kept = await mobile.update(patch);
		expect(kept?.model).toEqual(model);
		const changed = await mobile.update({ ...patch, updatedAt: kept!.updatedAt!, model: { key: basic.key } });
		expect(changed?.model).toEqual({ key: basic.key });
		const follow = await mobile.update({ ...patch, updatedAt: changed!.updatedAt!, model: null });
		expect(follow?.model).toBeUndefined();
		expect((await svc.getTask(created.id)).model).toBeUndefined();
	});

	it("runs the reviewed version once without enabling a paused schedule or starting a later edit", async () => {
		const scheduler = service();
		const mobile = createRemoteAutomations(scheduler, {
			agents: async () => [],
			models: () => [],
			getRunningTask: () => undefined,
			isConversationCwd: () => true,
			conversationName: () => "Conversation",
		});
		const run = vi.mocked(executeTask).mockResolvedValue(undefined);
		const original = await mobile.create({
			name: "Review",
			prompt: "Check",
			scheduleKind: "daily",
			hour: 9,
			minute: 15,
			enabled: false,
		});
		const revised = await scheduler.updateTask(original.id, { prompt: "Different work" });
		await expect(mobile.runNow(original.id, original.updatedAt)).rejects.toMatchObject({ code: "invalid_frame" });
		expect(run).not.toHaveBeenCalled();
		await mobile.runNow(revised.id, revised.updatedAt);
		expect(run).toHaveBeenCalledExactlyOnceWith(revised, undefined, expect.objectContaining({ trigger: "manual" }));
		expect(await scheduler.getTask(original.id)).toEqual(revised);
		expect(revised.enabled).toBe(false);
	});

	it("lets a phone stop just the listed run without changing the schedule", async () => {
		const mobile = createRemoteAutomations(service(), {
			agents: async () => [],
			models: () => [],
			getRunningTask: () => ({ recordId: "run-1", stopping: false }),
			isConversationCwd: () => true,
			conversationName: () => "Conversation",
		});
		const task = await mobile.create({
			name: "Report",
			prompt: "Summarize",
			scheduleKind: "daily",
			hour: 7,
			minute: 30,
		});
		const [listed] = await mobile.list();
		expect(listed).toMatchObject({ running: true, runId: "run-1", enabled: true });
		vi.mocked(abortTask).mockImplementation(async (id, runId) => id === task.id && runId === "run-1");
		expect(await mobile.abort(listed.id, "previous")).toBe(false);
		expect(await mobile.abort(listed.id, listed.runId!)).toBe(true);
		expect(stored.tasks[0]).toMatchObject({ enabled: true, schedule: { kind: "daily", hour: 7, minute: 30 } });
	});

	it("merges the newest 80 project runs across tasks and pages without exposing other projects", async () => {
		const svc = service();
		const mobile = createRemoteAutomations(svc, {
			agents: async () => [],
			models: () => [],
			getRunningTask: () => undefined,
			isConversationCwd: () => false,
			conversationName: () => "Conversation",
		});
		const task = await svc.createTask({
			name: "Alpha",
			prompt: "Private prompt",
			enabled: false,
			schedule: { kind: "daily", hour: 8, minute: 0 },
			runTarget: { mode: "new-session", projectCwd: "/work" },
		});
		const other = { ...task, id: "task-2", name: "Beta" };
		stored.tasks.push(other, {
			...other,
			id: "task-3",
			name: "Outside",
			runTarget: { mode: "new-session", projectCwd: "/work/sub" },
		});
		// Local record ids can repeat under different tasks. A timestamp alone cannot be a cursor.
		stored.records = Array.from({ length: 87 }, (_, i) => ({
			id: `run-${Math.floor(i / 2)}`,
			taskId: i % 2 === 0 ? task.id : other.id,
			status: "success",
			startedAt: 500 - Math.floor(i / 3),
			completedAt: null,
			prompt: "private prompt",
			responsePreview: "Report sent",
			sessionPath: "/work/private.jsonl",
			notifyError: "private detail",
			precheckOutput: "private check",
		}));
		stored.records.unshift({
			...stored.records[0],
			id: "foreign",
			taskId: "task-3",
			startedAt: 999,
			responsePreview: "Private project",
		});
		const first = await mobile.projectHistory("/work");
		expect(first.records).toHaveLength(20);
		expect(first.hasMore).toBe(true);
		expect(new Set(first.records.map((row) => row.taskName))).toEqual(new Set(["Alpha", "Beta"]));
		expect(first.records[0]).toMatchObject({
			startedAt: 500,
			preview: "Report sent",
			sessionId: keyForPath("/work/private.jsonl"),
			notificationFailed: true,
		});
		expect(JSON.stringify(first)).not.toMatch(/private|foreign|outside/i);
		const rows = [...first.records];
		stored.tasks.reverse();
		for (let i = 1; i < 4; i++) {
			const page = await mobile.projectHistory("/work", rows.at(-1)?.id);
			expect(page.hasMore).toBe(i < 3);
			rows.push(...page.records);
		}
		expect(new Set(rows.map((row) => row.id)).size).toBe(80);
		expect(rows.map((row) => row.startedAt)).toEqual(Array.from({ length: 80 }, (_, i) => 500 - Math.floor(i / 3)));
		await expect(mobile.projectHistory("/work/sub", first.records[0].id)).rejects.toMatchObject({
			code: "not_found",
		});
		expect((await mobile.projectHistory("/work/sub")).records).toMatchObject([{ taskName: "Outside" }]);
		expect(await mobile.projectHistory("/unused")).toEqual({ records: [], hasMore: false });
		await svc.updateTask(other.id, { runTarget: { mode: "new-session", projectCwd: "/elsewhere" } });
		expect((await mobile.projectHistory("/work")).records.every((row) => row.taskName === "Alpha")).toBe(true);
		expect((await mobile.projectHistory("/elsewhere")).records[0].taskName).toBe("Beta");
	});

	it("preserves desktop-only settings and pages through remote history without sending paths", async () => {
		const svc = service();
		const mobile = createRemoteAutomations(svc, {
			agents: async () => [],
			models: () => [],
			getRunningTask: () => undefined,
			isConversationCwd: () => false,
			conversationName: () => "Conversation",
		});
		const created = await svc.createTask({
			name: "Report",
			prompt: "Summarize",
			enabled: false,
			schedule: { kind: "interval", everyMinutes: 10, startAt: 123 },
			runTarget: { mode: "same-session", projectCwd: "/work", sessionPath: "/work/private.jsonl" },
			model: { key: "provider/model" },
			agentProfileId: "agent",
		});
		const [task] = await mobile.list();
		expect(task).toMatchObject({
			targetMode: "same-session",
			timing: { scheduleKind: "interval", everyMinutes: 10 },
		});
		const edit = { id: task.id, name: "Revised", prompt: "Review", updatedAt: created.updatedAt };
		await expect(mobile.update({ ...edit, projectCwd: "/other" })).rejects.toMatchObject({ code: "invalid_frame" });
		for (const agentProfileId of [null, "other"]) {
			await expect(mobile.update({ ...edit, agentProfileId })).rejects.toMatchObject({ code: "invalid_frame" });
		}
		const result = await mobile.update(edit);
		expect(result?.name).toBe("Revised");
		expect(await svc.getTask(task.id)).toMatchObject({
			...created,
			name: "Revised",
			prompt: "Review",
			updatedAt: result?.updatedAt,
		});
		await expect(mobile.update(edit)).resolves.toBeUndefined();
		stored.records = Array.from({ length: 21 }, (_, i) => ({
			id: `r${i}`,
			taskId: task.id,
			status: i === 0 ? "missed" : "success",
			startedAt: 200 - i,
			completedAt: null,
			prompt: "Do not repeat",
			responsePreview: i === 1 ? `${"a".repeat(1499)}🙂` : "OK",
			...(i === 0
				? { reason: "system-sleep" as const, missedCount: 2, missedUntil: 240 }
				: { sessionPath: "/work/private.jsonl" }),
			...(i === 1
				? { durationMs: 0, notifyError: "internal-delivery-detail", precheckOutput: "private-output" }
				: {}),
		}));
		const first = await mobile.history(task.id);
		expect(first.hasMore).toBe(true);
		expect(first.records[0]).toMatchObject({
			status: "missed",
			reason: "system-sleep",
			missedCount: 2,
			missedUntil: 240,
		});
		expect(first.records[1]).toMatchObject({ status: "success", durationMs: 0, notificationFailed: true });
		expect(first.records[2].durationMs).toBeUndefined();
		expect(first.records[2].notificationFailed).toBeUndefined();
		expect(JSON.stringify(first)).not.toMatch(/internal-delivery-detail|notifyError|private-output/);
		expect(first.records[1].sessionId).toHaveLength(24);
		expect(first.records[1].preview).toBe(`${"a".repeat(1499)}…`);
		expect(JSON.stringify(first)).not.toContain("/work/private");
		const second = await mobile.history(task.id, first.records.at(-1)?.id);
		expect(second).toMatchObject({ hasMore: false, records: [{ id: "r20", preview: "OK" }] });
		await expect(mobile.history(task.id, "no-longer-present")).rejects.toMatchObject({ code: "not_found" });
	});
	it("creates a one-time task in the selected project and can explicitly return to conversations", async () => {
		const svc = service();
		const mobile = createRemoteAutomations(svc, {
			agents: async () => [],
			models: () => [],
			getRunningTask: () => undefined,
			isConversationCwd: () => false,
			conversationName: () => "Conversation",
		});
		const at = Date.now() + 60000;
		const task = await mobile.create({
			name: "One-off",
			prompt: "Report",
			scheduleKind: "once",
			at,
			projectCwd: "/work",
		});
		expect(task).toMatchObject({ projectCwd: "/work", timing: { scheduleKind: "once", at } });
		const changed = await mobile.update({
			id: task.id,
			name: "Later",
			prompt: "Report",
			updatedAt: stored.tasks[0].updatedAt,
			projectCwd: null,
			timing: { scheduleKind: "weekly", weekdays: [3], hour: 18, minute: 30 },
		});
		expect(changed).toMatchObject({
			projectCwd: "C:/home/.astravia/conversation",
			timing: { scheduleKind: "weekly", weekdays: [3], hour: 18, minute: 30 },
		});
	});

	it("rejects a stale phone edit inside the same serialized write that applies changes", async () => {
		const svc = service();
		const task = await svc.createTask({
			name: "Daily",
			prompt: "Analyze",
			schedule: { kind: "daily", hour: 10, minute: 30 },
			runTarget: { mode: "new-session" },
			enabled: false,
		});
		const edits = await Promise.allSettled([
			svc.updateTask(task.id, { name: "Computer" }, task.updatedAt),
			svc.updateTask(task.id, { name: "Phone" }, task.updatedAt),
		]);
		expect(edits[0]).toMatchObject({ status: "fulfilled" });
		expect(edits[1]).toMatchObject({ status: "rejected", reason: { code: "SCHEDULER_TASK_CHANGED" } });
		expect(await svc.getTask(task.id)).toMatchObject({ name: "Computer", enabled: false, prompt: "Analyze" });
	});

	it("keeps the stored agent when a patch does not mention it, and leaves it alone after a rejected update", async () => {
		const svc = service();
		const created = await svc.createTask({
			name: "Daily",
			prompt: "Summarize",
			schedule: { kind: "daily", hour: 9, minute: 0 },
			runTarget: { mode: "new-session", projectCwd: "C:/repo" },
			agentProfileId: "agent-7",
			enabled: true,
		});
		expect(stored.tasks.map((task) => task.agentProfileId)).toEqual(["agent-7"]);

		await svc.updateTask(created.id, { name: "Renamed" });
		expect(stored.tasks[0]).toMatchObject({ name: "Renamed", agentProfileId: "agent-7" });

		for (const bad of ["", "  ", " agent-7 ", 7]) {
			await expect(svc.updateTask(created.id, { agentProfileId: bad as never })).rejects.toThrow(
				"Invalid agent selection.",
			);
		}
		expect(stored.tasks[0]).toMatchObject({ name: "Renamed", agentProfileId: "agent-7" });

		await svc.updateTask(created.id, { agentProfileId: null });
		expect(stored.tasks[0]).not.toHaveProperty("agentProfileId");
	});

	it("stores the chosen agent, rejects a blank one, and clears it with null", async () => {
		const input = {
			name: "Daily",
			prompt: "Summarize",
			schedule: { kind: "daily", hour: 9, minute: 0 } as const,
			runTarget: { mode: "new-session", projectCwd: "C:/repo" } as const,
			enabled: true,
		};
		const svc = service();
		const created = await svc.createTask({ ...input, agentProfileId: "agent-7" });
		expect(created.agentProfileId).toBe("agent-7");

		await expect(svc.updateTask("task-1", { agentProfileId: "  " })).rejects.toThrow("Invalid agent selection.");

		const cleared = await svc.updateTask("task-1", { agentProfileId: null });
		expect(cleared).not.toHaveProperty("agentProfileId");
	});

	it("rejects null when creating a task instead of persisting an empty agent field", async () => {
		const svc = service();
		await expect(
			svc.createTask({
				name: "Daily",
				prompt: "Summarize",
				schedule: { kind: "daily", hour: 9, minute: 0 },
				runTarget: { mode: "new-session", projectCwd: "C:/repo" },
				agentProfileId: null as never,
				enabled: true,
			}),
		).rejects.toThrow("Invalid agent selection.");
		expect(stored.tasks).toEqual([]);
	});

	it("clears a suspension once the target changes and keeps explicit projects as given", async () => {
		stored.tasks = [
			{
				id: "task-1",
				name: "Daily",
				prompt: "Summarize",
				schedule: { kind: "daily", hour: 9, minute: 0 },
				runTarget: { mode: "new-session", projectCwd: "C:/gone" },
				enabled: false,
				suspendedReason: "project-removed",
				createdAt: 1,
				updatedAt: 1,
				lastRunAt: null,
				lastRunStatus: null,
			},
		];

		const task = await service().updateTask("task-1", { runTarget: { mode: "new-session", projectCwd: "C:/repo" } });

		expect(task.runTarget).toEqual({ mode: "new-session", projectCwd: "C:/repo" });
		expect(task.suspendedReason).toBeUndefined();
	});
});

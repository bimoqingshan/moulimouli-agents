import { basename } from "node:path";
import type {
	RemoteAgentProfileSummary,
	RemoteAutomationCreateRequest,
	RemoteAutomationHistory,
	RemoteAutomationModel,
	RemoteAutomationProjectHistory,
	RemoteAutomationRun,
	RemoteAutomationTask,
	RemoteAutomationTiming,
	RemoteAutomationUpdateRequest,
	RemoteModelOption,
	RemoteRequestPayloads,
	RemoteResponsePayloads,
} from "@astravia/remote-control";
import {
	REMOTE_AUTOMATION_HISTORY_PAGE_SIZE,
	readAutomationAgentId,
	readAutomationModel,
	readAutomationTiming,
} from "@astravia/remote-control";
import type {
	AutomationRunTarget,
	AutomationSchedule,
	ScheduledTask,
	TaskExecutionRecord,
} from "../../shared/automation.js";
import { AUTOMATION_PRECHECK_DEFAULT_TIMEOUT_SECONDS } from "../../shared/automation.js";
import { localTimezone, nextFireTime } from "../scheduler/cron.js";
import type { SchedulerService } from "../scheduler/scheduler-service.js";
import { onTaskEvent } from "../scheduler/task-events.js";
import type { getRunningTask } from "../scheduler/task-executor.js";
import { RemoteOperationError } from "./remote-error-mapping.js";
import { keyForPath } from "./remote-transcript.js";

interface AutomationHost {
	readonly agents: () => Promise<readonly RemoteAgentProfileSummary[]>;
	readonly models: () => readonly RemoteModelOption[];
	readonly isConversationCwd: (cwd: string) => boolean;
	readonly conversationName: () => string;
	readonly getRunningTask: typeof getRunningTask;
}

type NewAutomation = Pick<
	RemoteAutomationCreateRequest,
	"name" | "prompt" | "projectCwd" | "enabled" | "model" | "agentProfileId"
> &
	RemoteAutomationTiming;

/** Resolved inside Desktop. A session file path is never parsed from the wire. */
export interface AutomationBinding {
	readonly projectCwd: string;
	readonly sessionPath: string;
}

export interface RemoteMirrorAutomations {
	readonly onChanged: (listener: () => void) => () => void;
	readonly models: AutomationHost["models"];
	readonly list: () => Promise<readonly RemoteAutomationTask[]>;
	readonly toggle: (id: string, enabled: boolean) => Promise<RemoteAutomationTask>;
	readonly runNow: (id: string, updatedAt?: number) => Promise<void>;
	readonly abort: (id: string, runId: string) => Promise<boolean>;
	readonly create: (
		input: NewAutomation,
		binding?: AutomationBinding | { readonly projectCwd?: string; readonly sessionPath: null },
	) => Promise<RemoteAutomationTask>;
	readonly update: (
		input: RemoteAutomationUpdateRequest,
		target?: AutomationRunTarget,
	) => Promise<RemoteAutomationTask | undefined>;
	readonly sessionCandidates: (id: string) => Promise<readonly string[]>;
	readonly history: (id: string, before?: string) => Promise<RemoteAutomationHistory>;
	readonly projectHistory: (projectCwd: string, before?: string) => Promise<RemoteAutomationProjectHistory>;
	readonly delete: (id: string) => Promise<void>;
}

export function automationId(payload: Record<string, unknown>): string {
	const id = typeof payload.id === "string" ? payload.id.trim() : "";
	if (!id) throw new RemoteOperationError("invalid_frame", "Automation id is required");
	return id;
}

function automationFields(payload: Record<string, unknown>) {
	if (["policy", "precheck", "notification", "notifyClaw"].some((field) => field in payload)) {
		throw new RemoteOperationError("invalid_frame", "Execution checks and notifications are read-only on mobile");
	}
	const name = typeof payload.name === "string" ? payload.name.trim() : "";
	const prompt = typeof payload.prompt === "string" ? payload.prompt.trim() : "";
	if (!name || !prompt || name.length > 200) {
		throw new RemoteOperationError("invalid_frame", "Invalid automation fields");
	}
	const projectCwd = payload.projectCwd;
	if (projectCwd !== undefined && projectCwd !== null && (typeof projectCwd !== "string" || !projectCwd.trim())) {
		throw new RemoteOperationError("invalid_frame", "Invalid project");
	}
	return { name, prompt, projectCwd };
}

function parseAgent(value: unknown): string {
	const id = readAutomationAgentId(value);
	if (!id) throw new RemoteOperationError("invalid_frame", "Invalid automation expert");
	return id;
}

function parseModel(value: unknown): RemoteAutomationModel {
	const model = readAutomationModel(value);
	if (!model) throw new RemoteOperationError("invalid_frame", "Invalid automation model");
	return model;
}

function availableModel(model: RemoteAutomationModel, host: AutomationHost): RemoteAutomationModel {
	const listed = host.models().find((item) => item.key === model.key);
	if (!listed) throw new RemoteOperationError("not_found", "Model is no longer available");
	if (model.reasoning && !listed.thinkingLevels.includes(model.reasoning))
		throw new RemoteOperationError("invalid_frame", "Unsupported reasoning level");
	return model;
}

function timingForWrite(value: unknown): RemoteAutomationTiming {
	const timing = readAutomationTiming(value);
	if (!timing || (timing.scheduleKind === "once" && timing.at <= Date.now())) {
		throw new RemoteOperationError("invalid_frame", "Invalid or expired automation schedule");
	}
	if (timing.scheduleKind === "custom") nextCalendarRun(timing, Date.now());
	return timing;
}

export function parseRemoteAutomation(payload: Record<string, unknown>): NewAutomation {
	const { name, prompt, projectCwd } = automationFields(payload);
	if (projectCwd === null || (payload.enabled !== undefined && typeof payload.enabled !== "boolean")) {
		throw new RemoteOperationError("invalid_frame", "Invalid automation options");
	}
	// The original create contract allows these fields to be omitted.
	const timing = timingForWrite(
		payload.scheduleKind === "hourly" || payload.scheduleKind === "monthly" || payload.scheduleKind === "custom"
			? payload
			: { hour: 9, minute: 0, weekdays: [1], everyMinutes: 60, ...payload },
	);
	return {
		name,
		prompt,
		...timing,
		...(payload.agentProfileId !== undefined ? { agentProfileId: parseAgent(payload.agentProfileId) } : {}),
		...(payload.model !== undefined ? { model: parseModel(payload.model) } : {}),
		...(projectCwd ? { projectCwd } : {}),
		...(typeof payload.enabled === "boolean" ? { enabled: payload.enabled } : {}),
	};
}

export function automationRevision(updatedAt: unknown): number {
	if (typeof updatedAt !== "number" || !Number.isSafeInteger(updatedAt) || updatedAt < 0) {
		throw new RemoteOperationError("invalid_frame", "A task revision is required");
	}
	return updatedAt;
}

export function parseAutomationUpdate(payload: Record<string, unknown>): RemoteAutomationUpdateRequest {
	const id = automationId(payload);
	const updatedAt = automationRevision(payload.updatedAt);
	return {
		id,
		updatedAt,
		...automationFields(payload),
		...(payload.agentProfileId !== undefined
			? { agentProfileId: payload.agentProfileId === null ? null : parseAgent(payload.agentProfileId) }
			: {}),
		...(payload.model !== undefined ? { model: payload.model === null ? null : parseModel(payload.model) } : {}),
		...(payload.timing !== undefined ? { timing: timingForWrite(payload.timing) } : {}),
	};
}

function toSchedule(input: RemoteAutomationTiming): AutomationSchedule {
	switch (input.scheduleKind) {
		case "custom":
			return { kind: "custom", cron: input.cron };
		case "hourly":
			return { kind: "hourly", minute: input.minute };
		case "monthly":
			return {
				kind: "monthly",
				hour: input.hour,
				minute: input.minute,
				days: input.lastDay ? [...input.monthDays, "last"] : input.monthDays,
			};
		case "daily":
			return { kind: "daily", hour: input.hour, minute: input.minute };
		case "weekly":
			return { kind: "weekly", weekdays: input.weekdays, hour: input.hour, minute: input.minute };
		case "interval":
			return { kind: "interval", everyMinutes: input.everyMinutes, startAt: Date.now() };
		case "once":
			return { kind: "once", at: input.at };
	}
}

function nextCalendarRun(timing: RemoteRequestPayloads["automation.preview"], after: number): number {
	const next = nextFireTime(toSchedule(timing), after);
	if (next === null) throw new RemoteOperationError("invalid_frame", "No upcoming execution");
	return next;
}

export function previewAutomation(value: unknown, after = Date.now()): RemoteResponsePayloads["automation.preview"] {
	const timing = readAutomationTiming(value);
	if (!timing || timing.scheduleKind === "once" || timing.scheduleKind === "interval")
		throw new RemoteOperationError("invalid_frame", "Expected a calendar schedule");
	return { nextRunAt: nextCalendarRun(timing, after), timeZone: localTimezone() };
}

function remoteTiming(schedule: AutomationSchedule): RemoteAutomationTiming {
	switch (schedule.kind) {
		case "custom":
			return { scheduleKind: "custom", cron: schedule.cron };
		case "hourly":
			return { scheduleKind: "hourly", minute: schedule.minute };
		case "monthly":
			return {
				scheduleKind: "monthly",
				hour: schedule.hour,
				minute: schedule.minute,
				monthDays: schedule.days.filter((day) => day !== "last").sort((a, b) => a - b),
				lastDay: schedule.days.includes("last"),
			};
		case "daily":
			return { scheduleKind: "daily", hour: schedule.hour, minute: schedule.minute };
		case "weekly":
			return { scheduleKind: "weekly", hour: schedule.hour, minute: schedule.minute, weekdays: schedule.weekdays };
		case "once":
			return { scheduleKind: "once", at: schedule.at };
		case "interval":
			return { scheduleKind: "interval", everyMinutes: schedule.everyMinutes };
	}
}

function pad2(value: number): string {
	return String(Math.max(0, Math.min(59, Math.floor(value)))).padStart(2, "0");
}

function summarizeSchedule(schedule: AutomationSchedule): string {
	switch (schedule.kind) {
		case "once":
			return new Date(schedule.at).toLocaleString();
		case "hourly":
			return `Hourly :${pad2(schedule.minute)}`;
		case "daily":
			return `Daily ${pad2(schedule.hour)}:${pad2(schedule.minute)}`;
		case "weekly":
			return `Weekly (${schedule.weekdays.join(",")}) ${pad2(schedule.hour)}:${pad2(schedule.minute)}`;
		case "monthly":
			return `Monthly (${schedule.days.join(",")}) ${pad2(schedule.hour)}:${pad2(schedule.minute)}`;
		case "interval":
			return `Every ${schedule.everyMinutes} min`;
		case "custom":
			return schedule.cron;
	}
}

function toRemoteAutomationTask(
	task: ScheduledTask,
	host: AutomationHost,
	names?: ReadonlyMap<string, string>,
): RemoteAutomationTask {
	const running = host.getRunningTask(task.id);
	const projectCwd = task.runTarget.projectCwd;
	const projectName = host.isConversationCwd(projectCwd)
		? host.conversationName()
		: basename(projectCwd) || projectCwd;
	const next = task.enabled ? nextFireTime(task.schedule, Date.now()) : null;
	return {
		id: task.id,
		name: task.name,
		prompt: task.prompt,
		policy: {
			notifyClaw: task.notifyClaw === true,
			...(task.precheck
				? { precheckTimeoutSeconds: task.precheck.timeoutSeconds ?? AUTOMATION_PRECHECK_DEFAULT_TIMEOUT_SECONDS }
				: {}),
			...(task.notification
				? { webhooks: { count: new Set(task.notification.webhookIds).size, when: task.notification.when } }
				: {}),
		},
		...(task.agentProfileId
			? { agentProfileId: task.agentProfileId, agentName: names?.get(task.agentProfileId) }
			: {}),
		...(task.model ? { model: task.model } : {}),
		enabled: task.enabled,
		scheduleKind: task.schedule.kind,
		timing: remoteTiming(task.schedule),
		targetMode: task.runTarget.mode,
		...(task.runTarget.mode === "same-session" && task.runTarget.sessionPath
			? { boundSessionId: keyForPath(task.runTarget.sessionPath) }
			: {}),
		createdAt: task.createdAt,
		updatedAt: task.updatedAt,
		scheduleSummary: summarizeSchedule(task.schedule),
		projectCwd,
		projectName,
		running: Boolean(running),
		...(running && !running.stopping ? { runId: running.recordId } : {}),
		...(task.lastRunAt != null ? { lastRunAt: task.lastRunAt } : {}),
		...(task.lastRunStatus != null ? { lastStatus: task.lastRunStatus } : {}),
		...(next != null ? { nextRunAt: next } : {}),
		...(task.suspendedReason ? { suspendedReason: task.suspendedReason } : {}),
	};
}

export function mapSchedulerError(error: unknown): never {
	if (error instanceof RemoteOperationError) throw error;
	const message = "The automation request could not be completed";
	const code =
		error && typeof error === "object" && "code" in error && typeof error.code === "string" ? error.code : "";
	if (code === "SCHEDULER_TASK_NOT_FOUND" || code === "SCHEDULER_SESSION_INVALID")
		throw new RemoteOperationError("not_found", message);
	if (code === "SCHEDULER_TASK_RUNNING") throw new RemoteOperationError("busy", message, true);
	if (code.startsWith("SCHEDULER_")) throw new RemoteOperationError("invalid_frame", message);
	throw new RemoteOperationError("internal_error", message);
}

function historyPreview(text: string): string {
	const limit = 1500;
	if (text.length <= limit) return text;
	// Keep valid surrogate pairs intact for native JSON decoders.
	const end = text.codePointAt(limit - 1)! > 0xffff ? limit - 1 : limit;
	return `${text.slice(0, end)}…`;
}

function historyPage<T extends { readonly id: string }>(entries: readonly T[], before?: string) {
	const start = before ? entries.findIndex((record) => record.id === before) + 1 : 0;
	if (before && !start) throw new RemoteOperationError("not_found", "History cursor no longer available");
	const records = entries.slice(start, start + REMOTE_AUTOMATION_HISTORY_PAGE_SIZE);
	return { records, hasMore: start + records.length < entries.length };
}

function toRemoteRun(record: TaskExecutionRecord): RemoteAutomationRun {
	return {
		id: record.id,
		startedAt: record.startedAt,
		status: record.status,
		...(record.sessionPath ? { sessionId: keyForPath(record.sessionPath) } : {}),
		...(record.responsePreview ? { preview: historyPreview(record.responsePreview) } : {}),
		...(record.error ? { error: historyPreview(record.error) } : {}),
		...(record.reason ? { reason: record.reason } : {}),
		...(record.missedCount ? { missedCount: record.missedCount } : {}),
		...(record.status === "missed" && record.missedUntil !== undefined ? { missedUntil: record.missedUntil } : {}),
		...(record.durationMs !== undefined && record.durationMs >= 0 ? { durationMs: record.durationMs } : {}),
		...((record.status === "success" || record.status === "failed") && record.notifyError
			? { notificationFailed: true }
			: {}),
	};
}

export function createRemoteAutomations(
	scheduler: Pick<
		SchedulerService,
		| "listTasks"
		| "onTasksChanged"
		| "getTask"
		| "getHistory"
		| "getProjectHistory"
		| "setEnabled"
		| "createTask"
		| "updateTask"
		| "runNow"
		| "abort"
		| "deleteTask"
	>,
	host: AutomationHost,
): RemoteMirrorAutomations {
	// The store reports read failures. Keep the task ID and omit its unavailable display name
	// so listing or pausing a task never depends on being able to load the expert directory.
	async function agentNames() {
		const profiles = await host.agents().catch(() => undefined);
		return profiles && new Map(profiles.map(({ id, name }) => [id, name]));
	}
	// Existing IDs can outlive a library entry. Only a newly selected expert must still be available.
	async function checkSelection(id: string | null | undefined, previous?: string) {
		if (id === null || (!id && !previous)) return undefined;
		const names = await agentNames();
		if (id) {
			if (!names) throw new RemoteOperationError("not_found", "The expert directory is unavailable");
			if (!names.has(id)) throw new RemoteOperationError("not_found", "Expert is no longer available");
		}
		return names;
	}
	return {
		models: host.models,
		onChanged: (listener) => onTaskEvent(scheduler, () => listener()),
		list: async () => {
			const tasks = await scheduler.listTasks();
			const names = tasks.some((task) => task.agentProfileId) ? await agentNames() : undefined;
			return tasks.map((task) => toRemoteAutomationTask(task, host, names));
		},
		abort: async (id, runId) => (await scheduler.abort(id, runId).catch(mapSchedulerError)).status === "accepted",
		toggle: async (id, enabled) => {
			const task = await scheduler.setEnabled(id, enabled).catch(mapSchedulerError);
			return toRemoteAutomationTask(task, host, task.agentProfileId ? await agentNames() : undefined);
		},
		runNow: async (id, updatedAt) => {
			await scheduler.runNow(id, updatedAt).catch(mapSchedulerError);
		},
		delete: async (id) => {
			await scheduler.deleteTask(id).catch(mapSchedulerError);
		},
		create: async (input, binding) => {
			const names = await checkSelection(input.agentProfileId);
			const created = await scheduler
				.createTask({
					name: input.name,
					prompt: input.prompt,
					...(input.agentProfileId ? { agentProfileId: input.agentProfileId } : {}),
					...(input.model ? { model: availableModel(input.model, host) } : {}),
					schedule: toSchedule(input),
					runTarget: binding
						? { mode: "same-session", projectCwd: binding.projectCwd, sessionPath: binding.sessionPath }
						: { mode: "new-session", projectCwd: input.projectCwd },
					enabled: input.enabled ?? true,
				})
				.catch(mapSchedulerError);
			return toRemoteAutomationTask(created, host, names);
		},
		update: async (input, target) => {
			const current = await scheduler.getTask(input.id).catch(mapSchedulerError);
			if (current.updatedAt !== input.updatedAt) return undefined;
			if (!target && input.projectCwd !== undefined && current.runTarget.mode !== "new-session") {
				throw new RemoteOperationError("invalid_frame", "An automation bound to a session must keep its project");
			}
			const runTarget =
				target ??
				(input.projectCwd !== undefined
					? { mode: "new-session" as const, projectCwd: input.projectCwd ?? undefined }
					: undefined);
			const destination = runTarget ?? current.runTarget;
			if (
				input.agentProfileId !== undefined &&
				destination.mode === "same-session" &&
				destination.sessionPath !== null
			)
				throw new RemoteOperationError("invalid_frame", "An existing conversation keeps its expert");
			const names = await checkSelection(input.agentProfileId, current.agentProfileId);
			try {
				const updated = await scheduler.updateTask(
					input.id,
					{
						name: input.name,
						prompt: input.prompt,
						...(input.agentProfileId !== undefined ? { agentProfileId: input.agentProfileId } : {}),
						...(input.model !== undefined
							? { model: input.model === null ? null : availableModel(input.model, host) }
							: {}),
						...(input.timing ? { schedule: toSchedule(input.timing) } : {}),
						...(runTarget ? { runTarget } : {}),
					},
					input.updatedAt,
				);
				return toRemoteAutomationTask(updated, host, names);
			} catch (error) {
				if (error && typeof error === "object" && "code" in error && error.code === "SCHEDULER_TASK_CHANGED")
					return undefined;
				mapSchedulerError(error);
			}
		},
		sessionCandidates: async (id) => {
			const { runTarget } = await scheduler.getTask(id).catch(mapSchedulerError);
			if (runTarget.mode === "same-session") return runTarget.sessionPath ? [keyForPath(runTarget.sessionPath)] : [];
			// The desktop returns runs newest first. Skips and misses may fill an entire history page.
			const entries = await scheduler.getHistory(id).catch(mapSchedulerError);
			const ids = new Set<string>();
			for (const record of entries) {
				if (record.sessionPath) ids.add(keyForPath(record.sessionPath));
			}
			return [...ids];
		},
		history: async (id, before) => {
			const page = historyPage(await scheduler.getHistory(id).catch(mapSchedulerError), before);
			return { records: page.records.map(toRemoteRun), hasMore: page.hasMore };
		},
		projectHistory: async (projectCwd, before) => {
			// Four pages cover the same 80 recent records as the desktop activity panel.
			const recent = await scheduler
				.getProjectHistory(projectCwd, 4 * REMOTE_AUTOMATION_HISTORY_PAGE_SIZE)
				.catch(mapSchedulerError);
			const page = historyPage(
				recent.map((entry) => ({
					...entry,
					id: JSON.stringify([entry.taskId, entry.record.id]),
				})),
				before,
			);
			return {
				records: page.records.map(({ id, taskName, record }) => ({ ...toRemoteRun(record), id, taskName })),
				hasMore: page.hasMore,
			};
		},
	};
}

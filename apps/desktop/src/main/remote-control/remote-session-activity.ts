import {
	readCodingAgentBackgroundTasksObservation,
	readCodingAgentPlanModeObservation,
	readCodingAgentSubagentsObservation,
	readCodingAgentTodoObservation,
} from "@astravia/coding-agent/session-extensions";
import type {
	RemoteBackgroundTask,
	RemotePlanSnapshot,
	RemoteSessionActivitySnapshot,
	RemoteTodoItem,
} from "@astravia/remote-control";
import type { HistoryEntry, SessionEvent } from "@astravia/runtime-core";

interface TrackedActivityState {
	plan?: RemotePlanSnapshot;
	permissionMode?: string;
	todos: RemoteTodoItem[];
	bashTasks: RemoteBackgroundTask[];
	subagents: RemoteBackgroundTask[];
}

function asRecord(value: unknown): Record<string, unknown> {
	return typeof value === "object" && value !== null && !Array.isArray(value)
		? (value as Record<string, unknown>)
		: {};
}

function normalizeTodoStatus(value: unknown): string {
	const raw = typeof value === "string" ? value.trim().toLowerCase() : "";
	if (raw === "completed" || raw === "done") return "done";
	if (raw === "in_progress" || raw === "running" || raw === "active") return "in_progress";
	return "pending";
}

function parseTodoListFromArgs(args: unknown): RemoteTodoItem[] | undefined {
	const rec = asRecord(args);
	const list = Array.isArray(rec.todos) ? rec.todos : Array.isArray(rec.plan) ? rec.plan : undefined;
	if (!list) return undefined;
	const items: RemoteTodoItem[] = [];
	for (let i = 0; i < list.length; i += 1) {
		const raw = list[i];
		if (typeof raw === "string" && raw.trim()) {
			items.push({ id: String(i + 1), content: raw.trim(), status: "pending" });
			continue;
		}
		const obj = asRecord(raw);
		const content =
			typeof obj.content === "string"
				? obj.content.trim()
				: typeof obj.step === "string"
					? obj.step.trim()
					: typeof obj.title === "string"
						? obj.title.trim()
						: "";
		if (!content) continue;
		const id = typeof obj.id === "string" || typeof obj.id === "number" ? String(obj.id) : String(i + 1);
		const activeForm =
			typeof obj.activeForm === "string" && obj.activeForm.trim() ? obj.activeForm.trim() : undefined;
		items.push({
			id,
			content,
			status: normalizeTodoStatus(obj.status),
			...(activeForm ? { activeForm } : {}),
		});
	}
	return items;
}

/**
 * Fallback extraction from durable transcript history when a session has not
 * emitted live extension observations yet (e.g. a closed/idle session opened from mobile).
 */
export function extractActivityFromHistory(history: readonly HistoryEntry[]): RemoteSessionActivitySnapshot {
	let plan: RemotePlanSnapshot | undefined;
	let todos: RemoteTodoItem[] = [];

	for (const entry of history) {
		if (!entry || entry.type !== "message" || entry.message.role !== "assistant") continue;
		for (const part of entry.message.content) {
			if (part.type !== "toolCall") continue;
			const name = part.name.toLowerCase();
			if (name === "todowrite" || name === "todo_write" || name === "update_plan") {
				const parsed = parseTodoListFromArgs(part.arguments);
				if (parsed) todos = parsed;
			} else if (name === "exit_plan_mode" || name === "submit_plan" || name === "plan_mode") {
				const args = asRecord(part.arguments);
				const content =
					typeof args.plan === "string"
						? args.plan.trim()
						: typeof args.content === "string"
							? args.content.trim()
							: "";
				if (content) {
					plan = {
						content,
						status: typeof args.status === "string" && args.status.trim() ? args.status.trim() : "pending-review",
					};
				}
			}
		}
	}

	return {
		...(plan ? { plan } : {}),
		todos,
		backgroundTasks: [],
	};
}

export function mapBackgroundTasks(tasks: readonly unknown[]): RemoteBackgroundTask[] {
	return tasks.map((task, idx) => {
		const raw = asRecord(task);
		const command = typeof raw.command === "string" ? raw.command.trim() : "";
		const description = typeof raw.description === "string" ? raw.description.trim() : "";
		const title = command || description || (typeof raw.id === "string" ? raw.id : `task-${idx + 1}`);
		const tail = typeof raw.tail === "string" ? raw.tail.trim() : "";
		const legacyOutput = typeof raw.output === "string" ? raw.output.trim() : "";
		const exitCode = typeof raw.exitCode === "number" ? raw.exitCode : undefined;
		const detail = tail
			? tail.slice(-300).replace(/^[\uDC00-\uDFFF]/, "")
			: exitCode !== undefined
				? `exit ${exitCode}`
				: description && description !== title
					? description
					: legacyOutput
						? legacyOutput.slice(0, 200).replace(/[\uD800-\uDBFF]$/, "")
						: undefined;
		return {
			id: String(raw.id ?? `bash-${idx + 1}`),
			kind: "bash",
			title,
			status: typeof raw.status === "string" ? raw.status : "running",
			...(detail ? { detail } : {}),
		};
	});
}

export function mapSubagents(agents: readonly unknown[]): RemoteBackgroundTask[] {
	return agents.map((agent, idx) => {
		const raw = asRecord(agent);
		const title =
			typeof raw.title === "string" && raw.title.trim()
				? raw.title.trim()
				: typeof raw.taskName === "string" && raw.taskName.trim()
					? raw.taskName.trim()
					: typeof raw.agentType === "string" && raw.agentType.trim()
						? raw.agentType.trim()
						: typeof raw.label === "string" && raw.label.trim()
							? raw.label.trim()
							: typeof raw.name === "string" && raw.name.trim()
								? raw.name.trim()
								: typeof raw.task === "string" && raw.task.trim()
									? raw.task.trim().slice(0, 80)
									: `subagent-${idx + 1}`;
		const progress = asRecord(raw.todoProgress);
		const progressText =
			typeof progress.done === "number" && typeof progress.total === "number" && progress.total > 0
				? `${progress.done}/${progress.total}`
				: undefined;
		const body =
			typeof raw.errorMessage === "string" && raw.errorMessage.trim()
				? raw.errorMessage.trim()
				: typeof raw.finalText === "string" && raw.finalText.trim()
					? raw.finalText.trim()
					: typeof raw.error === "string" && raw.error.trim()
						? raw.error.trim()
						: typeof raw.currentActivity === "string" && raw.currentActivity.trim()
							? raw.currentActivity.trim()
							: undefined;
		const parts = [progressText, body?.slice(0, 240)].filter((p): p is string => Boolean(p));
		const detail = parts.length > 0 ? parts.join(" · ") : undefined;
		return {
			id: String(raw.id ?? raw.runId ?? `sub-${idx + 1}`),
			kind: "subagent",
			title,
			status: typeof raw.status === "string" ? raw.status : "running",
			...(detail ? { detail } : {}),
		};
	});
}

export function mapTodoItems(items: readonly unknown[]): RemoteTodoItem[] {
	return items.map((item) => {
		const raw = asRecord(item);
		const activeForm =
			typeof raw.activeForm === "string" && raw.activeForm.trim() ? raw.activeForm.trim() : undefined;
		return {
			id: String(raw.id ?? raw.content ?? ""),
			content: String(raw.content ?? ""),
			status: normalizeTodoStatus(raw.status),
			...(activeForm ? { activeForm } : {}),
		};
	});
}

export interface LiveActivityHydration {
	readonly plan?: RemotePlanSnapshot;
	readonly permissionMode?: string;
	readonly todos?: readonly RemoteTodoItem[];
	readonly bashTasks?: readonly RemoteBackgroundTask[];
	readonly subagents?: readonly RemoteBackgroundTask[];
	readonly pendingPlanRequestId?: string;
}

export function mergeLiveActivitySnapshot(
	base: RemoteSessionActivitySnapshot,
	live: LiveActivityHydration,
): RemoteSessionActivitySnapshot {
	const permissionMode = live.permissionMode ?? base.permissionMode;
	const basePlan = live.plan ?? base.plan;
	const plan: RemotePlanSnapshot | undefined = basePlan
		? {
				...basePlan,
				...(permissionMode ? { permissionMode } : {}),
				...(live.pendingPlanRequestId ? { pendingRequestId: live.pendingPlanRequestId } : {}),
			}
		: live.pendingPlanRequestId
			? {
					content: "",
					status: "pending-review",
					pendingRequestId: live.pendingPlanRequestId,
					...(permissionMode ? { permissionMode } : {}),
				}
			: undefined;
	const todos = live.todos && live.todos.length > 0 ? [...live.todos] : base.todos;
	const bashTasks = live.bashTasks ?? [];
	const subagents = live.subagents ?? [];
	const backgroundTasks =
		live.bashTasks !== undefined || live.subagents !== undefined
			? [...bashTasks, ...subagents]
			: base.backgroundTasks;
	return {
		...(plan ? { plan } : {}),
		...(permissionMode ? { permissionMode } : {}),
		todos,
		backgroundTasks,
	};
}

/** Tracks live Plan / Todo / Background task state per session key. */
export class SessionActivityTracker {
	private readonly states = new Map<string, TrackedActivityState>();

	observe(sessionKey: string, event: SessionEvent): void {
		if (event.type !== "session.extension") return;
		const current = this.states.get(sessionKey) ?? { todos: [], bashTasks: [], subagents: [] };

		const planState = readCodingAgentPlanModeObservation(event);
		if (planState) {
			current.permissionMode = planState.permissionMode;
			if (planState.plan) {
				current.plan = {
					content: planState.plan.content,
					status: planState.plan.status,
					permissionMode: planState.permissionMode,
				};
			} else {
				delete current.plan;
			}
			this.states.set(sessionKey, current);
			return;
		}

		const todoItems = readCodingAgentTodoObservation(event);
		if (todoItems) {
			current.todos = mapTodoItems(todoItems);
			this.states.set(sessionKey, current);
			return;
		}

		const bgTasks = readCodingAgentBackgroundTasksObservation(event);
		if (bgTasks) {
			current.bashTasks = mapBackgroundTasks(bgTasks);
			this.states.set(sessionKey, current);
			return;
		}

		const subagents = readCodingAgentSubagentsObservation(event);
		if (subagents) {
			current.subagents = mapSubagents(subagents);
			this.states.set(sessionKey, current);
		}
	}

	snapshot(sessionKey: string, history: readonly HistoryEntry[]): RemoteSessionActivitySnapshot {
		const live = this.states.get(sessionKey);
		const fallback = extractActivityFromHistory(history);
		const permissionMode = live?.permissionMode ?? fallback.permissionMode;
		const plan = live?.plan ?? fallback.plan;
		const todos = live && live.todos.length > 0 ? live.todos : fallback.todos;
		const backgroundTasks = live ? [...live.bashTasks, ...live.subagents] : [];
		return {
			...(plan ? { plan: { ...plan, ...(permissionMode ? { permissionMode } : {}) } } : {}),
			...(permissionMode ? { permissionMode } : {}),
			todos,
			backgroundTasks,
		};
	}

	forget(sessionKey: string): void {
		this.states.delete(sessionKey);
	}
}

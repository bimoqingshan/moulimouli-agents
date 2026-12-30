import type { RemoteResponsePayloads, RemoteSessionQueue, RemoteSessionQueueAction } from "@astravia/remote-control";
import type {
	PromptRequest,
	RuntimeQueuePromptIfRunningOutcome,
	RuntimeRecalledQueuedMessage,
	RuntimeSessionQueueStateView,
} from "@astravia/runtime-core";
import { RemoteOperationError } from "./remote-error-mapping.js";
import { queueDisplayText, type RemoteQueueDrafts } from "./remote-queue-drafts.js";
import { sessionSnippet } from "./remote-transcript.js";

/** The runtime, shared with the desktop, owns all admission, persistence and dispatch. */
export interface RemoteQueueRuntime {
	peekQueuedMessage(sessionId: string, itemId: string): RuntimeRecalledQueuedMessage | null;
	getQueueState(sessionId: string): RuntimeSessionQueueStateView;
	queuePromptIfRunning(sessionId: string, request: PromptRequest): Promise<RuntimeQueuePromptIfRunningOutcome>;
	reorderQueuedMessages(sessionId: string, itemIds: readonly string[]): void;
	removeQueuedMessage(sessionId: string, itemId: string): boolean;
	guideQueuedMessage(sessionId: string, itemId: string): Promise<"promoted" | "started" | "missing">;
	resumeQueue(sessionId: string): Promise<void>;
}

const VISIBLE = 50;

// Queue events also contain the full persistence snapshot. Copy only the fields needed by a phone.
export function presentRemoteQueue(state: RuntimeSessionQueueStateView): RemoteSessionQueue {
	const entries = state.entries.slice(0, VISIBLE).map(({ id, behavior, kind, displayText }) => ({
		id,
		behavior,
		kind: kind ?? "message",
		displayText: sessionSnippet(queueDisplayText(displayText)),
	}));
	return { paused: state.paused, entries, ...(entries.length < state.entries.length ? { hasMore: true } : {}) };
}

function queueId(value: unknown): string {
	if (typeof value === "string" && value.trim() && value.length <= 256) return value;
	throw new RemoteOperationError("invalid_frame", "Invalid queue item id");
}

export function queueAction(payload: Record<string, unknown>): RemoteSessionQueueAction {
	const { action, itemId } = payload;
	if ((action === "list" || action === "resume") && itemId === undefined) return { action };
	if (action === "remove" && payload.draftId !== undefined) {
		return { action, itemId: queueId(itemId), draftId: queueId(payload.draftId) };
	}
	if (action === "remove" || action === "guide") return { action, itemId: queueId(itemId) };
	if (action === "swap" && payload.firstId !== payload.secondId && itemId === undefined) {
		return { action, firstId: queueId(payload.firstId), secondId: queueId(payload.secondId) };
	}
	throw new RemoteOperationError("invalid_frame", "Invalid queue action");
}

/** Fetch before removing: if the phone never receives the draft the original remains queued. */
export interface QueueDraftScope {
	readonly store: RemoteQueueDrafts;
	readonly deviceId: string;
	readonly sessionKey: string;
}

export function queueDraft(
	runtime: RemoteQueueRuntime,
	sessionId: string,
	value: unknown,
	scope?: QueueDraftScope,
): RemoteResponsePayloads["session.queue.draft"] {
	const itemId = queueId(value);
	const entry = runtime
		.getQueueState(sessionId)
		.entries.slice(0, VISIBLE)
		.find((item) => item.id === itemId);
	if (!entry || entry.kind === "context_compaction")
		throw new RemoteOperationError("not_found", "Queued message is no longer available");
	const text = entry.displayText;
	if (!entry.canRecallAsText && scope)
		return scope.store.offer(scope, itemId, runtime.peekQueuedMessage(sessionId, itemId));
	if (!entry.canRecallAsText || !text.trim() || text.length > 100_000 || queueDisplayText(text) !== text)
		return { itemId, desktopOnly: true };
	return { itemId, text };
}

export async function applyQueueAction(
	runtime: RemoteQueueRuntime,
	sessionId: string,
	request: RemoteSessionQueueAction,
	scope?: QueueDraftScope,
): Promise<RemoteSessionQueue> {
	const state = runtime.getQueueState(sessionId);
	if (request.action === "list") return presentRemoteQueue(state);
	if (request.action === "swap") {
		const index = state.entries.findIndex((entry) => entry.id === request.firstId);
		const first = state.entries[index];
		const second = state.entries[index + 1];
		if (
			!first ||
			!second ||
			index + 1 >= VISIBLE ||
			second.id !== request.secondId ||
			[first, second].some((item) => item.behavior !== "followUp" || item.kind === "context_compaction")
		) {
			throw new RemoteOperationError("busy", "Queued messages changed or cannot be moved", true);
		}
		// Preserve the unseen tail and the order of all unrelated entries, including barriers.
		const order = state.entries
			.filter((item) => item.behavior === "followUp")
			.map(({ id }) => (id === first.id ? second.id : id === second.id ? first.id : id));
		runtime.reorderQueuedMessages(sessionId, order);
	} else if (request.action === "resume") {
		if (state.paused) await runtime.resumeQueue(sessionId);
	} else if ("itemId" in request) {
		const entry = state.entries.find((item) => item.id === request.itemId);
		const missing = new RemoteOperationError("not_found", "Queued message is no longer available");
		if (!entry) throw missing;
		if (request.action === "remove") {
			if (request.draftId) {
				if (!scope || entry.kind === "context_compaction" || state.entries.indexOf(entry) >= VISIBLE) throw missing;
				scope.store.take(scope, request.draftId, entry.id, runtime, sessionId);
			} else if (!runtime.removeQueuedMessage(sessionId, entry.id)) throw missing;
		} else {
			if (state.paused || entry.behavior !== "followUp" || entry.kind === "context_compaction") {
				throw new RemoteOperationError("busy", "Queued message cannot guide the current turn", true);
			}
			if ((await runtime.guideQueuedMessage(sessionId, entry.id)) === "missing") throw missing;
		}
	}
	return presentRemoteQueue(runtime.getQueueState(sessionId));
}

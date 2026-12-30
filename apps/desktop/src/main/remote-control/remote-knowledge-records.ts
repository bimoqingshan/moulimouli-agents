import { AI_ERROR_CODES, type AssistantMessage } from "@astravia/ai";
import type { RemoteKnowledgeRecord, RemoteResponsePayloads } from "@astravia/remote-control";
import type { HistoryEntry } from "@astravia/runtime-core";
import { RemoteOperationError } from "./remote-error-mapping.js";
import { keyForPath, sessionSnippet, textOf } from "./remote-transcript.js";

type ProcessingSession = {
	readonly path: string;
	readonly modifiedAt: number;
	readonly access: { readonly readHistory: boolean };
};
type Item = RemoteKnowledgeRecord["items"][number];

// Processing sessions contain internal prompts, tool inputs and provider details. Only send a known reason.
function failureKind(code?: string): Item["kind"] {
	switch (code) {
		case AI_ERROR_CODES.AUTHENTICATION_FAILED:
		case AI_ERROR_CODES.PERMISSION_DENIED:
			return "auth";
		case AI_ERROR_CODES.BILLING_REQUIRED:
			return "billing";
		case AI_ERROR_CODES.RATE_LIMITED:
			return "rate";
		case AI_ERROR_CODES.CONTEXT_OVERFLOW:
			return "context";
		case AI_ERROR_CODES.MODEL_NOT_FOUND:
			return "model";
		case AI_ERROR_CODES.TRANSPORT_FAILED:
			return "network";
		case AI_ERROR_CODES.TIMEOUT:
			return "timeout";
		case AI_ERROR_CODES.ABORTED:
			return "aborted";
		default:
			return "error";
	}
}

function assistantFailure(message: AssistantMessage): Item["kind"] | undefined {
	if (message.stopReason === "aborted") return "aborted";
	if (message.stopReason === "error" || message.errorMessage) return failureKind(message.failure?.code);
	return undefined;
}

function recordItems(history: readonly HistoryEntry[]): Pick<RemoteKnowledgeRecord, "items" | "truncated"> {
	const items: Item[] = [];
	let truncated = false;
	function add(kind: Item["kind"], text = "") {
		if (items.length >= 64) {
			truncated = true;
			return;
		}
		if (text.length > 2000) truncated = true;
		items.push({ kind, text: sessionSnippet(text, 2000) });
	}
	function addReply(message: AssistantMessage) {
		const text = textOf(message.content).trim();
		if (text) add("reply", text);
	}
	// The runtime can record a single failure both on the reply and in a separate error entry.
	for (let i = history.length - 1; i >= 0; i--) {
		const entry = history[i];
		if (entry.type === "error") {
			const kind = failureKind(entry.code);
			const previous = history[i - 1];
			const reply =
				previous?.type === "message" && previous.message.role === "assistant" && previous.turnId === entry.turnId
					? previous.message
					: undefined;
			const detail = reply && assistantFailure(reply);
			add(kind === "error" && detail ? detail : kind);
			if (reply && detail) {
				addReply(reply);
				i--;
			}
		} else if (entry.type === "message") {
			const { message } = entry;
			if (message.role === "assistant") {
				const reason = assistantFailure(message);
				if (reason) add(reason);
				addReply(message);
			} else if (message.role === "toolResult" && message.isError) add("tool", message.toolName);
		}
		if (items.length === 64 && i > 0) {
			truncated = true;
			break;
		}
	}
	return { items: items.reverse(), truncated };
}

export async function readProcessingRecord(
	sessions: readonly ProcessingSession[],
	read: (path: string) => Promise<readonly HistoryEntry[]>,
	id?: string,
): Promise<RemoteResponsePayloads["knowledge.records"]> {
	const visible = sessions
		.filter((row) => row.access.readHistory)
		.sort((a, b) => b.modifiedAt - a.modifiedAt || a.path.localeCompare(b.path));
	if (!visible.length && !id) return { record: null };
	const index = id ? visible.findIndex((row) => keyForPath(row.path) === id) : 0;
	const row = visible[index];
	if (!row) throw new RemoteOperationError("not_found", "Processing record is no longer available");
	const history = await read(row.path);
	return {
		record: {
			id: keyForPath(row.path),
			updatedAt: Math.trunc(row.modifiedAt),
			...(index > 0 ? { newerId: keyForPath(visible[index - 1].path) } : {}),
			...(index + 1 < visible.length ? { olderId: keyForPath(visible[index + 1].path) } : {}),
			...recordItems(history),
		},
	};
}

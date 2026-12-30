import { randomUUID } from "node:crypto";
import type {
	RemoteMessageVersion,
	RemoteMessageVersionChange,
	RemoteResponsePayloads,
} from "@astravia/remote-control";
import { sha256Hex } from "@astravia/remote-control";
import type { HistoryEntry, PromptRequest, RuntimeTurnPromptOutcome, SessionEvent } from "@astravia/runtime-core";
import { RemoteOperationError } from "./remote-error-mapping.js";
import { sessionSnippet, textOf } from "./remote-transcript.js";

export interface RemoteHistoryRuntime {
	getFullHistory(sessionId: string): HistoryEntry[];
	subscribe(sessionId: string, handler: (event: SessionEvent) => void): () => void;
	navigateForEdit(sessionId: string, entryId: string): Promise<{ cancelled: boolean }>;
	switchBranch(sessionId: string, entryId: string): Promise<{ leafId: string }>;
	deleteMessage(sessionId: string, entryId: string): Promise<{ leafId: string | null }>;
	forkSession(sessionId: string, entryId: string): Promise<{ path: string }>;
}

const MAX_TEXT = 100_000;
const PAGE_BYTES = 256_000;

interface VersionEntry {
	message: RemoteMessageVersion;
	siblings: readonly string[];
}

export function messageVersions(history: readonly HistoryEntry[]) {
	const entries: VersionEntry[] = [];
	const revision: unknown[] = [];
	let structured = false;
	let leaf: string | undefined;
	for (const entry of history) {
		if ("entryId" in entry && entry.entryId) {
			leaf = entry.entryId;
			revision.push(leaf);
		}
		if (entry.type === "prompt_ref_marker" || entry.type === "prompt_attachments_marker") structured = true;
		if (entry.type !== "message" || entry.message.role !== "user") continue;
		const {
			entryId,
			message: { content },
			branch,
		} = entry;
		const plain = !structured && (typeof content === "string" || content.every((part) => part.type === "text"));
		structured = false;
		if (!entryId) continue;
		const text = textOf(content);
		const canEdit =
			plain && !!text.trim() && text.length <= MAX_TEXT && Buffer.byteLength(JSON.stringify(text)) <= PAGE_BYTES / 2;
		const siblings = branch?.siblings ?? [entryId];
		revision.push([siblings, canEdit, text]);
		entries.push({
			message: {
				entryId,
				text: canEdit ? text : sessionSnippet(text),
				canEdit,
				index: branch?.index ?? 0,
				count: siblings.length,
			},
			siblings,
		});
	}
	return { version: sha256Hex(JSON.stringify(revision)), entries: entries.reverse(), leaf };
}

export function versionPage(
	{ version, entries }: ReturnType<typeof messageVersions>,
	payload: Record<string, unknown>,
): RemoteResponsePayloads["session.versions"] {
	let start = 0;
	if (payload.before !== undefined || payload.version !== undefined) {
		if (typeof payload.before !== "string" || typeof payload.version !== "string") {
			throw new RemoteOperationError("invalid_frame", "Invalid message cursor");
		}
		start = entries.findIndex((entry) => entry.message.entryId === payload.before) + 1;
		if (start === 0 || payload.version !== version) return { status: "conflict" };
	}
	const messages: RemoteMessageVersion[] = [];
	let bytes = 0;
	for (let i = start; i < entries.length && messages.length < 20; i++) {
		const { message } = entries[i]!;
		bytes += Buffer.byteLength(JSON.stringify(message));
		if (bytes > PAGE_BYTES) break;
		messages.push(message);
	}
	return { status: "ready", version, messages, hasMore: start + messages.length < entries.length };
}

export function versionChange(payload: Record<string, unknown>): RemoteMessageVersionChange {
	const { version, entryId, action, text } = payload;
	if (typeof version === "string" && version && typeof entryId === "string" && entryId) {
		if (action === "edit" && typeof text === "string" && text.trim() && text.length <= MAX_TEXT) {
			return { version, entryId, action, text };
		}
		if (
			(action === "previous" || action === "next" || action === "fork" || action === "delete") &&
			text === undefined
		) {
			return { version, entryId, action };
		}
	}
	throw new RemoteOperationError("invalid_frame", "Invalid message change");
}

/** Wait for the durable user entry, not the (potentially very long) response from the model. */
export async function editAsBranch(
	runtime: RemoteHistoryRuntime,
	sessionId: string,
	entryId: string,
	originalLeaf: string,
	prompt: PromptRequest,
	send: (prompt: PromptRequest) => Promise<RuntimeTurnPromptOutcome>,
	onTurnError: (error: unknown) => void,
): Promise<boolean> {
	const result = await runtime.navigateForEdit(sessionId, entryId);
	if (result.cancelled) return false;
	const rewound = messageVersions(runtime.getFullHistory(sessionId)).version;
	const messageId = randomUUID();
	let committed = false;
	let unsubscribe: () => void;
	const appended = new Promise<boolean>((resolve) => {
		unsubscribe = runtime.subscribe(sessionId, (event) => {
			if (
				event.type === "conversation.message.appended" &&
				event.message.role === "user" &&
				event.messageId === messageId
			) {
				committed = true;
				resolve(true);
			}
		});
	});
	try {
		const turn = send({ ...prompt, messageId }).then(
			(outcome) => outcome.status === "completed",
			(error) => {
				onTurnError(error);
				return false;
			},
		);
		committed = await Promise.race([appended, turn]);
		return committed;
	} finally {
		unsubscribe!();
		// An admission rejection must not strand the user on the parent or undo another writer.
		if (!committed && messageVersions(runtime.getFullHistory(sessionId)).version === rewound) {
			await runtime.switchBranch(sessionId, originalLeaf);
		}
	}
}

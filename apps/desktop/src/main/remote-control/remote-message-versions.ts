import { randomUUID } from "node:crypto";
import type {
	RemoteMessageVersion,
	RemoteMessageVersionChange,
	RemoteResponsePayloads,
} from "@astravia/remote-control";
import { sha256Hex } from "@astravia/remote-control";
import type { HistoryEntry, PromptRequest, RuntimeTurnPromptOutcome, SessionEvent } from "@astravia/runtime-core";
import { type ConversationDocument, selectConversationDocumentEntries } from "@astravia/runtime-core/conversation";
import { ATTACHMENT_ONLY_PROMPT_TEXT } from "../../renderer/shared/conversation/attachment-only-text.js";
import { RemoteOperationError } from "./remote-error-mapping.js";
import { sessionSnippet, textOf } from "./remote-transcript.js";
import { historyUserPrompt, presentUserPrompt } from "./remote-user-turn.js";

export interface RemoteHistoryRuntime {
	getFullHistory(sessionId: string): HistoryEntry[];
	readSessionDocument(sessionId: string): ConversationDocument;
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
	original: PromptRequest;
}

export function messageVersions(history: readonly HistoryEntry[]) {
	const entries: VersionEntry[] = [];
	const revision: unknown[] = [];
	let leaf: string | undefined;
	for (const [position, entry] of history.entries()) {
		if ("entryId" in entry && entry.entryId) {
			leaf = entry.entryId;
			revision.push(leaf);
		}
		if (entry.type !== "message" || entry.message.role !== "user" || !entry.entryId) continue;
		const { entryId, branch } = entry;
		const original = historyUserPrompt(history, position, entry.message, textOf(entry.message.content));
		const {
			display: { text, materials },
			complete,
		} = presentUserPrompt(original);
		const rich = !complete || materials.length > 0;
		const fits = text.length <= MAX_TEXT && Buffer.byteLength(JSON.stringify([text, materials])) <= PAGE_BYTES / 2;
		const canEdit = !rich && !!text.trim() && fits;
		const canKeep = rich && complete && fits;
		const siblings = branch?.siblings ?? [entryId];
		// Cover the original references too: two different files can have the same visible name.
		revision.push([siblings, canEdit, rich ? sha256Hex(JSON.stringify(original)) : text]);
		entries.push({
			original,
			message: {
				entryId,
				text: canEdit || canKeep ? text : sessionSnippet(text),
				...(canEdit || canKeep ? { materials } : {}),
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
		if (action === "editWithMaterials" && typeof text === "string" && text.length <= MAX_TEXT) {
			const { keep, attachments } = payload;
			if (
				!Array.isArray(keep) ||
				keep.length > 100 ||
				new Set(keep).size !== keep.length ||
				!keep.every((i: unknown) => typeof i === "number" && Number.isInteger(i) && i >= 0) ||
				(attachments !== undefined &&
					(!Array.isArray(attachments) ||
						attachments.length > 6 ||
						new Set(attachments).size !== attachments.length ||
						!attachments.every((id: unknown) => typeof id === "string" && id.length > 0 && id.length <= 256)))
			) {
				throw new RemoteOperationError("invalid_frame", "Invalid message materials");
			}
			if (!text.trim() && !keep.length && !attachments?.length) {
				throw new RemoteOperationError("invalid_frame", "Empty message");
			}
			return { version, entryId, action, text, keep, attachments };
		}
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

/** The indices refer only to the version-checked turn, never to phone-provided paths. */
export function revisedPrompt(
	{ message, original }: VersionEntry,
	change: Extract<RemoteMessageVersionChange, { action: "editWithMaterials" }>,
	takeUploads: (ids?: readonly string[]) => NonNullable<PromptRequest["attachments"]>,
): PromptRequest {
	const count = message.materials?.length;
	if (
		count === undefined ||
		(count === 0 && !change.attachments?.length) ||
		change.keep.some((index) => index >= count)
	)
		throw new RemoteOperationError("invalid_frame", "Unknown message material");
	const keep = new Set(change.keep);
	let index = 0;
	const attachments = (original.attachments ?? []).filter(() => keep.has(index++));
	const images = (original.images ?? []).filter(() => keep.has(index++));
	attachments.push(...takeUploads(change.attachments));
	return {
		text: change.text.trim() ? change.text : ATTACHMENT_ONLY_PROMPT_TEXT,
		...(attachments.length ? { attachments } : {}),
		...(images.length ? { images } : {}),
		...(original.promptRef && keep.has(index) ? { promptRef: original.promptRef } : {}),
	};
}

// navigateForEdit rewinds to the supplied entry's parent. Rewind before the material records
// so removed files and skill instructions cannot remain in the model's context on the new branch.
function editAnchor(runtime: RemoteHistoryRuntime, sessionId: string, { message, original }: VersionEntry): string {
	if (!original.attachments?.length && !original.promptRef) return message.entryId;
	const branch = selectConversationDocumentEntries(runtime.readSessionDocument(sessionId), message.entryId);
	let anchor = message.entryId;
	for (let i = branch.length - 2; i >= 0; i--) {
		const entry = branch[i]!;
		if (
			entry.type !== "custom_message" ||
			![
				"prompt_attachment_context",
				"prompt_attachment_reference",
				"prompt_resource_reference",
				"skill_expansion",
			].includes(entry.customType)
		)
			break;
		anchor = entry.id;
	}
	return anchor;
}

/** Wait for the durable user entry, not the (potentially very long) response from the model. */
export async function editAsBranch(
	runtime: RemoteHistoryRuntime,
	sessionId: string,
	target: VersionEntry,
	originalLeaf: string,
	prompt: PromptRequest,
	send: (prompt: PromptRequest) => Promise<RuntimeTurnPromptOutcome>,
	onTurnError: (error: unknown) => void,
): Promise<boolean> {
	const result = await runtime.navigateForEdit(sessionId, editAnchor(runtime, sessionId, target));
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

import { randomUUID } from "node:crypto";
import { win32 } from "node:path";
import { isDeepStrictEqual } from "node:util";
import type { RemoteResponsePayloads } from "@astravia/remote-control";
import type { PromptRequest, RuntimeRecalledQueuedMessage } from "@astravia/runtime-core";
import { userAuthoredText } from "../../renderer/shared/conversation/attachment-only-text.js";
import { mapInputAttachmentPaths } from "../../renderer/shared/lib/input-tokens/parse.js";
import { RemoteOperationError } from "./remote-error-mapping.js";
import type { RemoteQueueRuntime } from "./remote-session-queue.js";

interface Scope {
	readonly deviceId: string;
	readonly sessionKey: string;
}

interface Draft extends Scope {
	readonly original: RuntimeRecalledQueuedMessage;
	readonly text: string;
	state: "preview" | "ready" | "sending";
	expiry: ReturnType<typeof setTimeout>;
}

const LIFETIME = 30 * 60_000;
const MAX_DRAFTS = 32;

/** Desktop inline file tokens contain absolute paths, including Windows paths on other hosts. */
export function queueDisplayText(text: string): string {
	return text.includes("@") ? mapInputAttachmentPaths(text, (path) => win32.basename(path)) : text;
}

/** Owned by the desktop access service so a transient disconnect does not invalidate a recovered draft. */
export class RemoteQueueDrafts {
	private readonly drafts = new Map<string, Draft>();

	private drop(id: string): void {
		const entry = this.drafts.get(id);
		if (entry) clearTimeout(entry.expiry);
		this.drafts.delete(id);
	}

	forgetSession(key: string): void {
		for (const [id, entry] of this.drafts) if (entry.sessionKey === key) this.drop(id);
	}

	offer(
		scope: Scope,
		itemId: string,
		original: RuntimeRecalledQueuedMessage | null,
	): RemoteResponsePayloads["session.queue.draft"] {
		const unsupported = { itemId, desktopOnly: true } as const;
		if (!original || original.id !== itemId || !original.text.trim() || original.text.length > 100_000)
			return unsupported;
		const files = (original.attachments ?? []).map(({ kind, path }) => ({ kind, name: win32.basename(path) }));
		const imageCount = original.images?.length ?? 0;
		const contextCount = original.context?.length ?? 0;
		const resourceCount = original.promptRef ? 1 : (original.promptRefs?.length ?? 0);
		const count = files.length + imageCount + contextCount + resourceCount;
		if (!count || count > 100 || files.some(({ name }) => !name || name.length > 256)) return unsupported;
		for (const [id, entry] of this.drafts) {
			if (entry.state === "preview" && entry.deviceId === scope.deviceId && entry.sessionKey === scope.sessionKey)
				this.drop(id);
		}
		if (this.drafts.size >= MAX_DRAFTS) throw new RemoteOperationError("busy", "Too many pending drafts", true);
		const id = randomUUID();
		const text = queueDisplayText(userAuthoredText(original.text));
		this.drafts.set(id, {
			deviceId: scope.deviceId,
			sessionKey: scope.sessionKey,
			original,
			text,
			state: "preview",
			expiry: setTimeout(() => this.drop(id), LIFETIME).unref(),
		});
		return { itemId, text, materials: { id, files, imageCount, contextCount, resourceCount } };
	}

	private get(scope: Scope, id: string): Draft {
		const draft = this.drafts.get(id);
		if (!draft || draft.deviceId !== scope.deviceId || draft.sessionKey !== scope.sessionKey)
			throw new RemoteOperationError("not_found", "Draft unavailable");
		return draft;
	}

	take(
		scope: Scope,
		draftId: string,
		itemId: string,
		runtime: Pick<RemoteQueueRuntime, "peekQueuedMessage" | "removeQueuedMessage">,
		sessionId: string,
	): void {
		const draft = this.get(scope, draftId);
		// The comparison and removal must stay synchronous. A consumed or edited item cannot be withdrawn.
		if (
			draft.state !== "preview" ||
			draft.original.id !== itemId ||
			!isDeepStrictEqual(runtime.peekQueuedMessage(sessionId, itemId), draft.original) ||
			!runtime.removeQueuedMessage(sessionId, itemId)
		) {
			throw new RemoteOperationError("busy", "Queued message changed", true);
		}
		draft.state = "ready";
		draft.expiry.refresh();
	}

	async send(
		scope: Scope,
		draftId: string,
		text: string,
		submit: (prompt: PromptRequest) => Promise<RemoteResponsePayloads["session.prompt"]>,
	): Promise<RemoteResponsePayloads["session.prompt"]> {
		const draft = this.get(scope, draftId);
		if (draft.state !== "ready") throw new RemoteOperationError("not_found", "Draft unavailable");
		draft.state = "sending";
		const { attachments, images, context, promptRef, promptRefs } = draft.original;
		try {
			const receipt = await submit({
				text: text.trim() === draft.text.trim() ? draft.original.text : text,
				...(attachments ? { attachments } : {}),
				...(images ? { images } : {}),
				...(context ? { context } : {}),
				...(promptRef ? { promptRef } : {}),
				...(promptRefs ? { promptRefs } : {}),
			});
			this.drop(draftId);
			return receipt;
		} catch (error) {
			draft.state = "ready";
			throw error;
		}
	}
}

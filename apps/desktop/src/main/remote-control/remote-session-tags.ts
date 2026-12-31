import { createHash } from "node:crypto";
import type { RemoteSessionTags } from "@astravia/remote-control";
import { type ConversationTagsSnapshot, normalizeTagColor, normalizeTagName } from "../../shared/conversation-tags.js";
import {
	addConversationTag,
	assignConversationTag,
	listConversationTags,
	removeConversationTag,
	renameConversationTag,
} from "../conversations/conversation-tags-store.js";
import { RemoteOperationError } from "./remote-error-mapping.js";

function present(snapshot: ConversationTagsSnapshot, path?: string): RemoteSessionTags {
	const assigned = new Set(path ? snapshot.assignments[path] : []);
	const tags = snapshot.tags.map(({ id, name, color }) => ({ id, name, color, assigned: assigned.has(id) }));
	const version = createHash("sha256")
		.update(JSON.stringify([path, snapshot]))
		.digest("hex");
	return { tags, version };
}

function tagFields(payload: Record<string, unknown>) {
	const name = normalizeTagName(payload.name);
	const color = normalizeTagColor(payload.color);
	if (!name || typeof payload.name !== "string" || name !== payload.name.trim() || !color)
		throw new RemoteOperationError("invalid_frame", "Invalid tag");
	return { name, color };
}

/** Only the desktop resolves session paths. A phone sees one session's checkmarks at a time. */
export class RemoteSessionTagStore {
	constructor(private readonly file?: string) {}

	taggedPaths(id: string): Set<string> {
		const snapshot = listConversationTags(this.file);
		if (!snapshot.tags.some((tag) => tag.id === id)) throw new RemoteOperationError("not_found", "Unknown tag");
		return new Set(Object.keys(snapshot.assignments).filter((path) => snapshot.assignments[path].includes(id)));
	}

	request(payload: Record<string, unknown>, path?: string): RemoteSessionTags {
		const { action, id, assigned, version } = payload;
		const current = present(listConversationTags(this.file), path);
		if (action === "list") return current;
		if (typeof version !== "string" || !version)
			throw new RemoteOperationError("invalid_frame", "Missing tag version");
		if (version !== current.version)
			throw new RemoteOperationError("busy", "Tags changed, reload before editing", true);
		if (action === "create") {
			return present(addConversationTag({ ...tagFields(payload), sessionPath: path }, this.file), path);
		}
		if (typeof id !== "string" || !current.tags.some((tag) => tag.id === id))
			throw new RemoteOperationError("invalid_frame", "Invalid tag ID");
		if (action === "update") return present(renameConversationTag({ id, ...tagFields(payload) }, this.file), path);
		if (action === "delete") return present(removeConversationTag(id, this.file), path);
		if (action === "assign" && path && typeof assigned === "boolean")
			return present(assignConversationTag({ sessionPath: path, tagId: id, assigned }, this.file), path);
		throw new RemoteOperationError("invalid_frame", "Invalid tag operation");
	}
}

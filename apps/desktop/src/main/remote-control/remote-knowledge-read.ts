import { open, stat } from "node:fs/promises";
import type { RemoteResponsePayloads } from "@astravia/remote-control";
import { REMOTE_FILE_CHUNK_BYTES, REMOTE_MAX_FILE_BYTES } from "@astravia/remote-control";
import { RemoteOperationError } from "./remote-error-mapping.js";

export interface KnowledgeRange {
	readonly offset: number;
	readonly length: number;
	readonly modifiedAt?: number;
}

export function knowledgeRange(payload: Record<string, unknown>): KnowledgeRange | undefined {
	const { offset, length = REMOTE_FILE_CHUNK_BYTES, modifiedAt } = payload;
	if (offset === undefined) return;
	if (
		typeof offset !== "number" ||
		!Number.isSafeInteger(offset) ||
		offset < 0 ||
		typeof length !== "number" ||
		!Number.isSafeInteger(length) ||
		length < 1 ||
		((offset > 0 || modifiedAt !== undefined) && (typeof modifiedAt !== "number" || !Number.isFinite(modifiedAt)))
	) {
		throw new RemoteOperationError("invalid_frame", "Invalid knowledge file range");
	}
	return {
		offset,
		length: Math.min(REMOTE_FILE_CHUNK_BYTES, length),
		...(typeof modifiedAt === "number" ? { modifiedAt } : {}),
	};
}

/** The caller resolves and authorizes the knowledge base path before every range read. */
export async function readKnowledgeContent(
	path: string,
	file: { name: string; mimeType: string; isWiki: boolean },
	range?: KnowledgeRange,
): Promise<RemoteResponsePayloads["knowledge.read"]> {
	if (!(await stat(path)).isFile()) throw new RemoteOperationError("invalid_frame", "Expected a regular file");
	const input = await open(path, "r");
	try {
		const info = await input.stat();
		if (!info.isFile()) throw new RemoteOperationError("invalid_frame", "Path is a directory");
		if (info.size > (range ? REMOTE_MAX_FILE_BYTES : REMOTE_FILE_CHUNK_BYTES)) {
			throw new RemoteOperationError("too_large", "Knowledge file exceeds phone preview limit");
		}
		const offset = range?.offset ?? 0;
		const modifiedAt = Math.trunc(info.mtimeMs);
		if (offset > info.size || (range?.modifiedAt !== undefined && range.modifiedAt !== modifiedAt)) {
			throw new RemoteOperationError("file_changed", "Knowledge file changed during preview", true);
		}
		const bytes = Buffer.alloc(Math.min(info.size - offset, range?.length ?? info.size));
		const { bytesRead } = await input.read(bytes, 0, bytes.length, offset);
		const after = await input.stat();
		if (bytesRead !== bytes.length || after.mtimeMs !== info.mtimeMs || after.size !== info.size) {
			throw new RemoteOperationError("file_changed", "Knowledge file changed during preview", true);
		}
		const data = bytes.toString("base64");
		return range
			? { ...file, data, offset, totalSize: info.size, modifiedAt }
			: { ...file, dataBase64: data, size: info.size };
	} finally {
		await input.close();
	}
}

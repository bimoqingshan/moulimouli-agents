import type { Stats } from "node:fs";
import { basename, join, sep } from "node:path";
import type { RemoteFileReference, RemoteResponsePayloads } from "@astravia/remote-control";
import { sha256Hex } from "@astravia/remote-control";
import type { PromptAttachmentRef } from "@astravia/runtime-core";
import { isImagePath } from "../../renderer/shared/lib/input-tokens/paths.js";
import { listFilesystemFilesRecursive, MAX_RECURSIVE_FILES } from "../filesystem/filesystem-service.js";
import { RemoteOperationError } from "./remote-error-mapping.js";
import { localProjectRoot, selectableLocalPath } from "./remote-local-project.js";
import { inspectRemoteProjectFile } from "./remote-project-paths.js";

// Identity follows the selected item across content edits, never a namesake in another checkout.
function entryId(root: string, path: string, info: Stats): string {
	return sha256Hex(JSON.stringify([root, path, info.dev, info.ino, info.birthtimeMs]));
}

function rank(path: string, query: string): number {
	const name = basename(path).toLowerCase();
	return name === query ? 0 : name.startsWith(query) ? 1 : name.includes(query) ? 2 : 3;
}

async function search(cwd: string, input: unknown): Promise<RemoteResponsePayloads["file.references"]> {
	if (typeof input !== "string" || input.length > 200)
		throw new RemoteOperationError("invalid_frame", "Invalid file query");
	const root = await localProjectRoot(cwd);
	const query = input.trim().toLowerCase();
	const files = await listFilesystemFilesRecursive(cwd, { includeDirectories: true });
	const directoryCount = files.filter((entry) => entry.isDirectory).length;
	const limited = directoryCount >= MAX_RECURSIVE_FILES || files.length - directoryCount >= MAX_RECURSIVE_FILES;
	const candidates = files.flatMap((entry) => {
		const path = entry.relPath.split(sep).join("/");
		if (!selectableLocalPath(path) || !path.toLowerCase().includes(query)) return [];
		return [{ path, isDirectory: entry.isDirectory === true, rank: rank(path, query) }];
	});
	candidates.sort((a, b) => a.rank - b.rank || a.path.length - b.path.length || a.path.localeCompare(b.path));
	const entries: RemoteFileReference[] = [];
	let bytes = 0;
	for (const { path, isDirectory } of candidates) {
		try {
			const info = await inspectRemoteProjectFile(root, path, isDirectory ? "directory" : "file");
			if (!info) continue;
			const ref = { id: entryId(root, path, info), path, isDirectory };
			bytes += Buffer.byteLength(JSON.stringify(ref));
			if (entries.length === 50 || bytes > 160 * 1024) return { entries, hasMore: true };
			entries.push(ref);
		} catch (error) {
			// The shared desktop index can contain links or items outside the phone's read scope.
			if (!(error instanceof RemoteOperationError && error.code === "forbidden")) throw error;
		}
	}
	return { entries, hasMore: limited };
}

async function resolve(cwd: string, input: unknown): Promise<PromptAttachmentRef[]> {
	const invalid = () => new RemoteOperationError("invalid_frame", "Invalid file references");
	if (!Array.isArray(input) || input.length === 0 || input.length > 6) throw invalid();
	const root = await localProjectRoot(cwd);
	const seen = new Set<string>();
	const result: PromptAttachmentRef[] = [];
	for (const item of input as unknown[]) {
		if (!item || typeof item !== "object") throw invalid();
		const { id, path, isDirectory } = item as Record<string, unknown>;
		if (
			typeof id !== "string" ||
			typeof path !== "string" ||
			!selectableLocalPath(path) ||
			typeof isDirectory !== "boolean" ||
			seen.has(path)
		)
			throw invalid();
		seen.add(path);
		const info = await inspectRemoteProjectFile(root, path, isDirectory ? "directory" : "file");
		if (!info || entryId(root, path, info) !== id)
			throw new RemoteOperationError("file_changed", "Choose the project file again");
		result.push({ kind: isDirectory ? "directory" : isImagePath(path) ? "image" : "file", path: join(cwd, path) });
	}
	return result;
}

export const remoteFileReferences = { search, resolve };

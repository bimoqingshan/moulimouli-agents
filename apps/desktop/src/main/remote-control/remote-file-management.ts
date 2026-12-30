import type { Stats } from "node:fs";
import { lstat, readdir, realpath } from "node:fs/promises";
import { join, posix, relative, sep } from "node:path";
import { type RemoteFileManagementRequest, type RemoteFileManagementResult, sha256Hex } from "@astravia/remote-control";
import {
	FILE_EXPLORER_ENTRY_EXISTS_ERROR,
	getFileExplorerEntryNameIssue,
} from "../../preload/file-explorer-entry-name.js";
import { copyThroughStaging } from "../filesystem/file-transfer-service.js";
import {
	createFilesystemEntry,
	isFilesystemProjectRoot,
	renameFilesystemPath,
} from "../filesystem/filesystem-service.js";
import { RemoteOperationError } from "./remote-error-mapping.js";
import { localProjectRoot, selectableLocalPath } from "./remote-local-project.js";
import { inspectRemoteProjectFile, isRestrictedProjectPath } from "./remote-project-paths.js";

// Bound a single mobile request without creating a long-running transfer job.
const MAX_ITEMS = 512;
const MAX_COPY_BYTES = 64 * 1024 * 1024;

function invalid(): never {
	throw new RemoteOperationError("invalid_frame", "Invalid file operation");
}

function restricted(): never {
	throw new RemoteOperationError("forbidden", "This entry cannot be managed from the phone");
}

function changed(): never {
	throw new RemoteOperationError("file_changed", "File selection changed");
}

function directoryName(input: unknown): string {
	if (typeof input !== "string" || (input !== "" && !selectableLocalPath(input))) invalid();
	return input;
}

function entryName(input: unknown): string {
	if (
		typeof input !== "string" ||
		Buffer.byteLength(input) > 255 ||
		!selectableLocalPath(input) ||
		getFileExplorerEntryNameIssue(input, { windows: process.platform === "win32" })
	)
		invalid();
	return input;
}

function parseOperation(input: Record<string, unknown>): RemoteFileManagementRequest {
	const { action, path, isDirectory, size, modifiedAt, version, confirmed } = input;
	if (action === "createFile" || action === "createFolder")
		return { action, directory: directoryName(input.directory), name: entryName(input.name) };
	if (typeof path !== "string" || !selectableLocalPath(path) || typeof isDirectory !== "boolean") invalid();
	if (action === "inspect") {
		if (
			typeof size !== "number" ||
			!Number.isSafeInteger(size) ||
			size < 0 ||
			typeof modifiedAt !== "number" ||
			!Number.isFinite(modifiedAt)
		)
			invalid();
		return { action, path, isDirectory, size, modifiedAt };
	}
	if (typeof version !== "string" || !/^[a-f0-9]{64}$/.test(version)) invalid();
	const selection = { path, isDirectory, version };
	switch (action) {
		case "rename":
			return { ...selection, action, name: entryName(input.name) };
		case "move":
			return { ...selection, action, directory: directoryName(input.directory) };
		case "copy":
			return { ...selection, action, directory: directoryName(input.directory), name: entryName(input.name) };
		case "trash":
			if (confirmed !== true) invalid();
			return { ...selection, action, confirmed };
		default:
			return invalid();
	}
}

type Selection = Extract<RemoteFileManagementRequest, { readonly path: string }>;

/** A folder operation covers everything under it, even what the listing would hide. */
async function inspectTree(cwd: string, root: string, request: Selection) {
	const facts: unknown[] = [];
	let bytes = 0;
	const visit = async (path: string, directory: boolean): Promise<Stats> => {
		if (facts.length >= MAX_ITEMS) throw new RemoteOperationError("too_large", "Too many files");
		if (!selectableLocalPath(path) || (directory && isFilesystemProjectRoot(join(cwd, path)))) restricted();
		const info = await inspectRemoteProjectFile(root, path, directory ? "directory" : "file");
		if (!info) changed();
		facts.push([path, directory, info.dev, info.ino, info.birthtimeMs, info.ctimeMs, info.mtimeMs, info.size]);
		if (directory) {
			const children = await readdir(join(root, path), { withFileTypes: true });
			if (children.length + facts.length > MAX_ITEMS) throw new RemoteOperationError("too_large", "Too many files");
			children.sort((a, b) => (a.name < b.name ? -1 : a.name > b.name ? 1 : 0));
			for (const child of children) {
				if (!child.isDirectory() && !child.isFile()) restricted();
				await visit(`${path}/${child.name}`, child.isDirectory());
			}
		} else bytes += info.size;
		return info;
	};
	const info = await visit(request.path, request.isDirectory);
	if (
		request.action === "inspect" &&
		(request.size !== (request.isDirectory ? 0 : info.size) || request.modifiedAt !== info.mtimeMs)
	)
		changed();
	const version = sha256Hex(JSON.stringify([root, facts]));
	if (request.action !== "inspect" && request.version !== version) changed();
	return { status: "ready" as const, version, count: facts.length, bytes };
}

async function destination(root: string, directory: string, name: string) {
	if (directory && !(await inspectRemoteProjectFile(root, directory, "directory"))) changed();
	const path = posix.join(directory, name);
	if (!selectableLocalPath(path) || isRestrictedProjectPath(join(root, path))) restricted();
	try {
		await lstat(join(root, path));
		throw new Error(FILE_EXPLORER_ENTRY_EXISTS_ERROR);
	} catch (error) {
		if ((error as NodeJS.ErrnoException).code !== "ENOENT") throw error;
	}
	return path;
}

/** Mobile never requests replacement, recursive deletion or an arbitrary absolute path. */
export class RemoteFileManagement {
	private writing = false;
	constructor(private readonly trash: (target: string) => Promise<void>) {}

	async run(
		cwd: string,
		input: Record<string, unknown>,
		beforeCommit: () => void,
	): Promise<RemoteFileManagementResult> {
		const request = parseOperation(input);
		if (this.writing) return { status: "busy" };
		const writing = request.action !== "inspect";
		if (writing) this.writing = true;
		try {
			beforeCommit();
			const root = await localProjectRoot(cwd);
			if (!("path" in request)) {
				const path = await destination(root, request.directory, request.name);
				beforeCommit();
				await createFilesystemEntry(
					join(cwd, request.directory),
					request.name,
					request.action === "createFile" ? "file" : "directory",
				);
				return { status: "changed", path };
			}
			const snapshot = await inspectTree(cwd, root, request);
			if (request.action === "inspect") return snapshot;
			const source = join(cwd, request.path);
			if (request.action === "trash") {
				beforeCommit();
				await this.trash(source);
				return { status: "changed", path: request.path };
			}
			const parent = posix.dirname(request.path);
			const directory = request.action === "rename" ? (parent === "." ? "" : parent) : request.directory;
			const name = request.action === "move" ? posix.basename(request.path) : request.name;
			const path = await destination(root, directory, name);
			const target = join(cwd, path);
			if (request.isDirectory) {
				const rel = relative(await realpath(source), await realpath(join(root, directory)));
				if (!rel || !(rel === ".." || rel.startsWith(`..${sep}`))) return { status: "unsupported" };
			}
			beforeCommit();
			if (request.action === "copy") {
				if (snapshot.bytes > MAX_COPY_BYTES) return { status: "tooLarge" };
				await copyThroughStaging(source, target, request.isDirectory, false, async () => {
					if ((await localProjectRoot(cwd)) !== root) changed();
					await inspectTree(cwd, root, request);
					await destination(root, directory, name);
					beforeCommit();
				});
			} else {
				await renameFilesystemPath(source, target, beforeCommit);
			}
			return { status: "changed", path };
		} catch (error) {
			if (error instanceof RemoteOperationError) {
				if (error.code === "file_changed") return { status: "conflict" };
				if (error.code === "too_large") return { status: "tooLarge" };
				throw error;
			}
			if (error instanceof Error && error.message === FILE_EXPLORER_ENTRY_EXISTS_ERROR) return { status: "exists" };
			const code = (error as NodeJS.ErrnoException)?.code;
			if (code === "ENOENT" || code === "ENOTDIR") return { status: "conflict" };
			if (code === "EXDEV") return { status: "unsupported" };
			throw new RemoteOperationError("internal_error", "The computer could not complete this file operation");
		} finally {
			if (writing) this.writing = false;
		}
	}
}

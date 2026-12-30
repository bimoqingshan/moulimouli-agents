import { randomUUID } from "node:crypto";
import { constants } from "node:fs";
import { access, open, realpath, rename, unlink } from "node:fs/promises";
import { dirname, isAbsolute, join, resolve } from "node:path";
import type { RemoteFileEdit } from "@astravia/remote-control";
import { isSshProjectUri } from "@astravia/ssh-transport/project-uri";
import { encodeEditableText, getFileRevision, serializeLocalTextSave } from "../filesystem/editable-text.js";
import { decodeProbableText, isProbablyTextContent } from "../filesystem/text-content.js";
import { RemoteOperationError } from "./remote-error-mapping.js";
import { inspectRemoteProjectFile, isRestrictedProjectPath, isVisibleProjectPath } from "./remote-project-paths.js";

const MAX_TEXT_BYTES = 128 * 1024;
// Leave room for the path, envelope and base64 expansion on a 256 KiB data channel.
const MAX_ESCAPED_BYTES = 160 * 1024;
const BOM_BYTES = 3;

function forbidden(): RemoteOperationError {
	return new RemoteOperationError("forbidden", "This file cannot be edited from the phone");
}

function changed(): RemoteOperationError {
	return new RemoteOperationError("file_changed", "The original file has changed");
}

function tooLarge(): RemoteOperationError {
	return new RemoteOperationError("too_large", "This file is too large for editing on the phone");
}

function checkSize(text: string): void {
	if (Buffer.byteLength(text) > MAX_TEXT_BYTES || Buffer.byteLength(JSON.stringify(text)) > MAX_ESCAPED_BYTES)
		throw tooLarge();
}

interface Snapshot extends RemoteFileEdit {
	readonly target: string;
	readonly mode: number;
	readonly encoding: "utf8" | "utf8-bom";
}

function parseTarget(cwd: string, name: string): string {
	// Unlike chat links, these are exact project-relative names, never URLs or escaped paths.
	if (isSshProjectUri(cwd) || !isAbsolute(cwd) || !isVisibleProjectPath(name)) throw forbidden();
	const target = resolve(cwd, name);
	if (isRestrictedProjectPath(target)) throw forbidden();
	return target;
}

/** Same revisions and encodings as the desktop editor, without force-save, create, or link traversal. */
export class RemoteFileEditor {
	constructor(private readonly authorize: (target: string) => Promise<void>) {}

	async edit(cwd: string, request: { path: unknown }): Promise<RemoteFileEdit> {
		if (typeof request.path !== "string") throw new RemoteOperationError("invalid_frame", "Missing file path");
		const { text, version } = await this.snapshot(cwd, request.path);
		return { text, version };
	}

	async save(
		cwd: string,
		request: { path: unknown; version: unknown; text: unknown },
		beforeCommit?: () => void,
	): Promise<{ version: string }> {
		const { path, version, text } = request;
		if (
			typeof path !== "string" ||
			typeof version !== "string" ||
			!/^[a-f0-9]{64}$/.test(version) ||
			typeof text !== "string" ||
			!isProbablyTextContent(text) ||
			Buffer.from(text).toString("utf8") !== text
		) {
			throw new RemoteOperationError("invalid_frame", "Invalid text edit");
		}
		checkSize(text);
		const original = await this.snapshot(cwd, path, version);
		const { target, mode, encoding } = original;
		const bytes = encodeEditableText(text, encoding);
		try {
			const temp = join(dirname(target), `.${randomUUID()}.tmp`);
			const file = await open(temp, "wx", 0o600);
			let committed = false;
			try {
				try {
					await file.writeFile(bytes);
					await file.chmod(mode);
					await file.sync();
				} finally {
					await file.close();
				}
				// A save can race a desktop edit while the temporary file is being flushed.
				await serializeLocalTextSave(target, async () => {
					const latest = await this.snapshot(cwd, path, version);
					if (latest.target !== target || latest.mode !== mode) throw changed();
					beforeCommit?.();
					await rename(temp, target);
					committed = true;
				});
			} finally {
				if (!committed) await unlink(temp).catch(() => undefined);
			}
			return { version: getFileRevision(bytes) };
		} catch (error) {
			if (error instanceof RemoteOperationError) throw error;
			throw new RemoteOperationError("internal_error", "Could not save the file", true);
		}
	}

	private async snapshot(cwd: string, name: string, expected?: string): Promise<Snapshot> {
		const requested = parseTarget(cwd, name);
		try {
			await this.authorize(requested);
			const root = await realpath(cwd);
			const target = join(root, name);
			const checked = await inspectRemoteProjectFile(root, name);
			if (!checked) throw expected ? changed() : new RemoteOperationError("not_found", "File no longer exists");
			if ((await realpath(target)) !== target) throw forbidden();
			await access(target, constants.W_OK);
			const file = await open(
				target,
				constants.O_RDONLY | (constants.O_NOFOLLOW ?? 0) | (constants.O_NONBLOCK ?? 0),
			);
			try {
				const info = await file.stat();
				if (
					info.ino !== checked.ino ||
					info.dev !== checked.dev ||
					!info.isFile() ||
					info.nlink !== 1 ||
					!(info.mode & 0o222) ||
					(info.mode & 0o7000) !== 0
				)
					throw forbidden();
				if (info.size > MAX_TEXT_BYTES + BOM_BYTES) throw expected ? changed() : tooLarge();
				const data = Buffer.alloc(info.size + 1);
				const { bytesRead } = await file.read(data, 0, data.length, 0);
				if (bytesRead !== info.size) throw changed();
				const bytes = data.subarray(0, bytesRead);
				const version = getFileRevision(bytes);
				if (expected && version !== expected) throw changed();
				const decoded = decodeProbableText(bytes);
				if (
					!decoded ||
					(decoded.encoding !== "utf8" && decoded.encoding !== "utf8-bom") ||
					!encodeEditableText(decoded.content, decoded.encoding).equals(bytes)
				)
					throw forbidden();
				checkSize(decoded.content);
				return { target, mode: info.mode & 0o777, text: decoded.content, encoding: decoded.encoding, version };
			} finally {
				await file.close();
			}
		} catch (error) {
			if (error instanceof RemoteOperationError) throw error;
			if (error instanceof Error && "code" in error && error.code === "ENOENT") {
				throw expected ? changed() : new RemoteOperationError("not_found", "File no longer exists");
			}
			throw forbidden();
		}
	}
}

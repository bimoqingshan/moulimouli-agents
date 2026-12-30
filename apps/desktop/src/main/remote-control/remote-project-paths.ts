import type { Stats } from "node:fs";
import { lstat, realpath } from "node:fs/promises";
import { homedir } from "node:os";
import * as path from "node:path";
import { RemoteOperationError } from "./remote-error-mapping.js";
import { isBlockedForPhone, isInsideSessionDirectory } from "./remote-file-paths.js";

const home = homedir();
const sensitive =
	/^(?:\.git|\.env(?:[.-].*)?|\.envrc|\.npmrc|\.pypirc|\.netrc|\.git-credentials|\.gitconfig|\.ssh|\.aws|\.azure|\.gnupg|\.docker|\.kube|id_(?:rsa|ed25519|dsa|ecdsa)|.*\.(?:pem|p12|pfx|key))$/i;

export function isRestrictedProjectPath(target: string): boolean {
	return isBlockedForPhone(target, { home, path }) || target.split(path.sep).some((part) => sensitive.test(part));
}

export function isRemoteProjectPath(name: string): boolean {
	return (
		typeof name === "string" &&
		name.length > 0 &&
		Buffer.byteLength(name) <= 4096 &&
		!/[\p{Cc}\p{Cs}\\:\uFFFD]/u.test(name) &&
		!name.startsWith("~") &&
		name
			.split("/")
			.every(
				(part) =>
					part &&
					part !== "." &&
					part !== ".." &&
					!sensitive.test(part) &&
					(process.platform !== "win32" || !/[. ]$/.test(part)),
			)
	);
}

function forbidden(): never {
	throw new RemoteOperationError("forbidden", "Project path is not available to the phone");
}

export function isVisibleProjectPath(name: string): boolean {
	return isRemoteProjectPath(name) && !name.split("/").some((part) => part.startsWith(".") || /[. ]$/.test(part));
}

/**
 * The caller supplies the physical root. A missing component is only valid to a
 * Git deletion viewer. Editors must reject it and recheck the opened file.
 */
export async function inspectRemoteProjectFile(
	cwd: string,
	name: string,
	kind: "directory" | "file" = "file",
): Promise<Stats | undefined> {
	if (!isRemoteProjectPath(name)) forbidden();
	const target = path.resolve(cwd, name);
	const context = { cwd, home, path };
	if (!isInsideSessionDirectory(target, context) || isRestrictedProjectPath(target)) forbidden();
	let current = cwd;
	try {
		for (const part of name.split("/")) {
			current = path.join(current, part);
			const info = await lstat(current);
			if (
				info.isSymbolicLink() ||
				(current === target && kind === "file" ? !info.isFile() || info.nlink !== 1 : !info.isDirectory())
			)
				forbidden();
			if (current === target) {
				const real = await realpath(target);
				if (!isInsideSessionDirectory(real, context) || isRestrictedProjectPath(real)) forbidden();
				return info;
			}
		}
	} catch (error) {
		if (error instanceof Error && "code" in error && error.code === "ENOENT") return undefined;
	}
	return forbidden();
}

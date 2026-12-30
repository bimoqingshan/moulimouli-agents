import { realpath } from "node:fs/promises";
import { isAbsolute } from "node:path";
import { isSshProjectUri } from "@astravia/ssh-transport/project-uri";
import { assertFilesystemRealPathWithinProject } from "../filesystem/filesystem-service.js";
import { RemoteOperationError } from "./remote-error-mapping.js";
import { isRestrictedProjectPath, isVisibleProjectPath } from "./remote-project-paths.js";

export async function localProjectRoot(cwd: string): Promise<string> {
	if (isSshProjectUri(cwd) || !isAbsolute(cwd) || isRestrictedProjectPath(cwd))
		throw new RemoteOperationError("forbidden", "Local project required");
	try {
		await assertFilesystemRealPathWithinProject(cwd);
		const root = await realpath(cwd);
		if (!isRestrictedProjectPath(root)) return root;
	} catch {
		throw new RemoteOperationError("forbidden", "Project is unavailable");
	}
	throw new RemoteOperationError("forbidden", "Project is restricted");
}

/** The chooser and file operations only use editable names the phone can redisplay. */
export function selectableLocalPath(path: string): boolean {
	return (
		isVisibleProjectPath(path) &&
		path.split("/").every((part) => !part.startsWith("~") && !/^(thumbs\.db|desktop\.ini)$/i.test(part))
	);
}

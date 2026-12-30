import { ipcMain } from "electron";
import { mainT } from "../i18n/index.js";
import { cancelClone, cloneProject } from "../projects/project-clone.js";

export const PROJECT_CLONE_CHANNELS = {
	CLONE: "astravia:project:clone",
	CANCEL: "astravia:project:clone-cancel",
} as const;

export function registerProjectCloneIpc(): () => void {
	ipcMain.handle(PROJECT_CLONE_CHANNELS.CLONE, async (_event, input: unknown) => {
		const raw = (input ?? {}) as Record<string, unknown>;
		if (typeof raw.requestId !== "string" || typeof raw.url !== "string" || typeof raw.parentDir !== "string") {
			return { error: { code: "invalid-url", message: mainT("gitClone.invalidParameters") } };
		}
		return cloneProject({ requestId: raw.requestId, url: raw.url, parentDir: raw.parentDir });
	});
	ipcMain.handle(PROJECT_CLONE_CHANNELS.CANCEL, (_event, requestId: unknown) => {
		if (typeof requestId === "string") cancelClone(requestId);
	});
	return () => {
		ipcMain.removeHandler(PROJECT_CLONE_CHANNELS.CLONE);
		ipcMain.removeHandler(PROJECT_CLONE_CHANNELS.CANCEL);
	};
}

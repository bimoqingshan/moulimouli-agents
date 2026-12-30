import { ipcMain } from "electron";
import { mainT } from "../i18n/index.js";
import { getDesktopProjectService } from "../projects/project-service-instance.js";
import { exportProject, importProject, ProjectExportError, readProjectMeta } from "../projects/project-transfer.js";
import { chooseExportPath, chooseImportPath } from "../projects/project-transfer-dialogs.js";

export const PROJECT_EXPORT_CHANNELS = {
	EXPORT: "astravia:project:export",
	IMPORT: "astravia:project:import",
	READ_META: "astravia:project:read-meta",
} as const;

interface IpcErrorPayload {
	error: { code: ProjectExportError["code"]; message: string };
}

function toErrorPayload(error: unknown): IpcErrorPayload {
	if (error instanceof ProjectExportError) {
		return { error: { code: error.code, message: error.message } };
	}
	const message = error instanceof Error ? error.message : String(error);
	return { error: { code: "extract-failed", message } };
}

export function registerProjectExportIpc(): () => void {
	ipcMain.handle(PROJECT_EXPORT_CHANNELS.READ_META, async (_event, projectDir: string) => {
		if (typeof projectDir !== "string" || !projectDir) return null;
		return readProjectMeta(projectDir);
	});

	ipcMain.handle(PROJECT_EXPORT_CHANNELS.EXPORT, async (_event, projectDir: string) => {
		if (typeof projectDir !== "string" || !projectDir) {
			return toErrorPayload(new ProjectExportError("invalid-zip", mainT("projectTransfer.invalidPath")));
		}
		try {
			return await exportProject(projectDir, chooseExportPath);
		} catch (error) {
			return toErrorPayload(error);
		}
	});

	ipcMain.handle(PROJECT_EXPORT_CHANNELS.IMPORT, async () => {
		try {
			const path = await chooseImportPath();
			return path ? await importProject(path, getDesktopProjectService()) : null;
		} catch (error) {
			return toErrorPayload(error);
		}
	});

	return () => {
		ipcMain.removeHandler(PROJECT_EXPORT_CHANNELS.READ_META);
		ipcMain.removeHandler(PROJECT_EXPORT_CHANNELS.EXPORT);
		ipcMain.removeHandler(PROJECT_EXPORT_CHANNELS.IMPORT);
	};
}

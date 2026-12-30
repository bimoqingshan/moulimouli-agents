import { basename } from "node:path";
import { dialog } from "electron";
import { mainT } from "../i18n/index.js";

export async function chooseExportPath(
	projectDir: string,
	title = mainT("projectTransfer.exportTitle"),
): Promise<string | undefined> {
	const result = await dialog.showSaveDialog({
		title,
		message: title,
		defaultPath: `${basename(projectDir)}.astravia.zip`,
		filters: [{ name: mainT("projectExportZipType"), extensions: ["zip"] }],
	});
	return result.canceled ? undefined : result.filePath;
}

export async function chooseImportPath(title = mainT("projectTransfer.importTitle")): Promise<string | undefined> {
	const result = await dialog.showOpenDialog({
		title,
		message: title,
		properties: ["openFile"],
		filters: [{ name: mainT("projectExportZipType"), extensions: ["zip"] }],
	});
	return result.canceled ? undefined : result.filePaths[0];
}

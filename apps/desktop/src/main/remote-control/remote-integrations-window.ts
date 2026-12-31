import { type BrowserWindow, dialog } from "electron";
import type { NotificationNavigatePayload } from "../../preload/api-types/notification.js";
import { mainT } from "../i18n/index.js";
import { NOTIFICATION_NAVIGATE_CHANNEL } from "../notifications/notification-service.js";
import { getMainWindow, showMainWindow } from "../window-manager.js";
import type { Configure, IntegrationChange, LocalPluginPackage } from "./remote-integrations.js";

function describeChange(change: IntegrationChange, selected?: LocalPluginPackage) {
	switch (change.action) {
		case "installPlugin":
			return mainT("remoteIntegrations.install", { id: selected?.id, version: selected?.version });
		case "saveMcp":
			return mainT("remoteIntegrations.saveMcp", {
				id: change.id,
				type: change.type,
				timeout: change.startupTimeout,
				url: change.url ?? mainT("remoteIntegrations.unchanged"),
			});
		case "saveProvider":
			return mainT("remoteIntegrations.saveProvider", {
				id: change.id,
				name: change.name,
				api: change.api,
				url: change.url ?? mainT("remoteIntegrations.unchanged"),
				models: change.models.join(", "),
			});
		case "setDefault":
			return mainT("remoteIntegrations.setDefault", { id: change.id, model: change.model });
		case "test":
			if (change.kind === "plugin") return mainT("remoteIntegrations.reload", { id: change.id });
			return mainT(change.kind === "mcp" ? "remoteIntegrations.testMcp" : "remoteIntegrations.testProvider", {
				id: change.id,
			});
		case "setEnabled":
		case "remove": {
			const kind = mainT(`remoteIntegrations.${change.kind}`);
			const action = change.action === "setEnabled" ? (change.enabled ? "enable" : "disable") : "remove";
			return mainT(`remoteIntegrations.${action}`, { kind, id: change.id });
		}
	}
}

export function integrationWindow(window: BrowserWindow) {
	const live = () => getMainWindow() === window && !window.isDestroyed() && !window.webContents.isDestroyed();
	function focus() {
		if (!live() || showMainWindow() !== window) throw new Error("Desktop window unavailable");
	}
	return {
		live,
		configure({ kind, id }: Configure) {
			focus();
			const payload: NotificationNavigatePayload = { type: "integration-settings", kind, id };
			window.webContents.send(NOTIFICATION_NAVIGATE_CHANNEL, payload);
		},
		async choosePackage(extension: string) {
			focus();
			const { canceled, filePaths } = await dialog.showOpenDialog(window, {
				title: mainT("remoteIntegrations.selectPackage"),
				properties: ["openFile"],
				filters: [{ name: mainT("remoteIntegrations.plugin"), extensions: [extension.slice(1), "zip"] }],
			});
			return canceled ? undefined : filePaths[0];
		},
		async confirm(change: IntegrationChange, selected?: LocalPluginPackage, signal?: AbortSignal) {
			focus();
			const { response } = await dialog.showMessageBox(window, {
				type: "warning",
				title: mainT("remoteIntegrations.title"),
				message: mainT("remoteIntegrations.confirm"),
				detail: describeChange(change, selected),
				buttons: [mainT("remoteIntegrations.deny"), mainT("remoteIntegrations.allow")],
				defaultId: 0,
				cancelId: 0,
				noLink: true,
				signal,
			});
			return !signal?.aborted && response === 1;
		},
	};
}

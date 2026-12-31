import type { BrowserWindow } from "electron";
import { hasSharedModelProviderAccess } from "../agent-runtime/host-services.js";
import { getAppLanguage } from "../i18n/index.js";
import { getDesktopMcpOAuthService } from "../mcp/mcp-oauth-service.js";
import { getDesktopMcpSettingsService } from "../mcp/mcp-settings-service.js";
import { getDesktopMcpToolsService } from "../mcp/mcp-tools-service.js";
import { getDesktopModelSettingsService } from "../models/model-settings-host.js";
import { probeModelProvider } from "../models/probe.js";
import type { PluginActionService } from "../plugins/plugin-action-service.js";
import { readPluginPackageFromPath } from "../plugins/plugin-catalog.js";
import { pluginDisplayName } from "../plugins/plugin-display-name.js";
import { createPluginLifecycleService } from "../plugins/plugin-lifecycle-production.js";
import { ASTRAVIA_PLUGIN_PACKAGE_EXTENSION, readPluginManifestFromArchive } from "../plugins/plugin-package.js";
import { remoteIntegrations } from "./remote-integrations.js";
import { integrationWindow } from "./remote-integrations-window.js";

export function createRemoteIntegrations(pluginActionService: PluginActionService, window: BrowserWindow) {
	const ui = integrationWindow(window);
	const handle = remoteIntegrations({
		plugins: createPluginLifecycleService(pluginActionService),
		pluginName: (plugin) => pluginDisplayName(plugin, getAppLanguage()),
		models: getDesktopModelSettingsService(),
		hasProviderAccess: hasSharedModelProviderAccess,
		probe: probeModelProvider,
		mcp: getDesktopMcpSettingsService(),
		tools: getDesktopMcpToolsService(),
		hasMcpAuth: (id) => getDesktopMcpOAuthService().hasAuth(id),
		choosePlugin: async (allowed) => {
			const path = await ui.choosePackage(ASTRAVIA_PLUGIN_PACKAGE_EXTENSION);
			if (!path || !allowed()) return;
			// Inspect and install the same bytes. No path or package source is accepted over RPC.
			const buffer = await readPluginPackageFromPath(path);
			const { id, version } = readPluginManifestFromArchive(buffer);
			return { id, version, buffer };
		},
		confirm: ui.confirm,
		configure: ui.configure,
	});
	return (payload: unknown, allowed: () => boolean, signal?: AbortSignal) =>
		handle(payload, () => ui.live() && allowed(), signal);
}

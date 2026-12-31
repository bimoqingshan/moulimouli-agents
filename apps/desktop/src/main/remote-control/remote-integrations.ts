import { createHmac, randomBytes } from "node:crypto";
import type {
	RemoteIntegrationItem,
	RemoteIntegrationRequest,
	RemoteIntegrationResult,
} from "@astravia/remote-control";
import type { InstalledPlugin } from "../../preload/api-types/plugins.js";
import type { McpSettingsService } from "../mcp/mcp-settings-service.js";
import type { McpToolsService } from "../mcp/mcp-tools-service.js";
import type { ModelSettingsService, ModelsConfig } from "../models/model-settings-service.js";
import type { PluginLifecycleService } from "../plugins/plugin-lifecycle-service.js";
import { RemoteOperationError } from "./remote-error-mapping.js";
import {
	editableModelConfig,
	plainIntegrationEndpoint,
	readIntegrationRequest,
	validIntegrationId,
} from "./remote-integrations-input.js";

export type IntegrationChange = Extract<RemoteIntegrationRequest, { revision: string }>;
export type Configure = Extract<RemoteIntegrationRequest, { action: "configure" }>;
export interface LocalPluginPackage {
	readonly id: string;
	readonly version: string;
	readonly buffer: Buffer;
}
interface Dependencies {
	plugins: Pick<PluginLifecycleService, "list" | "setEnabled" | "uninstall" | "reload" | "installArchive">;
	pluginName(plugin: InstalledPlugin): string;
	mcp: Pick<McpSettingsService, "getConfig" | "setEnabled" | "upsert" | "remove">;
	hasMcpAuth(name: string): boolean;
	hasProviderAccess(id: string): boolean;
	tools: Pick<McpToolsService, "list">;
	models: Pick<ModelSettingsService, "getRendererConfig" | "replaceConfig" | "removeProvider" | "setDefault">;
	probe(ref: { provider: string; model: string }): Promise<{ ok: boolean }>;
	choosePlugin(allowed: () => boolean): Promise<LocalPluginPackage | undefined>;
	confirm(change: IntegrationChange, selected?: LocalPluginPackage, signal?: AbortSignal): Promise<boolean>;
	configure(request: Configure): void;
}

function check(allowed: boolean): asserts allowed {
	if (!allowed) throw new RemoteOperationError("forbidden", "Integration operation unavailable");
}

function providerItems(
	config: ModelsConfig,
	plugins: readonly InstalledPlugin[],
	hasProviderAccess: Dependencies["hasProviderAccess"],
): RemoteIntegrationItem[] {
	const items: RemoteIntegrationItem[] = [];
	for (const [id, provider] of Object.entries(config.providers)) {
		if (
			!validIntegrationId(id) ||
			provider.source ||
			provider.templateId ||
			id === "moulimouli-cloud" ||
			plugins.some((plugin) => id.startsWith(`${plugin.id}.`))
		)
			continue;
		const models = (provider.models ?? []).map((model) => model.id);
		const editable = Boolean(provider.baseUrl) && editableModelConfig(provider.api, models);
		const defaultId = config.defaultModel?.startsWith(`${id}/`)
			? config.defaultModel.slice(id.length + 1)
			: undefined;
		items.push({
			kind: "provider",
			id,
			name: provider.displayName || id,
			enabled: !provider.disabled,
			editable,
			removable: true,
			toggleable: true,
			urlEditable:
				editable &&
				plainIntegrationEndpoint(provider.baseUrl) &&
				!provider.apiKey &&
				!provider.credentialRef &&
				!provider.authHeader &&
				!Object.keys(provider.headers ?? {}).length &&
				!hasProviderAccess(id),
			type: provider.api,
			models,
			...(defaultId ? { defaultModel: defaultId } : {}),
		});
	}
	return items;
}

async function inventory(deps: Dependencies, key: Buffer) {
	const [config, models] = await Promise.all([deps.mcp.getConfig(), deps.models.getRendererConfig()]);
	const plugins = deps.plugins.list();
	const items: RemoteIntegrationItem[] = plugins
		.filter((plugin) => validIntegrationId(plugin.id))
		.map((plugin) => ({
			kind: "plugin",
			id: plugin.id,
			name: deps.pluginName(plugin),
			type: plugin.source,
			version: plugin.activeVersion,
			enabled: plugin.enabled,
			toggleable: !plugin.required,
			editable: false,
			removable: !plugin.required && plugin.source !== "system",
		}));
	const authenticated = new Set<string>();
	for (const [id, server] of Object.entries(config.mcpServers)) {
		if (!validIntegrationId(id)) continue;
		const remote = server.type === "http" || server.type === "sse";
		if (remote && deps.hasMcpAuth(id)) authenticated.add(id);
		const managed = server.type === "http" && Boolean(server.managedRuntimeId);
		items.push({
			kind: "mcp",
			id,
			name: server.displayName || id,
			enabled: !server.disabled,
			editable: remote && !managed,
			removable: true,
			toggleable: true,
			type: server.type ?? "stdio",
			startupTimeout: server.startupTimeout ?? 10_000,
			urlEditable:
				remote &&
				!managed &&
				plainIntegrationEndpoint(server.url) &&
				!authenticated.has(id) &&
				!server.oauthClientId &&
				!server.oauthDeviceFlow &&
				!server.oauthScopes &&
				!Object.keys(server.headers ?? {}).length &&
				!server.autoApprove?.length,
		});
	}
	items.push(...providerItems(models, plugins, deps.hasProviderAccess));
	// Compare private fields (in particular MCP commands/headers) across approval without
	// publishing a stable digest that could identify a credential or command on another host.
	const revision = createHmac("sha256", key)
		.update(
			JSON.stringify([
				items,
				config,
				models,
				[...authenticated],
				plugins.map(({ id, updatedAt, grantedPermissions, grantedCommandNames }) => [
					id,
					updatedAt,
					grantedPermissions,
					grantedCommandNames,
				]),
			]),
		)
		.digest("hex");
	return { items, revision, config, models, plugins };
}
type Catalog = Awaited<ReturnType<typeof inventory>>;

function authorize(change: IntegrationChange, catalog: Catalog, deps: Dependencies) {
	if (change.action === "installPlugin") return;
	const kind = "kind" in change ? change.kind : change.action === "saveMcp" ? "mcp" : "provider";
	const item = catalog.items.find((row) => row.kind === kind && row.id === change.id);
	if (change.action === "saveMcp" || change.action === "saveProvider") {
		if (change.create) {
			if (change.action === "saveMcp")
				check(!Object.hasOwn(catalog.config.mcpServers, change.id) && !deps.hasMcpAuth(change.id));
			else
				check(
					!Object.hasOwn(catalog.models.providers, change.id) &&
						change.id !== "moulimouli-cloud" &&
						!deps.hasProviderAccess(change.id),
				);
		} else {
			check(Boolean(item?.editable) && (!change.url || item?.urlEditable === true));
			if (change.action === "saveMcp") check(item?.type === change.type);
		}
		return;
	}
	check(Boolean(item));
	if (change.action === "setEnabled") check(item?.toggleable === true);
	if (change.action === "remove") check(item?.removable === true);
	if (change.action === "test") check(kind === "plugin" || item?.enabled === true);
	if (change.action === "setDefault") check(item?.enabled === true && item.models?.includes(change.model) === true);
}

async function saveProvider(
	deps: Dependencies,
	config: ModelsConfig,
	change: Extract<IntegrationChange, { action: "saveProvider" }>,
) {
	const previous = config.providers[change.id];
	const byId = new Map(previous?.models?.map((model) => [model.id, model]));
	// Keep per-model limits, input modes, aliases and the renderer's masked credential references.
	config.providers[change.id] = {
		...previous,
		displayName: change.name,
		api: change.api,
		...(change.url ? { baseUrl: change.url } : {}),
		models: change.models.map((id) => byId.get(id) ?? { id }),
	};
	if (
		config.defaultModel?.startsWith(`${change.id}/`) &&
		!change.models.includes(config.defaultModel.slice(change.id.length + 1))
	) {
		delete config.defaultModel;
	}
	await deps.models.replaceConfig(config);
}

async function apply(
	deps: Dependencies,
	change: IntegrationChange,
	catalog: Catalog,
	selected?: LocalPluginPackage,
): Promise<RemoteIntegrationResult> {
	switch (change.action) {
		case "installPlugin":
			if (!selected) return { status: "cancelled" };
			await deps.plugins.installArchive(selected.buffer, {
				source: "archive",
				enable: false,
				expectedId: selected.id,
				expectedVersion: selected.version,
			});
			break;
		case "setEnabled":
			if (change.kind === "plugin") deps.plugins.setEnabled(change.id, change.enabled);
			else if (change.kind === "mcp") await deps.mcp.setEnabled(change.id, change.enabled);
			else {
				catalog.models.providers[change.id]!.disabled = !change.enabled;
				await deps.models.replaceConfig(catalog.models);
			}
			break;
		case "remove":
			if (change.kind === "plugin") deps.plugins.uninstall(change.id);
			else if (change.kind === "mcp") await deps.mcp.remove(change.id);
			else await deps.models.removeProvider(change.id);
			break;
		case "setDefault":
			await deps.models.setDefault(`${change.id}/${change.model}`);
			break;
		case "saveMcp":
			await deps.mcp.upsert(change.id, {
				type: change.type,
				startupTimeout: change.startupTimeout,
				...(change.url ? { url: change.url } : {}),
			});
			break;
		case "saveProvider":
			await saveProvider(deps, catalog.models, change);
			break;
		case "test":
			if (change.kind === "plugin") deps.plugins.reload(change.id);
			else if (change.kind === "mcp") {
				const tools = await deps.tools.list(change.id);
				return { status: "tested", ok: true, toolCount: tools.length };
			} else {
				const model = catalog.models.providers[change.id]?.models?.[0]?.id ?? "";
				const probe = await deps.probe({ provider: change.id, model });
				return { status: "tested", ok: probe.ok };
			}
			return { status: "tested", ok: true };
	}
	return { status: "changed" };
}

export function remoteIntegrations(deps: Dependencies) {
	const key = randomBytes(32);
	let pending = false;
	return async (
		payload: unknown,
		authorized: () => boolean,
		signal?: AbortSignal,
	): Promise<RemoteIntegrationResult> => {
		const allowed = () => !signal?.aborted && authorized();
		check(allowed());
		const request = readIntegrationRequest(payload);
		const requiresConfirmation = "revision" in request;
		if (requiresConfirmation && pending)
			throw new RemoteOperationError("busy", "An integration request is pending", true);
		if (requiresConfirmation) pending = true;
		try {
			const before = await inventory(deps, key);
			check(allowed());
			if (request.action === "list") return { status: "ready", items: before.items, revision: before.revision };
			if (request.action === "configure") {
				check(!request.id || before.items.some((row) => row.kind === request.kind && row.id === request.id));
				deps.configure(request);
				return { status: "changed" };
			}
			if (before.revision !== request.revision) return { status: "conflict" };
			authorize(request, before, deps);
			let selected: LocalPluginPackage | undefined;
			if (request.action === "installPlugin") {
				selected = await deps.choosePlugin(allowed);
				if (!selected) return { status: "cancelled" };
				check(allowed());
				const existing = before.plugins.find((plugin) => plugin.id === selected?.id);
				check(!existing?.required && existing?.source !== "system");
			}
			if (!(await deps.confirm(request, selected, signal))) return { status: "cancelled" };
			check(allowed());
			const fresh = await inventory(deps, key);
			check(allowed());
			if (fresh.revision !== request.revision) return { status: "conflict" };
			authorize(request, fresh, deps);
			return await apply(deps, request, fresh, selected);
		} catch (error) {
			if (error instanceof RemoteOperationError) throw error;
			// Host failures can contain endpoints, local command lines or authorization headers.
			return request.action === "test" ? { status: "tested", ok: false } : { status: "failed" };
		} finally {
			if (requiresConfirmation) pending = false;
		}
	};
}

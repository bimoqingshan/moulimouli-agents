import { describe, expect, it, vi } from "vitest";
import type { McpConfigData } from "../../preload/api-types/mcp.js";
import type { InstalledPlugin, PluginInstallOptions } from "../../preload/api-types/plugins.js";
import { McpSettingsService } from "../mcp/mcp-settings-service.js";
import { ModelSettingsService, type ModelsConfig } from "../models/model-settings-service.js";
import { PluginLifecycleService } from "../plugins/plugin-lifecycle-service.js";
import { type IntegrationChange, type LocalPluginPackage, remoteIntegrations } from "./remote-integrations.js";

vi.mock("../abilities/ability-ledger.js", () => ({ removeAbilityLedgerEntry: vi.fn(), recordAbilityInstall: vi.fn() }));

function fixturePlugin(id: string): InstalledPlugin {
	return {
		id,
		name: id,
		version: "1.0.0",
		activeVersion: "1.0.0",
		pluginApiVersion: "^2.0.0",
		moduleFederation: { remoteName: "local", expose: "./plugin" },
		entryUrl: "astravia-plugin://demo/index.js",
		styleUrls: [],
		permissions: [],
		grantedPermissions: [],
		allowedNetworkHosts: [],
		allowedBrowserHosts: [],
		declaredCommands: [],
		grantedCommandNames: [],
		defaultLocale: "zh",
		locales: {},
		enabled: true,
		required: false,
		installedAt: "2026-01-01T00:00:00.000Z",
		updatedAt: "2026-01-01T00:00:00.000Z",
		source: "archive",
		trustLevel: "local",
		rootPath: "/private/demo",
	};
}

function harness() {
	const state: { models: ModelsConfig; mcp: McpConfigData; allowed: boolean } = {
		allowed: true,
		models: {
			providers: {
				mine: {
					api: "openai-completions",
					baseUrl: "https://private.test",
					credentialRef: "opaque-ref",
					headers: { Authorization: "hidden-header" },
					models: [{ id: "a", contextWindow: 65536, reasoning: true }],
				},
				preset: { source: "template" },
				external: { source: "magpie" },
				"demo.owned": {},
				"moulimouli-cloud": {},
			},
			defaultModel: "mine/a",
		},
		mcp: {
			mcpServers: {
				local: { type: "stdio", command: "private-process", args: ["private-arg"], env: { KEY: "private-env" } },
				auth: { type: "http", url: "https://private.test", headers: { Authorization: "hidden-header" } },
				oauth: { type: "sse", url: "https://private.test" },
				managed: { type: "http", url: "https://private.test", managedRuntimeId: "owned" },
			},
		},
	};
	const credentials = new Map([["opaque-ref", "test-only-credential"]]);
	const models = new ModelSettingsService({
		readConfig: async () => state.models,
		writeConfig: async (next) => {
			state.models = next;
		},
		refreshRegistry: async () => {},
		credentials: {
			isAvailable: () => true,
			has: (id) => credentials.has(id),
			get: (id) => credentials.get(id),
			set: (id, value) => {
				credentials.set(id, value);
			},
			remove: (id) => {
				credentials.delete(id);
			},
		},
	});
	const mcp = new McpSettingsService({
		readConfig: async () => state.mcp,
		writeConfig: async (next) => {
			state.mcp = next;
		},
		recordEvent: vi.fn(),
	});
	const installed: InstalledPlugin[] = [
		fixturePlugin("demo"),
		{ ...fixturePlugin("core"), required: true, source: "system" },
	];
	const installFromArchive = vi.fn(async (_buffer: Buffer | ArrayBuffer, options?: PluginInstallOptions) => {
		const plugin = { ...fixturePlugin("new"), enabled: options?.enable !== false };
		installed.push(plugin);
		return plugin;
	});
	const plugins = new PluginLifecycleService(
		{ clear: vi.fn() },
		{
			listPlugins: () => installed,
			installFromArchive,
			installFromPath: vi.fn(),
			installFromUrl: vi.fn(),
			uninstall: (id) => {
				installed.splice(
					installed.findIndex((plugin) => plugin.id === id),
					1,
				);
			},
			setEnabled: (id, enabled) => Object.assign(installed.find((plugin) => plugin.id === id)!, { enabled }),
			reload: (id) => installed.find((plugin) => plugin.id === id)!,
			grantPermissions: vi.fn(),
			revokePermissions: vi.fn(),
			grantCommands: vi.fn(),
			revokeCommands: vi.fn(),
			stopDevWatch: vi.fn(),
			stopSpawns: vi.fn(),
			ensureCliProviders: vi.fn(),
			stopCliProviders: vi.fn(),
			stopServices: vi.fn(),
			destroyOffscreenSessions: vi.fn(),
			removeProviderGateways: vi.fn(),
			hardRevokeAgentHandlers: vi.fn(),
			refreshRuntime: vi.fn(),
			recordEvent: vi.fn(),
			logInstallStarted: vi.fn(),
			logInstallFailed: vi.fn(),
		},
	);
	const selected = { id: "new", version: "1.0.0", buffer: Buffer.from("locally-selected") };
	const choosePlugin = vi.fn(async (): Promise<LocalPluginPackage | undefined> => selected);
	const confirm = vi.fn(
		async (_change: IntegrationChange, _selected?: LocalPluginPackage, _signal?: AbortSignal) => true,
	);
	const configure = vi.fn();
	const probe = vi.fn(async (_ref: { provider: string; model: string }) => ({ ok: true }));
	const tools = { list: vi.fn(async () => [{ name: "hidden-tool" }]) };
	const protectedProviders = new Set<string>();
	const handler = remoteIntegrations({
		hasProviderAccess: (id) => protectedProviders.has(id),
		plugins,
		pluginName: (plugin) => plugin.id,
		models,
		mcp,
		tools,
		probe,
		choosePlugin,
		confirm,
		configure,
		hasMcpAuth: (id) => id === "oauth" || id === "old-auth",
	});
	const controller = new AbortController();
	const call = (p: unknown) => handler(p, () => state.allowed, controller.signal);
	async function list() {
		const result = await call({ action: "list" });
		if (result.status !== "ready") throw new Error(result.status);
		return result;
	}
	const mutate = async (p: object) => call({ ...p, revision: (await list()).revision });
	return {
		protectedProviders,
		call,
		list,
		mutate,
		state,
		controller,
		confirm,
		configure,
		choosePlugin,
		selected,
		installFromArchive,
		probe,
		tools,
		credentials,
	};
}

const provider = {
	action: "saveProvider",
	id: "mine",
	name: "Office",
	api: "openai-responses",
	models: ["a", "org/b"],
	create: false,
};
const newMcp = {
	action: "saveMcp",
	id: "Web-1",
	type: "http",
	url: "https://example.test/mcp",
	create: true,
	startupTimeout: 15_000,
};
const forbidden = { code: "forbidden" };

describe("remote desktop integrations", () => {
	it("lists public metadata, omits managed providers and routes configuration only to a known target", async () => {
		const h = harness();
		const page = await h.list();
		expect(page.items.filter((item) => item.kind === "provider")).toEqual([
			expect.objectContaining({
				id: "mine",
				models: ["a"],
				defaultModel: "a",
				urlEditable: false,
				editable: true,
			}),
		]);
		expect(page.items.find((item) => item.id === "local")).toMatchObject({ type: "stdio", editable: false });
		expect(page.items.find((item) => item.id === "managed")).toMatchObject({ editable: false });
		expect(page.items.find((item) => item.id === "core")).toMatchObject({ toggleable: false, removable: false });
		expect(JSON.stringify(page)).not.toMatch(
			/hidden|private|opaque-ref|credential|Authorization|command|headers|https:|env/i,
		);
		const request = { action: "configure", kind: "mcp", id: "local" };
		expect(await h.call(request)).toEqual({ status: "changed" });
		expect(h.configure).toHaveBeenCalledWith(request);
		await expect(h.call({ ...request, id: "missing" })).rejects.toMatchObject(forbidden);
		await expect(h.call({ ...request, kind: "provider" })).rejects.toMatchObject(forbidden);
		expect(h.confirm).not.toHaveBeenCalled();
	});

	it.each(["http", "sse"])(
		"creates, updates, toggles, discovers tools and removes a global %s MCP server",
		async (type) => {
			const h = harness();
			const { id } = newMcp;
			const target = { kind: "mcp", id };
			expect(await h.mutate({ ...newMcp, type })).toEqual({ status: "changed" });
			expect((await h.list()).items.find((item) => item.id === id)).toMatchObject({
				type,
				enabled: true,
				urlEditable: true,
				startupTimeout: 15000,
			});
			await h.mutate({ action: "saveMcp", type, id, create: false, startupTimeout: 2000 });
			expect(h.state.mcp.mcpServers[id]).toMatchObject({ url: newMcp.url, startupTimeout: 2000 });
			await h.mutate({ ...target, action: "setEnabled", enabled: false });
			expect((await h.list()).items.find((item) => item.id === id)?.enabled).toBe(false);
			await expect(h.mutate({ ...target, action: "test" })).rejects.toMatchObject(forbidden);
			await h.mutate({ ...target, action: "setEnabled", enabled: true });
			expect(await h.mutate({ ...target, action: "test" })).toEqual({ status: "tested", ok: true, toolCount: 1 });
			expect(await h.mutate({ ...target, action: "remove" })).toEqual({ status: "changed" });
			expect(h.state.mcp.mcpServers).not.toHaveProperty(id);
		},
	);

	it("preserves credentials and model metadata while changing an existing provider, including default selection", async () => {
		const h = harness();
		expect(await h.mutate(provider)).toEqual({ status: "changed" });
		expect(h.state.models.providers.mine).toMatchObject({
			displayName: "Office",
			api: "openai-responses",
			credentialRef: "opaque-ref",
			baseUrl: "https://private.test",
			headers: { Authorization: "hidden-header" },
			models: [{ id: "a", contextWindow: 65536, reasoning: true }, { id: "org/b" }],
		});
		expect(h.credentials.get("opaque-ref")).toBe("test-only-credential");
		expect(await h.mutate({ action: "setDefault", id: "mine", model: "org/b" })).toEqual({ status: "changed" });
		expect((await h.list()).items.find((item) => item.id === "mine")?.defaultModel).toBe("org/b");
		await h.mutate({ ...provider, models: ["a"] });
		expect(h.state.models.defaultModel).toBeUndefined();
	});

	it("creates a custom provider, probes it, refreshes state after a toggle and removes it", async () => {
		const h = harness();
		const target = { kind: "provider", id: "work" };
		await h.mutate({ ...provider, id: target.id, create: true, url: "https://example.test/v1" });
		expect(h.state.models.providers.work).toMatchObject({
			baseUrl: "https://example.test/v1",
			models: [{ id: "a" }, { id: "org/b" }],
		});
		expect(await h.mutate({ ...target, action: "test" })).toEqual({ status: "tested", ok: true });
		expect(h.probe).toHaveBeenCalledWith({ provider: "work", model: "a" });
		await h.mutate({ ...target, action: "setEnabled", enabled: false });
		expect((await h.list()).items.find((item) => item.id === "work")?.enabled).toBe(false);
		await expect(h.mutate({ action: "setDefault", id: "work", model: "a" })).rejects.toMatchObject(forbidden);
		await h.mutate({ ...target, action: "setEnabled", enabled: true });
		await h.mutate({ ...target, action: "remove" });
		expect(h.state.models.providers.work).toBeUndefined();
		expect(h.state.models.providers.mine?.credentialRef).toBe("opaque-ref");
	});

	it("installs only the package selected and confirmed on desktop, initially disabled, then enables, reloads and removes", async () => {
		const h = harness();
		const target = { kind: "plugin", id: "new" };
		expect(await h.mutate({ action: "installPlugin" })).toEqual({ status: "changed" });
		expect(h.confirm).toHaveBeenCalledWith(
			expect.objectContaining({ action: "installPlugin" }),
			h.selected,
			h.controller.signal,
		);
		expect(h.installFromArchive).toHaveBeenCalledWith(h.selected.buffer, {
			source: "archive",
			enable: false,
			expectedId: "new",
			expectedVersion: "1.0.0",
		});
		expect((await h.list()).items.find((item) => item.id === "new")?.enabled).toBe(false);
		await h.mutate({ ...target, action: "setEnabled", enabled: true });
		expect((await h.list()).items.find((item) => item.id === "new")?.enabled).toBe(true);
		expect(await h.mutate({ ...target, action: "test" })).toEqual({ status: "tested", ok: true });
		await h.mutate({ ...target, action: "remove" });
		expect((await h.list()).items.find((item) => item.id === "new")).toBeUndefined();
	});

	it("protects existing endpoints containing credentials while retaining the option to update other settings", async () => {
		const h = harness();
		const url = "https://example.test/v1";
		h.state.models.providers.secret = { api: "openai-responses", baseUrl: "https://person:example@private.test" };
		h.state.mcp.mcpServers.special = { type: "http", url: "https://private.test/mcp?pass=hidden" };
		const page = await h.list();
		expect(JSON.stringify(page)).not.toMatch(/private|person|pass=|hidden/);
		expect(page.items.find((row) => row.id === "secret")).toMatchObject({ urlEditable: false, editable: true });
		expect(page.items.find((row) => row.id === "special")).toMatchObject({ urlEditable: false, editable: true });
		await expect(h.mutate({ ...provider, id: "secret", url })).rejects.toMatchObject(forbidden);
		await expect(h.mutate({ ...newMcp, id: "special", create: false })).rejects.toMatchObject(forbidden);
		expect(h.confirm).not.toHaveBeenCalled();
		expect(await h.mutate({ ...provider, id: "secret" })).toEqual({ status: "changed" });
		expect(h.state.models.providers.secret?.baseUrl).toBe("https://person:example@private.test");
	});

	it("rejects endpoint reassignment if the provider has separate credentials or obtains them during approval", async () => {
		const h = harness();
		const request = { ...provider, id: "work", url: "https://example.test/v1" };
		h.protectedProviders.add("work");
		await expect(h.mutate({ ...request, create: true })).rejects.toMatchObject(forbidden);
		h.protectedProviders.clear();
		await h.mutate({ ...request, create: true });
		h.confirm.mockImplementationOnce(async () => {
			h.protectedProviders.add("work");
			return true;
		});
		const edit = { ...request, url: "https://other.test" };
		expect(await h.mutate(edit)).toEqual({ status: "conflict" });
		await expect(h.mutate(edit)).rejects.toMatchObject(forbidden);
		expect(h.state.models.providers.work?.baseUrl).toBe(request.url);
		expect((await h.list()).items.find((item) => item.id === "work")?.urlEditable).toBe(false);
		h.state.models.providers.custom = {
			api: "openai-responses",
			models: [{ id: "a", baseUrl: "https://model.test" }],
		};
		await expect(h.mutate({ ...provider, id: "custom" })).rejects.toMatchObject(forbidden);
	});

	it("keeps protected targets locked, even for requests constructed outside the mobile UI", async () => {
		const h = harness();
		for (const request of [
			{ ...newMcp, id: "auth" },
			{ ...newMcp, id: "old-auth" },
			{ ...newMcp, id: "local", create: false },
			{ ...newMcp, id: "managed", create: false },
			{ ...newMcp, id: "auth", create: false },
			{ ...newMcp, id: "oauth", type: "sse", create: false },
			{ ...newMcp, create: false },
			{ ...provider, url: "https://example.test" },
			{ ...provider, id: "missing" },
			{ ...provider, id: "preset", create: true, url: "https://example.test" },
			{ ...provider, id: "external" },
			{ action: "setDefault", id: "mine", model: "missing" },
			{ action: "remove", kind: "provider", id: "demo.owned" },
			{ action: "remove", kind: "plugin", id: "core" },
			{ action: "setEnabled", kind: "plugin", id: "core", enabled: false },
		])
			await expect(h.mutate(request)).rejects.toMatchObject(forbidden);
		h.choosePlugin.mockResolvedValueOnce({ ...h.selected, id: "core" });
		await expect(h.mutate({ action: "installPlugin" })).rejects.toMatchObject(forbidden);
		expect(h.confirm).not.toHaveBeenCalled();
		await h.mutate({ action: "saveMcp", id: "auth", type: "http", create: false, startupTimeout: 1000 });
		expect(h.state.mcp.mcpServers.auth).toMatchObject({
			headers: { Authorization: "hidden-header" },
			url: "https://private.test",
			startupTimeout: 1000,
		});
	});

	it("rejects unsupported, ambiguous and secret-bearing mutation fields before any host interaction", async () => {
		const h = harness();
		for (const request of [
			{ ...newMcp, id: "constructor" },
			{ ...provider, id: "__proto__" },
			{ ...provider, apiKey: "hidden" },
			{ ...newMcp, command: "private" },
			{ ...newMcp, headers: {} },
			{ action: "installPlugin", path: "private" },
			{ ...provider, models: ["a", " a"] },
			{ ...provider, models: Array.from({ length: 129 }, (_, i) => String(i)) },
			{ ...newMcp, startupTimeout: 300001 },
			{ ...newMcp, startupTimeout: 0 },
			{ ...newMcp, id: "a\nb" },
			...[
				"",
				"http://example.test",
				"https:///example.test",
				"https://@example.test",
				"https://user@example.test",
				"https://demo.test/?a=1",
				"https://demo.test#f",
				"file:///a",
			].map((url) => ({ ...newMcp, url })),
		])
			await expect(h.mutate(request)).rejects.toMatchObject({ code: "invalid_frame" });
		await expect(h.call(newMcp)).rejects.toMatchObject({ code: "invalid_frame" });
		expect(h.confirm).not.toHaveBeenCalled();
		expect(h.choosePlugin).not.toHaveBeenCalled();
	});

	it("requires current pairing, approval and revision through the last read, including hidden configuration changes", async () => {
		const h = harness();
		h.confirm.mockResolvedValueOnce(false);
		expect(await h.mutate(newMcp)).toEqual({ status: "cancelled" });
		h.choosePlugin.mockResolvedValueOnce(undefined);
		expect(await h.mutate({ action: "installPlugin" })).toEqual({ status: "cancelled" });
		const { revision } = await h.list();
		h.confirm.mockImplementationOnce(async () => {
			h.state.mcp.mcpServers.local = { type: "stdio", command: "new-process" };
			return true;
		});
		expect(await h.call({ ...newMcp, revision })).toEqual({ status: "conflict" });
		expect(await h.call({ ...newMcp, revision })).toEqual({ status: "conflict" });
		h.confirm.mockImplementationOnce(async () => {
			h.state.allowed = false;
			return true;
		});
		await expect(h.mutate(newMcp)).rejects.toMatchObject(forbidden);
		await expect(h.list()).rejects.toMatchObject(forbidden);
		h.state.allowed = true;
		h.confirm.mockImplementationOnce(async () => {
			h.controller.abort();
			return true;
		});
		await expect(h.mutate(newMcp)).rejects.toMatchObject(forbidden);
		expect(h.state.mcp.mcpServers[newMcp.id]).toBeUndefined();
		expect(h.installFromArchive).not.toHaveBeenCalled();
	});

	it("avoids overlapping approvals and hides private diagnostics on host failures", async () => {
		const h = harness();
		h.confirm.mockImplementationOnce(async (change) => {
			await expect(h.call(change)).rejects.toMatchObject({ code: "busy", retryable: true });
			return true;
		});
		h.tools.list.mockRejectedValueOnce(new Error("private-command"));
		expect(await h.mutate({ action: "test", kind: "mcp", id: "local" })).toEqual({ status: "tested", ok: false });
		h.choosePlugin.mockRejectedValueOnce(new Error("private-path"));
		expect(await h.mutate({ action: "installPlugin" })).toEqual({ status: "failed" });
	});
});

import type { BrowserWindow, MessageBoxOptions } from "electron";
import { beforeAll, expect, it, vi } from "vitest";
import { initAppLanguage } from "../i18n/index.js";
import type { IntegrationChange } from "./remote-integrations.js";
import { integrationWindow } from "./remote-integrations-window.js";

const dialog = vi.hoisted(() => ({
	showOpenDialog: vi.fn(),
	showMessageBox: vi.fn<(_window: BrowserWindow, _options: MessageBoxOptions) => Promise<{ response: number }>>(),
}));
vi.mock("electron", () => ({ app: { getSystemLocale: () => "en" }, dialog }));
vi.mock("../config/desktop-config-store.js", () => ({ readConfigSync: () => ({ language: "en" }) }));
const windows = vi.hoisted(() => ({ getMainWindow: vi.fn(), showMainWindow: vi.fn() }));
vi.mock("../window-manager.js", () => windows);
vi.mock("../notifications/notification-service.js", () => ({
	NOTIFICATION_NAVIGATE_CHANNEL: "astravia:notification:navigate",
}));
const send = vi.fn();
const window = {
	isDestroyed: () => false,
	webContents: { isDestroyed: () => false, send },
} as unknown as BrowserWindow;
const ui = integrationWindow(window);
windows.getMainWindow.mockReturnValue(window);
windows.showMainWindow.mockReturnValue(window);
beforeAll(() => initAppLanguage());

it("sends only a typed settings destination to the live paired window", () => {
	const target = { action: "configure", kind: "plugin", id: "demo" } as const;
	ui.configure(target);
	expect(send).toHaveBeenCalledWith("astravia:notification:navigate", {
		type: "integration-settings",
		kind: "plugin",
		id: "demo",
	});
	send.mockClear();
	windows.getMainWindow.mockReturnValueOnce(null);
	expect(() => ui.configure(target)).toThrow("Desktop window unavailable");
	windows.showMainWindow.mockReturnValueOnce({});
	expect(() => ui.configure(target)).toThrow("Desktop window unavailable");
	expect(send).not.toHaveBeenCalled();
});

it("shows the requested change on this window, with a cancellable decline-by-default prompt", async () => {
	const { signal } = new AbortController();
	dialog.showMessageBox.mockResolvedValueOnce({ response: 0 }).mockResolvedValueOnce({ response: 1 });
	const change = {
		action: "saveProvider",
		revision: "r",
		id: "team",
		name: "Team",
		api: "openai-responses",
		create: true,
		url: "https://example.test/v1",
		models: ["first", "second"],
	} as const;
	expect(await ui.confirm(change, undefined, signal)).toBe(false);
	const [target, options] = dialog.showMessageBox.mock.calls[0]!;
	expect(target).toBe(window);
	expect(options).toMatchObject({ signal, defaultId: 0, cancelId: 0, buttons: ["Decline", "Allow"] });
	for (const value of [change.id, change.name, change.api, change.url, ...change.models])
		expect(options.detail).toContain(value);
	expect(await ui.confirm({ action: "test", revision: "r", kind: "mcp", id: "local" }, undefined, signal)).toBe(true);
	expect(dialog.showMessageBox.mock.calls[1]?.[1].detail).toContain("local");
});

it("accepts just a local plugin package selection and identifies the pending ID and version in the prompt", async () => {
	dialog.showOpenDialog
		.mockResolvedValueOnce({ canceled: true, filePaths: [] })
		.mockResolvedValueOnce({ canceled: false, filePaths: ["/tmp/plugin.astraviapkg"] });
	expect(await ui.choosePackage(".astraviapkg")).toBeUndefined();
	expect(await ui.choosePackage(".astraviapkg")).toEqual("/tmp/plugin.astraviapkg");
	expect(dialog.showOpenDialog).toHaveBeenCalledWith(
		window,
		expect.objectContaining({
			properties: ["openFile"],
			filters: [expect.objectContaining({ extensions: ["astraviapkg", "zip"] })],
		}),
	);
	dialog.showMessageBox.mockResolvedValueOnce({ response: 1 });
	await ui.confirm(
		{ action: "installPlugin", revision: "r" },
		{ id: "docs", version: "1.3.2", buffer: Buffer.from("not-for-display") },
	);
	const detail = dialog.showMessageBox.mock.calls.at(-1)?.[1].detail;
	expect(detail).toContain("docs 1.3.2");
	expect(detail).not.toContain("not-for-display");
});

it("names each target and explains the action in the local approval prompt", async () => {
	const examples: [IntegrationChange, string[]][] = [
		[
			{ action: "setEnabled", kind: "plugin", id: "demo", enabled: true, revision: "r" },
			["Enable plugin", "demo", "local processes"],
		],
		[
			{ action: "setEnabled", kind: "provider", id: "work", enabled: false, revision: "r" },
			["Disable model provider", "work", "Tasks"],
		],
		[{ action: "remove", kind: "mcp", id: "docs", revision: "r" }, ["Remove MCP server", "docs", "cannot be undone"]],
		[{ action: "setDefault", id: "work", model: "model-a", revision: "r" }, ["work", "model-a", "default model"]],
		[{ action: "test", kind: "plugin", id: "demo", revision: "r" }, ["Reload plugin", "demo", "permissions"]],
		[{ action: "test", kind: "provider", id: "work", revision: "r" }, ["work", "no model calls"]],
		[
			{
				action: "saveMcp",
				create: true,
				id: "docs",
				type: "sse",
				url: "https://example.test/mcp",
				startupTimeout: 12000,
				revision: "r",
			},
			["docs", "sse", "12000", "https://example.test/mcp"],
		],
	];
	for (const [change, details] of examples) {
		dialog.showMessageBox.mockResolvedValueOnce({ response: 0 });
		expect(await ui.confirm(change)).toBe(false);
		const prompt = dialog.showMessageBox.mock.calls.at(-1)?.[1].detail;
		for (const detail of details) expect(prompt).toContain(detail);
	}
});

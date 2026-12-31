import type { RemoteSshHost } from "@astravia/remote-control";
import type { BrowserWindow, MessageBoxOptions } from "electron";
import { beforeAll, expect, it, vi } from "vitest";
import { initAppLanguage } from "../i18n/index.js";
import type { SshApproval } from "./remote-ssh.js";
import { confirmSshChange } from "./remote-ssh-window.js";

const windows = vi.hoisted(() => ({ getMainWindow: vi.fn(), showMainWindow: vi.fn() }));
const dialog = vi.hoisted(() => ({
	showMessageBox: vi.fn<(window: BrowserWindow, options: MessageBoxOptions) => Promise<{ response: number }>>(),
}));
vi.mock("../window-manager.js", () => windows);
vi.mock("electron", () => ({ app: { getSystemLocale: () => "en" }, dialog }));
vi.mock("../config/desktop-config-store.js", () => ({ readConfigSync: () => ({ language: "en" }) }));
const current = { isDestroyed: () => false };
beforeAll(() => {
	initAppLanguage();
	windows.getMainWindow.mockReturnValue(current);
	windows.showMainWindow.mockReturnValue(current);
});
const host: RemoteSshHost = {
	id: "work",
	label: "Office",
	target: "dev@work",
	port: 2222,
	status: "disconnected",
	projectCount: 0,
	targetEditable: true,
};
const revision = "r";
const hostId = host.id;

it("uses the active desktop window, defaults to deny, and makes the approved destination and effect visible", async () => {
	const forward = { hostId, remotePort: 3000, localPort: 42100, status: "failed", source: "manual" } as const;
	const examples: [SshApproval, string[]][] = [
		[
			{ change: { action: "saveHost", label: "Lab", target: "dev@lab", revision } },
			["Register", "Lab", "dev@lab", "fingerprint"],
		],
		[
			{ host, change: { action: "saveHost", hostId, label: "Lab", target: "dev@lab", port: 22, revision } },
			["Edit", "dev@work:2222", "dev@lab:22"],
		],
		[{ host, change: { action: "testHost", hostId, revision } }, ["Test", "dev@work:2222"]],
		[{ host, change: { action: "removeHost", hostId, revision } }, ["Remove", "dev@work:2222", "cannot be undone"]],
		[
			{ host, change: { action: "addProject", hostId, revision, remotePath: "/srv/code", name: "App" } },
			["dev@work:2222", "/srv/code", "App", "access"],
		],
		[
			{ host, change: { action: "openForward", hostId, revision, remotePort: 3000, label: "Preview" } },
			["dev@work:2222", "3000", "127.0.0.1", "automatic", "Preview"],
		],
		[
			{ host, forward, change: { action: "retryForward", hostId, revision, remotePort: 3000 } },
			["Retry", "3000", "127.0.0.1:42100"],
		],
		[
			{ host, forward, change: { action: "closeForward", hostId, revision, remotePort: 3000 } },
			["Stop", "3000", "42100"],
		],
	];
	for (const [request, details] of examples) {
		dialog.showMessageBox.mockResolvedValueOnce({ response: 0 });
		const { signal } = new AbortController();
		expect(await confirmSshChange(request, signal)).toBe(false);
		const [target, options] = dialog.showMessageBox.mock.calls.at(-1)!;
		expect(target).toBe(current);
		expect(options).toMatchObject({ defaultId: 0, cancelId: 0, buttons: ["Decline", "Allow once"], signal });
		for (const value of details) expect(options.detail).toContain(value);
	}
});

it("never accepts a late positive response after cancellation or a change of window", async () => {
	const request: SshApproval = { host, change: { action: "removeHost", hostId, revision } };
	const controller = new AbortController();
	dialog.showMessageBox.mockResolvedValueOnce({ response: 1 });
	expect(await confirmSshChange(request, controller.signal)).toBe(true);
	windows.getMainWindow.mockReturnValueOnce(current).mockReturnValueOnce(null);
	dialog.showMessageBox.mockResolvedValueOnce({ response: 1 });
	expect(await confirmSshChange(request, controller.signal)).toBe(false);
	dialog.showMessageBox.mockImplementationOnce(async () => {
		controller.abort();
		return { response: 1 };
	});
	expect(await confirmSshChange(request, controller.signal)).toBe(false);
});

import type { IpcRenderer } from "electron";
import { expect, it, vi } from "vitest";
import { createRemotePairingApi } from "../../preload/apis/remote-pairing.js";
import type { DesktopRemoteAccessManager } from "../remote-control/desktop-remote-access-manager.js";
import { registerRemotePairingIpc } from "./remote-pairing.js";

const { handlers } = vi.hoisted(() => ({ handlers: new Map<string, (...args: unknown[]) => unknown>() }));
vi.mock("electron", () => ({
	BrowserWindow: { getAllWindows: () => [] },
	ipcMain: {
		handle: (name: string, handler: (...args: unknown[]) => unknown) => handlers.set(name, handler),
		removeHandler: (name: string) => handlers.delete(name),
	},
}));

it("routes a device edit grant through preload, treating only a literal true as consent and removing the handler on teardown", async () => {
	const setFileManagement = vi.fn(async (id: string, fileManagement: boolean) => ({
		devices: [{ id, fileManagement }],
	}));
	const setFileWrite = vi.fn(async (id: string, fileWrite: boolean) => ({ devices: [{ id, fileWrite }] }));
	const setProjectManagement = vi.fn(async (id: string, projectManagement: boolean) => ({
		devices: [{ id, projectManagement }],
	}));
	const setApprovals = vi.fn(async (id: string, approvals: boolean) => ({ devices: [{ id, approvals }] }));
	const dispose = registerRemotePairingIpc({
		setApprovals,
		setFileWrite,
		setFileManagement,
		setProjectManagement,
		onStateChanged: () => () => {},
	} as unknown as DesktopRemoteAccessManager);
	const invoke = async (channel: string, ...args: unknown[]) => handlers.get(channel)?.({}, ...args);
	const api = createRemotePairingApi({ invoke } as Pick<IpcRenderer, "invoke" | "on" | "removeListener">);
	try {
		await expect(api.setApprovals("phone", true)).resolves.toEqual({ devices: [{ id: "phone", approvals: true }] });
		await expect(invoke("astravia:remote-pairing:set-approvals", "phone", "true")).resolves.toEqual({
			devices: [{ id: "phone", approvals: false }],
		});
		await expect(api.setProjectManagement("phone", true)).resolves.toEqual({
			devices: [{ id: "phone", projectManagement: true }],
		});
		await expect(invoke("astravia:remote-pairing:set-project-management", "phone", "true")).resolves.toEqual({
			devices: [{ id: "phone", projectManagement: false }],
		});
		await expect(api.setFileManagement("phone", true)).resolves.toEqual({
			devices: [{ id: "phone", fileManagement: true }],
		});
		await expect(invoke("astravia:remote-pairing:set-file-management", "phone", "true")).resolves.toEqual({
			devices: [{ id: "phone", fileManagement: false }],
		});
		await expect(api.setFileWrite("phone", true)).resolves.toEqual({ devices: [{ id: "phone", fileWrite: true }] });
		await expect(invoke("astravia:remote-pairing:set-file-write", "phone", "true")).resolves.toEqual({
			devices: [{ id: "phone", fileWrite: false }],
		});
		await expect(api.setFileWrite("phone", false)).resolves.toEqual({ devices: [{ id: "phone", fileWrite: false }] });
	} finally {
		dispose();
	}
	expect(handlers.size).toBe(0);
});

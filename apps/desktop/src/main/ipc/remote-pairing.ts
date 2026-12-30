import { BrowserWindow, ipcMain } from "electron";
import type { DesktopRemoteAccessManager } from "../remote-control/desktop-remote-access-manager.js";

const CHANNELS = {
	GET_STATE: "astravia:remote-pairing:get-state",
	CREATE_INVITE: "astravia:remote-pairing:create-invite",
	CANCEL_INVITE: "astravia:remote-pairing:cancel-invite",
	SET_CLOUD_ENABLED: "astravia:remote-pairing:set-cloud-enabled",
	APPROVE: "astravia:remote-pairing:approve",
	RESOLVE_ACCOUNT_PAIR: "astravia:remote-pairing:resolve-account-pair",
	REVOKE_DEVICE: "astravia:remote-pairing:revoke-device",
	RENAME_DEVICE: "astravia:remote-pairing:rename-device",
	SET_DESKTOP_CONTROL: "astravia:remote-pairing:set-desktop-control",
	SET_FILE_WRITE: "astravia:remote-pairing:set-file-write",
	SET_FILE_MANAGEMENT: "astravia:remote-pairing:set-file-management",
	SET_PROJECT_MANAGEMENT: "astravia:remote-pairing:set-project-management",
	SET_APPROVALS: "astravia:remote-pairing:set-approvals",
	SET_RELAY: "astravia:remote-pairing:set-relay",
	TEST_RELAY: "astravia:remote-pairing:test-relay",
} as const;

/** Pushed to every window whenever the pairing state changes. */
const STATE_CHANGED = "astravia:remote-pairing:state-changed";

function asString(value: unknown): string {
	return typeof value === "string" ? value : "";
}

export type ResolveAccountPairRequest = (
	requestId: string,
	approved: boolean,
) => Promise<{ ok: boolean; error?: string }>;

export function registerRemotePairingIpc(
	manager: DesktopRemoteAccessManager,
	resolveAccountPairRequest?: ResolveAccountPairRequest,
): () => void {
	ipcMain.handle(CHANNELS.GET_STATE, () => manager.getState());
	ipcMain.handle(CHANNELS.CREATE_INVITE, () => manager.createInvite());
	ipcMain.handle(CHANNELS.CANCEL_INVITE, () => manager.cancelInvite());
	ipcMain.handle(CHANNELS.SET_CLOUD_ENABLED, (_event, enabled: unknown) => manager.setCloudEnabled(enabled === true));
	ipcMain.handle(CHANNELS.APPROVE, (_event, id: unknown, allow: unknown) =>
		manager.approvePairing(asString(id), allow === true),
	);
	ipcMain.handle(CHANNELS.RESOLVE_ACCOUNT_PAIR, (_event, requestId: unknown, allow: unknown) =>
		resolveAccountPairRequest
			? resolveAccountPairRequest(asString(requestId), allow === true)
			: Promise.resolve({ ok: false, error: "unavailable" }),
	);
	ipcMain.handle(CHANNELS.REVOKE_DEVICE, (_event, id: unknown) => manager.revokeDevice(asString(id)));
	ipcMain.handle(CHANNELS.RENAME_DEVICE, (_event, id: unknown, name: unknown) =>
		manager.renameDevice(asString(id), asString(name)),
	);
	ipcMain.handle(CHANNELS.SET_APPROVALS, (_event, id: unknown, enabled: unknown) =>
		manager.setApprovals(asString(id), enabled === true),
	);
	ipcMain.handle(CHANNELS.SET_PROJECT_MANAGEMENT, (_event, id: unknown, enabled: unknown) =>
		manager.setProjectManagement(asString(id), enabled === true),
	);
	ipcMain.handle(CHANNELS.SET_FILE_MANAGEMENT, (_event, id: unknown, enabled: unknown) =>
		manager.setFileManagement(asString(id), enabled === true),
	);
	ipcMain.handle(CHANNELS.SET_FILE_WRITE, (_event, id: unknown, enabled: unknown) =>
		manager.setFileWrite(asString(id), enabled === true),
	);
	ipcMain.handle(CHANNELS.SET_DESKTOP_CONTROL, (_event, id: unknown, enabled: unknown) =>
		manager.setDesktopControl(asString(id), enabled === true),
	);
	ipcMain.handle(CHANNELS.SET_RELAY, (_event, url: unknown) =>
		manager.setRelayBaseUrl(typeof url === "string" ? url : undefined),
	);
	ipcMain.handle(CHANNELS.TEST_RELAY, (_event, url: unknown) => manager.testRelay(asString(url)));
	const stopPushing = manager.onStateChanged((state) => {
		for (const window of BrowserWindow.getAllWindows()) {
			if (!window.isDestroyed()) window.webContents.send(STATE_CHANGED, state);
		}
	});
	return () => {
		stopPushing();
		for (const channel of Object.values(CHANNELS)) ipcMain.removeHandler(channel);
	};
}

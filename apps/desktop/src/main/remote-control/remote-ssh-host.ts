import { getDesktopCredentialVault } from "../credentials/desktop-credential-vault.js";
import { getDesktopProjectService } from "../projects/project-service-instance.js";
import { getSshPortForwardService } from "../ssh/port-forward-service.js";
import { probeSshHost } from "../ssh/ssh-host-probe.js";
import { getSshHostService } from "../ssh/ssh-host-service-instance.js";
import { sshCredentialRef } from "../ssh/ssh-prompt-service.js";
import { getSshHost, getSshHostStatus } from "../ssh/ssh-runtime.js";
import { getMainWindow } from "../window-manager.js";
import { remoteSsh } from "./remote-ssh.js";
import { confirmSshChange } from "./remote-ssh-window.js";

export function createRemoteSsh() {
	const kinds = ["password", "passphrase"] as const;
	const handle = remoteSsh({
		hosts: getSshHostService(),
		projects: getDesktopProjectService(),
		forwards: getSshPortForwardService(),
		currentHost: getSshHost,
		status: getSshHostStatus,
		hasCredentials: (id) => kinds.some((kind) => getDesktopCredentialVault().has(sshCredentialRef(id, kind))),
		removeCredentials: (id) => {
			for (const kind of kinds) getDesktopCredentialVault().remove(sshCredentialRef(id, kind));
		},
		test: async (id, signal) => (await probeSshHost(id, signal)).ok,
		confirm: confirmSshChange,
	});
	return (payload: unknown, allowed: () => boolean, signal: AbortSignal) => {
		const window = getMainWindow();
		return handle(
			payload,
			() =>
				!!window &&
				getMainWindow() === window &&
				!window.isDestroyed() &&
				!window.webContents.isDestroyed() &&
				allowed(),
			signal,
		);
	};
}

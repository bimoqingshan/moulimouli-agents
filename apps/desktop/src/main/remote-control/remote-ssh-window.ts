import { dialog } from "electron";
import { mainT } from "../i18n/index.js";
import { getMainWindow, showMainWindow } from "../window-manager.js";
import type { SshApproval } from "./remote-ssh.js";

function describe({ change, host, forward }: SshApproval) {
	const endpoint = (target: string, port?: number) => (port ? `${target}:${port}` : target);
	const current = host
		? mainT("remoteSsh.host", { label: host.label, address: endpoint(host.target, host.port) })
		: "";
	switch (change.action) {
		case "saveHost":
			return mainT(host ? "remoteSsh.update" : "remoteSsh.create", {
				current,
				label: change.label,
				address: endpoint(change.target, change.port),
			});
		case "testHost":
			return mainT("remoteSsh.test", { current });
		case "removeHost":
			return mainT("remoteSsh.remove", { current });
		case "addProject":
			return mainT("remoteSsh.project", {
				current,
				path: change.remotePath,
				name: change.name ?? change.remotePath.split("/").filter(Boolean).at(-1) ?? "/",
			});
		case "closeForward":
			return mainT("remoteSsh.close", { current, remote: change.remotePort, local: forward?.localPort });
		case "retryForward":
		case "openForward": {
			const label = change.action === "openForward" ? change.label : forward?.label;
			const local = change.action === "openForward" ? change.localPort : forward?.localPort;
			return mainT(change.action === "openForward" ? "remoteSsh.open" : "remoteSsh.retry", {
				current,
				remote: change.remotePort,
				local: local ?? mainT("remoteSsh.automatic"),
				label: label ? mainT("remoteSsh.label", { name: label }) : "",
			});
		}
	}
}

export async function confirmSshChange(approval: SshApproval, signal: AbortSignal) {
	const window = getMainWindow();
	if (!window || window.isDestroyed() || signal.aborted || showMainWindow() !== window) return false;
	const response = await dialog.showMessageBox(window, {
		type: "warning",
		message: mainT("remoteSsh.confirm"),
		detail: describe(approval),
		buttons: [mainT("remoteSsh.deny"), mainT("remoteSsh.allow")],
		defaultId: 0,
		cancelId: 0,
		noLink: true,
		signal,
	});
	return response.response === 1 && !signal.aborted && window === getMainWindow() && !window.isDestroyed();
}

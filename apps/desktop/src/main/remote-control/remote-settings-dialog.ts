import type { RemoteAutomationNotificationsRequest, RemoteKnowledgeSettingsRequest } from "@astravia/remote-control";
import { dialog } from "electron";
import { mainT } from "../i18n/index.js";

async function confirm(message: string, detail: string, signal: AbortSignal) {
	if (signal.aborted) return false;
	const answer = await dialog.showMessageBox({
		type: "warning",
		message,
		detail,
		buttons: [mainT("remote.declineClone"), mainT("remote.settingsAllow")],
		cancelId: 0,
		defaultId: 0,
		noLink: true,
		signal,
	});
	return !signal.aborted && answer.response === 1;
}

export async function confirmSessionTerminal(phone: string | undefined, cwd: string, signal: AbortSignal) {
	if (!phone) return false;
	return confirm(
		mainT("remote.terminalTitle"),
		mainT("remote.terminalDetail", { phone: phone.replaceAll(/[\r\n]/g, " "), cwd }),
		signal,
	);
}

export function confirmKnowledgeSettings(
	change: Exclude<RemoteKnowledgeSettingsRequest, { action: "get" }>,
	signal: AbortSignal,
) {
	if (change.action === "test") return confirm(mainT("remote.knowledgeTest"), change.modelKey, signal);
	return confirm(
		mainT("remote.knowledgeSave"),
		mainT("remote.knowledgeChange", {
			state: mainT(change.enabled ? "remote.on" : "remote.off"),
			model: change.modelKey || mainT("remote.unset"),
			reasoning: change.reasoningLevel || mainT("remote.unset"),
			interval: change.intervalMinutes
				? mainT("remote.minutes", { minutes: change.intervalMinutes })
				: mainT("remote.off"),
			concurrency: change.concurrency,
		}),
		signal,
	);
}

export function confirmAutomationNotifications(
	task: string,
	change: RemoteAutomationNotificationsRequest,
	names: readonly string[],
	signal: AbortSignal,
) {
	if (change.action === "get")
		return confirm(mainT("remote.readNotifications"), mainT("remote.readTemplate", { task }), signal);
	const notification = change.notification;
	const destinations = mainT("remote.recipients", {
		task,
		claw: mainT(change.notifyClaw ? "remote.on" : "remote.off"),
		targets: names.length ? names.join(", ") : mainT("remote.off"),
	});
	const details = notification
		? mainT("remote.delivery", { when: mainT(`remote.${notification.when}`), template: notification.template })
		: "";
	return confirm(mainT("remote.saveNotifications"), [destinations, details].filter(Boolean).join("\n"), signal);
}

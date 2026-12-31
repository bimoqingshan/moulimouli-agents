import type {
	RemoteAutomationNotifications,
	RemoteAutomationNotificationsRequest,
	RemoteAutomationNotificationsResult,
} from "@astravia/remote-control";
import { isAutomationNotification, type ScheduledTask } from "../../shared/automation.js";
import type { SchedulerService } from "../scheduler/scheduler-service.js";
import type { WebhookEndpointPublic } from "../webhook/types.js";
import { automationId, automationRevision, mapSchedulerError } from "./remote-automations.js";
import { RemoteOperationError } from "./remote-error-mapping.js";

type Endpoint = Pick<WebhookEndpointPublic, "id" | "name" | "enabled" | "updatedAt">;
interface Host {
	readonly scheduler: Pick<SchedulerService, "getTask" | "updateTask">;
	readonly endpoints: () => readonly Endpoint[];
	readonly confirm: (
		taskName: string,
		request: RemoteAutomationNotificationsRequest,
		recipients: readonly string[],
		signal: AbortSignal,
	) => Promise<boolean>;
}

function invalid(): never {
	throw new RemoteOperationError("invalid_frame", "Invalid notification settings");
}
function readRequest(raw: unknown): RemoteAutomationNotificationsRequest {
	if (!raw || typeof raw !== "object" || Array.isArray(raw)) return invalid();
	const data = raw as Record<string, unknown>;
	const { action, notifyClaw, notification } = data;
	const id = automationId(data);
	if (action === "get" && Object.keys(data).every((key) => key === "action" || key === "id")) return { action, id };
	if (
		action !== "save" ||
		typeof notifyClaw !== "boolean" ||
		Object.keys(data).some((key) => !["action", "id", "updatedAt", "notification", "notifyClaw"].includes(key))
	)
		return invalid();
	if (
		notification !== null &&
		(!isAutomationNotification(notification) ||
			notification.template.length > 8192 ||
			new Set(notification.webhookIds).size !== notification.webhookIds.length)
	)
		return invalid();
	return { action, id, updatedAt: automationRevision(data.updatedAt), notifyClaw, notification };
}
function present(task: ScheduledTask, endpoints: readonly Endpoint[]): RemoteAutomationNotifications {
	const configured = task.notification;
	return {
		id: task.id,
		updatedAt: task.updatedAt,
		notifyClaw: task.notifyClaw === true,
		notification: configured
			? { webhookIds: [...new Set(configured.webhookIds)], when: configured.when, template: configured.template }
			: null,
		webhooks: endpoints.map(({ id, name, enabled }) => ({ id, name, enabled })),
	};
}

class DestinationChanged extends Error {}

export function remoteAutomationNotifications(host: Host) {
	return async (
		raw: unknown,
		allowed: () => boolean,
		signal: AbortSignal,
	): Promise<RemoteAutomationNotificationsResult> => {
		const input = readRequest(raw);
		const task = await host.scheduler.getTask(input.id).catch(mapSchedulerError);
		if (!allowed()) return { status: "cancelled" };
		if (input.action === "get") {
			// Legacy task summaries intentionally omit templates. Only this explicit read can disclose one.
			if (!task.notification) return { status: "ready", settings: present(task, host.endpoints()) };
			if (!(await host.confirm(task.name, input, [], signal)) || !allowed()) return { status: "cancelled" };
			const current = await host.scheduler.getTask(input.id).catch(mapSchedulerError);
			if (!allowed()) return { status: "cancelled" };
			if (current.updatedAt !== task.updatedAt) return { status: "conflict" };
			return { status: "ready", settings: present(current, host.endpoints()) };
		}
		if (task.updatedAt !== input.updatedAt) return { status: "conflict" };
		const catalog = host.endpoints();
		const selected = (input.notification?.webhookIds ?? []).map((id) => catalog.find((item) => item.id === id));
		const recipients: Endpoint[] = [];
		for (const item of selected) {
			if (!item || (!item.enabled && !task.notification?.webhookIds.includes(item.id)))
				return { status: "conflict" };
			recipients.push(item);
		}
		if (
			!(await host.confirm(
				task.name,
				input,
				recipients.map((item) => item.name),
				signal,
			)) ||
			!allowed()
		)
			return { status: "cancelled" };
		try {
			const updated = await host.scheduler.updateTask(
				input.id,
				{
					notifyClaw: input.notifyClaw,
					notification: input.notification,
				},
				input.updatedAt,
				() => {
					if (!allowed()) throw new RemoteOperationError("forbidden", "Phone disconnected");
					const latest = host.endpoints();
					for (const target of recipients) {
						const endpoint = latest.find((item) => item.id === target.id);
						if (
							!endpoint ||
							endpoint.updatedAt !== target.updatedAt ||
							endpoint.enabled !== target.enabled ||
							endpoint.name !== target.name
						)
							throw new DestinationChanged();
					}
				},
			);
			return { status: "saved", settings: present(updated, host.endpoints()) };
		} catch (error) {
			if (
				error instanceof DestinationChanged ||
				(error && typeof error === "object" && "code" in error && error.code === "SCHEDULER_TASK_CHANGED")
			)
				return { status: "conflict" };
			mapSchedulerError(error);
		}
	};
}

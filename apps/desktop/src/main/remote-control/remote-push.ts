import { sha256Hex } from "@astravia/remote-control";
import { getCloudBridge } from "../cloud-bridge.js";
import type { RemoteControlDeviceRecord } from "../config/desktop-config-store.js";
import type { DesktopPlanReviewBroker } from "../conversations/plan-review-broker.js";
import type { DesktopUserQuestionBroker } from "../conversations/user-question-broker.js";
import type { getSharedRuntime } from "../runtime.js";
import { RemoteOperationError } from "./remote-error-mapping.js";
import { keyForPath } from "./remote-transcript.js";

export type PushSettings = NonNullable<RemoteControlDeviceRecord["push"]>;
export type RemoteAlert = { kind: "waiting" | "failed" | "completed"; sessionId: string } | { kind: "approval" };

export interface RemotePush {
	watch(emit: (alert: RemoteAlert) => void): () => void;
	ready(route: string, platform: PushSettings["platform"]): Promise<boolean>;
	send(route: string, settings: PushSettings, alert: RemoteAlert): Promise<boolean>;
}

export function pushRoute(pairingId: string): string {
	return `pr_${sha256Hex(`moulimouli/push/${pairingId}`).slice(0, 32)}`;
}

export function readPushSettings(payload: unknown): PushSettings | undefined {
	if (payload && typeof payload === "object" && "enabled" in payload) {
		if (payload.enabled === false) return undefined;
		if (
			payload.enabled === true &&
			"platform" in payload &&
			"language" in payload &&
			(payload.platform === "ios" || payload.platform === "android") &&
			(payload.language === "zh" || payload.language === "en")
		)
			return { platform: payload.platform, language: payload.language };
	}
	throw new RemoteOperationError("invalid_frame", "Invalid notification settings");
}

// The session mirror is released when the last phone leaves. These lightweight listeners
// must outlive that mirror, but must never open a session or read a conversation.
export function desktopPush(
	runtime: () => Pick<ReturnType<typeof getSharedRuntime>, "getSessionPath" | "onRunningChanged">,
	questions: Pick<DesktopUserQuestionBroker, "onQuestionAsked">,
	reviews: Pick<DesktopPlanReviewBroker, "onReviewAsked">,
): RemotePush {
	return {
		watch(emit) {
			const host = runtime();
			const waiting = ({ sessionId }: { sessionId: string }) => {
				const path = host.getSessionPath(sessionId);
				if (path) emit({ kind: "waiting", sessionId: keyForPath(path) });
			};
			const stops = [
				host.onRunningChanged((path, running, _, reason) => {
					if (running || !path || (reason !== "agent_end" && reason !== "error")) return;
					emit({ kind: reason === "error" ? "failed" : "completed", sessionId: keyForPath(path) });
				}),
				questions.onQuestionAsked(waiting),
				reviews.onReviewAsked(waiting),
			];
			return () => {
				for (const stop of stops) stop();
			};
		},
		async ready(route, platform) {
			const bridge = getCloudBridge();
			if (!bridge?.isSignedIn()) return false;
			const result = await bridge.requestGateway<{ delivery_enabled?: boolean }>({
				path: `push-tokens/${route}/${platform}`,
				method: "GET",
				timeoutMs: 6000,
			});
			return result.ok && result.data?.delivery_enabled === true;
		},
		async send(route, settings, alert) {
			const bridge = getCloudBridge();
			if (!bridge?.isSignedIn()) return false;
			const response = await bridge.requestGateway({
				path: "remote-alerts",
				method: "POST",
				timeoutMs: 12000,
				body: {
					device_id: route,
					platform: settings.platform,
					language: settings.language,
					kind: alert.kind,
					session_id: alert.kind === "approval" ? "" : alert.sessionId,
				},
			});
			return response.ok;
		},
	};
}

import type { CloudBridge } from "../cloud-bridge.js";
import { getCloudBridge } from "../cloud-bridge.js";
import { getAppLogger } from "../logger.js";

const log = getAppLogger("remote-account-presence");

export interface RemoteAccountPresenceSnapshot {
	readonly deviceId: string;
	readonly deviceName: string;
	readonly osLabel?: string;
	readonly lanEndpoints: readonly string[];
	readonly relayBaseUrl?: string;
	readonly runningSessions: number;
}

export interface RemoteAccountPairResolveResult {
	readonly ok: boolean;
	readonly error?: string;
}

export interface RemoteAccountPresenceOptions {
	readonly getBridge?: () => CloudBridge | null;
	readonly getSnapshot: () => RemoteAccountPresenceSnapshot;
	readonly createInviteUri: () => Promise<string | undefined>;
	readonly heartbeatIntervalMs?: number;
}

const DEFAULT_HEARTBEAT_INTERVAL_MS = 45_000;
const HEARTBEAT_TIMEOUT_MS = 10_000;
const OFFLINE_TIMEOUT_MS = 3_000;

/**
 * Reports this signed-in desktop's online presence to `/api/v1/remote-devices/*`
 * so phones signed into the same MouliMouli account can discover and request
 * one-tap pairing without scanning a QR code.
 */
export class RemoteAccountPresence {
	private readonly getBridge: () => CloudBridge | null;
	private readonly intervalMs: number;
	private timer: ReturnType<typeof setInterval> | undefined;
	private stopped = false;

	constructor(private readonly options: RemoteAccountPresenceOptions) {
		this.getBridge = options.getBridge ?? getCloudBridge;
		this.intervalMs = options.heartbeatIntervalMs ?? DEFAULT_HEARTBEAT_INTERVAL_MS;
	}

	start(): void {
		if (this.timer) return;
		this.stopped = false;
		void this.beat();
		this.timer = setInterval(() => {
			void this.beat();
		}, this.intervalMs);
		(this.timer as { unref?: () => void }).unref?.();
	}

	async beat(): Promise<boolean> {
		if (this.stopped) return false;
		const bridge = this.getBridge();
		if (!bridge || !bridge.isSignedIn()) return false;
		const snap = this.options.getSnapshot();
		if (!snap.deviceId || !snap.deviceName) return false;
		try {
			const res = await bridge.requestGateway({
				path: "remote-devices/heartbeat",
				method: "PUT",
				body: {
					device_id: snap.deviceId,
					device_name: snap.deviceName,
					os_label: snap.osLabel ?? "",
					lan_endpoints: [...snap.lanEndpoints],
					relay_base_url: snap.relayBaseUrl ?? "",
					running_sessions: Math.max(0, snap.runningSessions),
				},
				timeoutMs: HEARTBEAT_TIMEOUT_MS,
			});
			return res.ok;
		} catch (error) {
			log.debug("remote desktop heartbeat failed", {
				error: error instanceof Error ? error.message : String(error),
			});
			return false;
		}
	}

	async stop(): Promise<void> {
		this.stopped = true;
		if (this.timer) {
			clearInterval(this.timer);
			this.timer = undefined;
		}
		const bridge = this.getBridge();
		if (!bridge || !bridge.isSignedIn()) return;
		const { deviceId } = this.options.getSnapshot();
		if (!deviceId) return;
		try {
			await bridge.requestGateway({
				path: `remote-devices/${encodeURIComponent(deviceId)}`,
				method: "DELETE",
				timeoutMs: OFFLINE_TIMEOUT_MS,
			});
		} catch {
			// Best-effort offline notice during quit; TTL expires automatically.
		}
	}

	async resolvePairRequest(requestId: string, approved: boolean): Promise<RemoteAccountPairResolveResult> {
		const id = requestId.trim();
		if (!id) return { ok: false, error: "invalid_request_id" };
		const bridge = this.getBridge();
		if (!bridge || !bridge.isSignedIn()) return { ok: false, error: "not_signed_in" };

		let inviteUri: string | undefined;
		if (approved) {
			inviteUri = (await this.options.createInviteUri())?.trim();
			if (!inviteUri) return { ok: false, error: "invite_unavailable" };
		}

		try {
			const res = await bridge.requestGateway({
				path: `remote-devices/pair-requests/${encodeURIComponent(id)}/resolve`,
				method: "POST",
				body: approved ? { approved: true, invite_uri: inviteUri } : { approved: false },
				timeoutMs: HEARTBEAT_TIMEOUT_MS,
			});
			if (!res.ok) return { ok: false, error: res.message || `http_${res.status}` };
			return { ok: true };
		} catch (error) {
			return { ok: false, error: error instanceof Error ? error.message : String(error) };
		}
	}
}

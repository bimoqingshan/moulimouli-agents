import { afterEach, describe, expect, it, vi } from "vitest";
import type { CloudBridge } from "../cloud-bridge.js";
import { RemoteAccountPresence } from "./remote-account-presence.js";

function fakeBridge(signedIn = true) {
	const requestGateway = vi.fn(async () => ({ ok: true, status: 200, code: 0, message: "", data: {} }));
	const bridge: CloudBridge = {
		fetchRemoteProviders: vi.fn(async () => ({ providers: {} })),
		requestGateway,
		tryRefreshAccessToken: vi.fn(async () => ({ status: "transient" as const })),
		isSignedIn: () => signedIn,
	};
	return { bridge, requestGateway };
}

describe("RemoteAccountPresence", () => {
	afterEach(() => {
		vi.useRealTimers();
	});

	it("does nothing when not signed in", async () => {
		const { bridge, requestGateway } = fakeBridge(false);
		const presence = new RemoteAccountPresence({
			getBridge: () => bridge,
			getSnapshot: () => ({
				deviceId: "mac-1",
				deviceName: "MacBook Pro",
				osLabel: "macOS 15",
				lanEndpoints: ["192.168.1.5:43117"],
				relayBaseUrl: "wss://api.moulimouli.com/remote-relay",
				runningSessions: 1,
			}),
			createInviteUri: async () => "astravia://pair?v=2",
		});

		expect(await presence.beat()).toBe(false);
		await presence.stop();
		expect(requestGateway).not.toHaveBeenCalled();
	});

	it("sends heartbeats on start and interval, and removes presence on stop", async () => {
		vi.useFakeTimers();
		const { bridge, requestGateway } = fakeBridge(true);
		const presence = new RemoteAccountPresence({
			getBridge: () => bridge,
			getSnapshot: () => ({
				deviceId: "mac-1",
				deviceName: "MacBook Pro",
				osLabel: "macOS 15",
				lanEndpoints: ["192.168.1.5:43117"],
				relayBaseUrl: "wss://api.moulimouli.com/remote-relay",
				runningSessions: 2,
			}),
			createInviteUri: async () => "astravia://pair?v=2",
			heartbeatIntervalMs: 10_000,
		});

		presence.start();
		await vi.advanceTimersByTimeAsync(0);
		expect(requestGateway).toHaveBeenCalledTimes(1);
		expect(requestGateway).toHaveBeenNthCalledWith(
			1,
			expect.objectContaining({
				path: "remote-devices/heartbeat",
				method: "PUT",
				body: {
					device_id: "mac-1",
					device_name: "MacBook Pro",
					os_label: "macOS 15",
					lan_endpoints: ["192.168.1.5:43117"],
					relay_base_url: "wss://api.moulimouli.com/remote-relay",
					running_sessions: 2,
				},
			}),
		);

		await vi.advanceTimersByTimeAsync(10_000);
		expect(requestGateway).toHaveBeenCalledTimes(2);

		await presence.stop();
		expect(requestGateway).toHaveBeenLastCalledWith(
			expect.objectContaining({
				path: "remote-devices/mac-1",
				method: "DELETE",
			}),
		);
	});

	it("approves and rejects pair requests through the gateway", async () => {
		const { bridge, requestGateway } = fakeBridge(true);
		const createInviteUri = vi.fn(async () => "astravia://pair?v=2&id=abc");
		const presence = new RemoteAccountPresence({
			getBridge: () => bridge,
			getSnapshot: () => ({
				deviceId: "mac-1",
				deviceName: "MacBook Pro",
				lanEndpoints: [],
				runningSessions: 0,
			}),
			createInviteUri,
		});

		const approved = await presence.resolvePairRequest("prq_123", true);
		expect(approved).toEqual({ ok: true });
		expect(createInviteUri).toHaveBeenCalledTimes(1);
		expect(requestGateway).toHaveBeenCalledWith(
			expect.objectContaining({
				path: "remote-devices/pair-requests/prq_123/resolve",
				method: "POST",
				body: { approved: true, invite_uri: "astravia://pair?v=2&id=abc" },
			}),
		);

		const rejected = await presence.resolvePairRequest("prq_456", false);
		expect(rejected).toEqual({ ok: true });
		expect(requestGateway).toHaveBeenLastCalledWith(
			expect.objectContaining({
				path: "remote-devices/pair-requests/prq_456/resolve",
				method: "POST",
				body: { approved: false },
			}),
		);
	});

	it("returns failure when invite creation yields nothing", async () => {
		const { bridge, requestGateway } = fakeBridge(true);
		const presence = new RemoteAccountPresence({
			getBridge: () => bridge,
			getSnapshot: () => ({
				deviceId: "mac-1",
				deviceName: "MacBook Pro",
				lanEndpoints: [],
				runningSessions: 0,
			}),
			createInviteUri: async () => undefined,
		});

		const res = await presence.resolvePairRequest("prq_789", true);
		expect(res).toEqual({ ok: false, error: "invite_unavailable" });
		expect(requestGateway).not.toHaveBeenCalled();
	});
});

import { describe, expect, it } from "vitest";
import {
	decodeRemoteFrame,
	decodeSessionFrame,
	encodeRemoteFrame,
	generateIdentityKeyPair,
	parseRemoteFrame,
	RemoteProtocolError,
	toBase64Url,
} from "../src/index.js";

const identity = toBase64Url(generateIdentityKeyPair().publicKey);
const ephemeral = toBase64Url(generateIdentityKeyPair().publicKey);

const hello = {
	type: "hello",
	protocolVersion: 2,
	role: "mobile",
	deviceId: "phone-1",
	deviceName: "Test phone",
	connectionId: "conn-1",
	capabilities: { chat: true, sessionRead: true },
	identityKey: identity,
	ephemeralKey: ephemeral,
} as const;

describe("remote protocol v2", () => {
	it("round-trips a hello frame as newline-delimited JSON", () => {
		expect(parseRemoteFrame(encodeRemoteFrame(hello))).toEqual(hello);
	});

	it("rejects protocol v1 handshakes and unknown methods at the boundary", () => {
		expect(() => decodeRemoteFrame({ ...hello, protocolVersion: 1 })).toThrow(RemoteProtocolError);
		expect(() => decodeRemoteFrame({ type: "request", requestId: "r1", method: "shell.exec" })).toThrow(
			RemoteProtocolError,
		);
	});

	it("accepts the upload, model and session management requests", () => {
		for (const method of [
			"session.upload",
			"session.search",
			"session.tags",
			"session.queue",
			"session.versions",
			"session.versions.change",
			"session.queue.draft",
			"team.members.update",
			"team.manage",
			"team.session.upload",
			"batch.create",
			"batch.options",
			"batch.update",
			"batch.recover",
			"automation.update",
			"automation.history",
			"automation.project.history",
			"approval.list",
			"push.configure",
			"approval.respond",
			"model.list",
			"skill.list",
			"session.configure",
			"session.rename",
			"session.pin",
			"session.delete",
			"file.list",
			"file.stat",
			"file.read",
			"file.references",
			"session.goal",
			"knowledge.batch",
			"session.prompt.recalled",
			"automation.bind",
			"automation.abort",
			"knowledge.records",
			"session.timeline",
			"session.export",
			"knowledge.settings",
			"automation.notifications",
			"desktop.integrations",
			"session.terminal",
			"session.diagnostics",
			"desktop.ssh",
			"session.agents",
			"session.agent.create",
			"automation.models",
			"automation.preview",
			"automation.dedicate",
			"automation.latest",
			"automation.retarget",
			"session.task.output",
			"file.manage",
			"file.edit",
			"file.save",
			"project.git.diff",
			"project.catalog",
			"project.manage",
			"project.git.branches",
			"project.git.change",
			"screen.subscribe",
			"tool.result",
			"action.run",
			"plugin.views",
			"plugin.asset",
			"tool.call",
			"plugin.call",
		]) {
			expect(decodeRemoteFrame({ type: "request", requestId: "r1", method, sessionId: "s1" })).toMatchObject({
				method,
			});
		}
	});

	it("requires well-formed X25519 keys in the handshake", () => {
		expect(() => decodeRemoteFrame({ ...hello, identityKey: "short" })).toThrow(RemoteProtocolError);
		expect(() => decodeRemoteFrame({ ...hello, ephemeralKey: `${ephemeral}=` })).toThrow(RemoteProtocolError);
		expect(() =>
			decodeRemoteFrame({
				type: "hello_ack",
				protocolVersion: 2,
				connectionId: "conn-1",
				peerDeviceId: "desktop-1",
				peerIdentityKey: identity,
				peerEphemeralKey: "not-a-key",
			}),
		).toThrow(RemoteProtocolError);
	});

	it("validates sealed envelopes without looking inside", () => {
		const nonce = "A".repeat(32);
		expect(decodeRemoteFrame({ type: "sealed", nonce, ciphertext: "abc_-123" })).toEqual({
			type: "sealed",
			nonce,
			ciphertext: "abc_-123",
		});
		expect(() => decodeRemoteFrame({ type: "sealed", nonce: "A".repeat(31), ciphertext: "abc" })).toThrow(
			RemoteProtocolError,
		);
		expect(() => decodeRemoteFrame({ type: "sealed", nonce, ciphertext: "not base64!" })).toThrow(
			RemoteProtocolError,
		);
	});

	it("refuses handshake frames inside a sealed envelope", () => {
		expect(() => decodeSessionFrame(hello)).toThrow(RemoteProtocolError);
		expect(decodeSessionFrame({ type: "ack", sequence: 3 })).toEqual({ type: "ack", sequence: 3 });
	});

	it("accepts the screen status event and still rejects unknown event names", () => {
		expect(decodeRemoteFrame({ type: "event", eventId: "e1", sequence: 1, name: "screen.status" })).toMatchObject({
			name: "screen.status",
		});
		expect(decodeRemoteFrame({ type: "event", eventId: "e2", sequence: 2, name: "screen.cursor" })).toMatchObject({
			name: "screen.cursor",
		});
		expect(decodeRemoteFrame({ type: "event", eventId: "e3", sequence: 3, name: "plugin.views" })).toMatchObject({
			name: "plugin.views",
		});
		expect(decodeSessionFrame({ type: "event", eventId: "e4", sequence: 4, name: "automation.changed" })).toEqual({
			type: "event",
			eventId: "e4",
			sequence: 4,
			name: "automation.changed",
		});
		expect(
			decodeRemoteFrame({
				...hello,
				capabilities: { chat: true, sessionRead: true, pluginViews: true },
			}),
		).toMatchObject({ capabilities: { pluginViews: true } });
		expect(() => decodeRemoteFrame({ type: "event", eventId: "e1", sequence: 1, name: "screen.frame" })).toThrow(
			RemoteProtocolError,
		);
	});

	it("requires explicit boolean capabilities for optional remote requests", () => {
		const capabilities = {
			...hello.capabilities,
			sessionSearch: true,
			advancedSearch: true,
			sessionTags: true,
			sessionQueue: true,
			projectManagement: true,
			fileReferences: true,
			goalMode: true,
			knowledgeBatch: true,
			queueAttachments: true,
			automationAbort: true,
			knowledgeRecords: true,
			messageDeletion: true,
			sessionTimeline: true,
			sessionExport: true,
			sessionExportHtml: true,
			knowledgeSettings: true,
			automationNotifications: true,
			desktopIntegrations: true,
			sessionTerminal: true,
			sessionDiagnostics: true,
			desktopSsh: true,
			automationBinding: true,
			sessionAgents: true,
			automationModels: true,
			automationCalendar: true,
			automationAgents: true,
			automationDedicated: true,
			automationLatest: true,
			automationRetarget: true,
			automationEvents: true,
			automationProjectHistory: true,
			automationCron: true,
			taskOutput: true,
			fileManagement: true,
			messageVersions: true,
			queueEditing: true,
			batchConfiguration: true,
			fileWrite: true,
			gitDiff: true,
		};
		expect(parseRemoteFrame(encodeRemoteFrame({ ...hello, capabilities }))).toMatchObject({ capabilities });
		for (const invalid of [
			{ sessionSearch: "yes" },
			{ sessionTags: "yes" },
			{ advancedSearch: 1 },
			{ sessionQueue: 1 },
			{ projectManagement: 1 },
			{ fileReferences: 1 },
			{ goalMode: 1 },
			{ knowledgeBatch: 1 },
			{ queueAttachments: 1 },
			{ automationAbort: 1 },
			{ knowledgeRecords: 1 },
			{ messageDeletion: 1 },
			{ sessionTimeline: 1 },
			{ sessionExport: 1 },
			{ sessionExportHtml: 1 },
			{ knowledgeSettings: 1 },
			{ automationNotifications: 1 },
			{ desktopIntegrations: 1 },
			{ sessionTerminal: 1 },
			{ sessionDiagnostics: 1 },
			{ desktopSsh: 1 },
			{ automationBinding: 1 },
			{ sessionAgents: 1 },
			{ automationModels: 1 },
			{ automationCalendar: 1 },
			{ automationAgents: 1 },
			{ automationDedicated: 1 },
			{ automationLatest: 1 },
			{ automationRetarget: 1 },
			{ automationEvents: 1 },
			{ automationProjectHistory: 1 },
			{ automationCron: 1 },
			{ taskOutput: 1 },
			{ fileManagement: 1 },
			{ messageVersions: 1 },
			{ queueEditing: 1 },
			{ batchConfiguration: 1 },
			{ sessionQueue: null },
			{ fileWrite: 1 },
			{ gitDiff: "true" },
		]) {
			expect(() => decodeRemoteFrame({ ...hello, capabilities: { ...capabilities, ...invalid } })).toThrow(
				RemoteProtocolError,
			);
		}
	});

	it("negotiates chunked uploads only with a boolean capability", () => {
		const capabilities = { ...hello.capabilities, chunkedUploads: true };
		expect(decodeRemoteFrame({ ...hello, capabilities })).toMatchObject({ capabilities });
		for (const chunkedUploads of [1, "true", null]) {
			expect(() => decodeRemoteFrame({ ...hello, capabilities: { ...capabilities, chunkedUploads } })).toThrow(
				RemoteProtocolError,
			);
		}
	});

	it("requires positive event sequences", () => {
		expect(() => decodeRemoteFrame({ type: "event", eventId: "e1", sequence: 0, name: "session.state" })).toThrow(
			RemoteProtocolError,
		);
	});

	it("requires failed responses to carry a structured error", () => {
		expect(() => decodeRemoteFrame({ type: "response", requestId: "r1", success: false })).toThrow(
			RemoteProtocolError,
		);
		expect(() =>
			decodeRemoteFrame({
				type: "response",
				requestId: "r1",
				success: false,
				error: { code: "made_up", message: "x", retryable: false },
			}),
		).toThrow(RemoteProtocolError);
	});

	it("accepts the file errors only file requests answer with", () => {
		for (const code of ["forbidden", "too_large", "file_changed"]) {
			expect(
				decodeRemoteFrame({
					type: "response",
					requestId: "r1",
					success: false,
					error: { code, message: "x", retryable: false },
				}),
			).toMatchObject({ error: { code } });
		}
	});

	it("accepts the relay-owned frames", () => {
		expect(decodeRemoteFrame({ type: "peer_status", online: true })).toEqual({ type: "peer_status", online: true });
		expect(
			decodeRemoteFrame({
				type: "pairing_pending",
				connectionId: "conn-1",
				peerDeviceId: "desktop-1",
				peerIdentityKey: identity,
			}),
		).toMatchObject({ type: "pairing_pending" });
	});
});

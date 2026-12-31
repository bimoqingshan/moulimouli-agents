import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import * as AjvModule from "ajv/dist/2020.js";
import { describe, expect, it } from "vitest";

const schema = JSON.parse(readFileSync(resolve(__dirname, "../schemas/remote-frame.schema.json"), "utf8"));
const AjvConstructor = (
	AjvModule as unknown as {
		readonly default: new (options: {
			readonly strict: boolean;
		}) => {
			compile(schema: unknown): (value: unknown) => boolean;
		};
	}
).default;
const validate = new AjvConstructor({ strict: true }).compile(schema);

describe("remote control JSON Schema", () => {
	it("accepts the language-neutral hello contract", () => {
		expect(
			validate({
				type: "hello",
				protocolVersion: 2,
				role: "mobile",
				deviceId: "mobile-1",
				deviceName: "Phone",
				capabilities: { chat: true, sessionRead: true },
				connectionId: "connection-1",
				identityKey: "A".repeat(43),
				ephemeralKey: "B".repeat(43),
			}),
		).toBe(true);
	});

	it("rejects protocol v1 handshakes and plaintext frames with unknown types", () => {
		expect(
			validate({
				type: "hello",
				protocolVersion: 1,
				role: "mobile",
				deviceId: "mobile-1",
				deviceName: "Phone",
				capabilities: { chat: true, sessionRead: true },
				connectionId: "connection-1",
			}),
		).toBe(false);
		expect(validate({ type: "sealed", nonce: "C".repeat(32), ciphertext: "abc" })).toBe(true);
		expect(validate({ type: "sealed", nonce: "C".repeat(32), ciphertext: "a b" })).toBe(false);
	});

	it("lists the same request methods the TypeScript and Swift readers accept", () => {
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
			"knowledge.upload",
			"session.plan.respond",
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
			expect(validate({ type: "request", requestId: "r1", method, sessionId: "s1", payload: {} })).toBe(true);
		}
	});

	it("accepts the screen capability and the screen status event", () => {
		expect(
			validate({
				type: "hello",
				protocolVersion: 2,
				role: "mobile",
				deviceId: "mobile-1",
				deviceName: "Phone",
				capabilities: {
					chat: true,
					sessionRead: true,
					screen: true,
					pluginViews: true,
					automationEvents: true,
					automationProjectHistory: true,
					automationCron: true,
					chunkedUploads: true,
					sessionSearch: true,
					advancedSearch: true,
					sessionTags: true,
					sessionQueue: true,
					fileWrite: true,
					gitDiff: true,
					activity: true,
					knowledge: true,
					batchConfiguration: true,
					sessionTerminal: true,
					sessionDiagnostics: true,
					desktopSsh: true,
				},
				connectionId: "connection-1",
				identityKey: "A".repeat(43),
				ephemeralKey: "B".repeat(43),
			}),
		).toBe(true);
		expect(validate({ type: "event", eventId: "e1", sequence: 1, name: "screen.status", payload: {} })).toBe(true);
		expect(validate({ type: "event", eventId: "e2", sequence: 2, name: "plugin.views", payload: {} })).toBe(true);
		expect(validate({ type: "event", eventId: "e4", sequence: 4, name: "automation.changed" })).toBe(true);
		expect(validate({ type: "event", eventId: "e3", sequence: 3, name: "device.revoked", payload: {} })).toBe(true);
	});

	it("rejects authority-expanding unknown fields", () => {
		expect(validate({ type: "ack", sequence: 1, execute: "anything" })).toBe(false);
	});
});

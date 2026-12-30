import type { WebContents } from "electron";
import { afterEach, describe, expect, it, vi } from "vitest";
import { ActionApprovalBroker } from "../app-actions/approval-broker.js";
import { DesktopMcpElicitationBroker } from "../conversations/mcp-elicitation-broker.js";
import { DesktopSandboxAuthorizationBroker } from "../conversations/sandbox-authorization-broker.js";
import { RemoteApprovalInbox } from "./remote-approvals.js";

vi.mock("../window-manager.js", () => ({ showMainWindow: vi.fn() }));
vi.mock("../logger.js", () => ({ getAppLogger: () => ({ info: vi.fn(), warn: vi.fn() }) }));

function setup() {
	const send = vi.fn();
	const actions = new ActionApprovalBroker({
		send,
		isDestroyed: () => false,
		on: vi.fn(),
		removeListener: vi.fn(),
	} as unknown as WebContents);
	const mcp = new DesktopMcpElicitationBroker();
	const sandbox = new DesktopSandboxAuthorizationBroker();
	const resolved = vi.fn();
	mcp.setPresenter({ present: vi.fn(), resolved });
	sandbox.setPresenter({ present: vi.fn(), resolved });
	const inbox = new RemoteApprovalInbox(sandbox, mcp, actions);
	const changed = vi.fn();
	inbox.onChanged(changed);
	return { inbox, mcp, sandbox, actions, send, resolved, changed };
}

const lookup = () => ({ sessionId: "sid", sessionTitle: "Report" });
const context = { serverName: "server", method: "elicitation/create" as const, round: 1, sessionId: "live" };
const action = {
	title: "Project",
	summary: "Create",
	actionId: "projects.manage",
	approvalPresentation: "projects.create",
	permission: "write",
	input: { operation: "create", name: "A" },
};

afterEach(() => vi.useRealTimers());

describe("remote approvals", () => {
	it("rejects invalid answers without consuming a pending form and resolves it only once", async () => {
		const { inbox, mcp, resolved, changed } = setup();
		const request = mcp.handle(
			{
				message: "Options",
				requestedSchema: {
					type: "object",
					required: ["count"],
					properties: {
						count: { type: "integer", minimum: 1 },
						flags: { type: "array", items: { type: "string", enum: ["a", "b"] } },
					},
				},
			},
			context,
		);
		const item = inbox.list(lookup).items[0];
		expect(item.fields?.map((field) => field.kind)).toEqual(["integer", "multi-select"]);
		const data = { requestId: item.requestId, kind: "mcp", decision: "allow_once" };
		for (const content of [
			{},
			{ count: 0 },
			{ count: 1.2 },
			{ count: 2, flags: ["other"] },
			{ count: 3, extra: true },
		]) {
			expect(() => inbox.respond(lookup, "sid", { ...data, content })).toThrow();
		}
		const content = { count: 2, flags: ["b"] };
		expect(inbox.respond(lookup, "sid", { ...data, content })).toEqual({ responded: true });
		await expect(request).resolves.toEqual({ action: "accept", content });
		expect(mcp.respond(item.requestId, { action: "decline" })).toBe("missing");
		expect(resolved).toHaveBeenCalledOnce();
		expect(changed.mock.calls).toEqual([[true], [false]]);
		expect(inbox.list(lookup).items).toEqual([]);
	});

	it("keeps sensitive sandbox, credential fields and URL challenges on the desktop and clears aborted requests", async () => {
		const { sandbox, inbox, mcp } = setup();
		const controller = new AbortController();
		const grant = sandbox.handle(
			{
				requestId: "grant",
				sessionId: "live",
				title: "Auth",
				message: "private path",
				sensitive: true,
				target: "private",
				resolvedTarget: "/private",
				toolName: "read",
				capability: "file.read",
			},
			controller.signal,
		);
		const url = mcp.handle({ mode: "url", message: "Authorize", url: "https://example.test/" }, context);
		const secret = mcp.handle(
			{ message: "Setup", requestedSchema: { type: "object", properties: { apiKey: { type: "string" } } } },
			context,
		);
		const items = inbox.list(lookup).items;
		expect(items).toHaveLength(3);
		for (const { requestId, kind, desktopOnly, target, fields, message, title } of items) {
			expect(title).toBe("");
			expect(desktopOnly).toBe(true);
			expect([target, fields, message]).toEqual([undefined, undefined, undefined]);
			expect(() => inbox.respond(lookup, "sid", { requestId, kind, decision: "allow_once" })).toThrow();
		}
		controller.abort();
		mcp.cancelAll();
		await expect(Promise.all([grant, url, secret])).resolves.toEqual([
			"deny",
			{ action: "cancel" },
			{ action: "cancel" },
		]);
		expect(inbox.list(lookup).items).toHaveLength(0);
	});

	it("permits only the original arguments, removes the desktop dialog, and expires app actions", async () => {
		vi.useFakeTimers();
		const { actions, inbox, send } = setup();
		const pending = actions.request(action);
		const item = inbox.list(lookup).items[0];
		expect(JSON.parse(item.details ?? "")).toEqual(action.input);
		const answer = { kind: "action", requestId: item.requestId, decision: "allow_once" };
		expect(() => inbox.respond(lookup, undefined, { ...answer, input: {} })).toThrow();
		inbox.respond(lookup, undefined, answer);
		await expect(pending).resolves.toEqual({ approved: true });
		expect(send).toHaveBeenCalledWith("astravia:action-approval:resolved", { approvalId: item.requestId });
		expect(() => inbox.respond(lookup, undefined, answer)).toThrow();
		const other = actions.request({ ...action, title: "Private setup", actionId: "models.manage" });
		const restricted = inbox.list(lookup).items[0];
		expect(restricted).toMatchObject({ desktopOnly: true, title: "" });
		expect(restricted.details).toBeUndefined();
		const timeout = expect(other).rejects.toMatchObject({ code: "ACTION_APPROVAL_TIMEOUT" });
		await vi.advanceTimersByTimeAsync(120000);
		await timeout;
		expect(inbox.list(lookup).items).toHaveLength(0);
		actions.dispose();
	});
});

import { afterEach, expect, it, vi } from "vitest";
import { setCloudBridge } from "../cloud-bridge.js";
import { DesktopPlanReviewBroker } from "../conversations/plan-review-broker.js";
import { DesktopUserQuestionBroker } from "../conversations/user-question-broker.js";
import { desktopPush, pushRoute, type RemoteAlert } from "./remote-push.js";
import { keyForPath } from "./remote-transcript.js";

afterEach(() => {
	setCloudBridge(null);
});

it("reports waiting and terminal outcomes without sending private session data or aborted turns", async () => {
	const path = "/private/notes.jsonl";
	const questions = new DesktopUserQuestionBroker();
	const plans = new DesktopPlanReviewBroker();
	plans.setPresenter({ present: vi.fn(), resolved: vi.fn() });
	questions.setInteractiveHandler(async () => ({ cancelled: true, answers: [] }));
	let running: Parameters<ReturnType<Parameters<typeof desktopPush>[0]>["onRunningChanged"]>[0] | undefined;
	const push = desktopPush(
		() => ({
			getSessionPath: () => path,
			onRunningChanged: (handler) => {
				running = handler;
				return () => {
					running = undefined;
				};
			},
		}),
		questions,
		plans,
	);
	const events: RemoteAlert[] = [];
	const stop = push.watch((event) => events.push(event));
	running?.(path, true);
	await questions.handle({
		requestId: "q",
		sessionId: "s",
		questions: [{ question: "Private question", header: "topic", options: [] }],
	});
	const pending = plans.handle({ requestId: "r", sessionId: "s", plan: "Private plan" });
	plans.respond("r", undefined);
	await pending;
	running?.(path, false, "s", "aborted");
	running?.(path, false, "s", "error");
	running?.(path, false, "s", "agent_end");
	stop();
	expect(running).toBeUndefined();
	const sessionId = keyForPath(path);
	expect(events).toEqual(["waiting", "waiting", "failed", "completed"].map((kind) => ({ kind, sessionId })));
	const route = pushRoute("pairing");
	expect(route).toMatch(/^pr_[0-9a-f]{32}$/);
	const settings = { platform: "ios", language: "zh" } as const;
	await expect(push.send(route, settings, events[0]!)).resolves.toBe(false);
	const requestGateway = vi.fn().mockResolvedValue({ ok: true, data: { delivery_enabled: true } });
	setCloudBridge({
		requestGateway,
		isSignedIn: () => true,
		fetchRemoteProviders: vi.fn(),
		tryRefreshAccessToken: vi.fn(),
	});
	await expect(push.ready(route, "ios")).resolves.toBe(true);
	await expect(push.send(route, settings, events[0]!)).resolves.toBe(true);
	expect(requestGateway).toHaveBeenLastCalledWith({
		path: "remote-alerts",
		method: "POST",
		timeoutMs: expect.any(Number),
		body: { device_id: route, platform: "ios", language: "zh", kind: "waiting", session_id: sessionId },
	});
});

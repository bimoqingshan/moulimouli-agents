import { describe, expect, it, vi } from "vitest";
import { DesktopGoalController } from "./desktop-goal-controller.js";

describe("DesktopGoalController", () => {
	it("acknowledges an admitted goal before the running turn settles and exposes a later failure", async () => {
		let fail!: (error: Error) => void;
		const turn = new Promise<void>((_, reject) => {
			fail = reject;
		});
		const statuses: string[] = [];
		const controller = new DesktopGoalController({
			invokeSessionExtension: vi.fn(async (_sessionId, _token, input: { status?: string }) => {
				statuses.push(input.status ?? "active");
				return goal(input.status ?? "active");
			}),
			getState: () => ({ isStreaming: false }),
			continue: () => turn,
		} as never);
		const started = await controller.begin("s1", { action: "start", objective: "Ship" });
		expect(started.goal.status).toBe("active");
		expect(statuses).toEqual(["active"]);
		fail(new Error("later"));
		await expect(started.completion).rejects.toThrow("later");
		expect(statuses).toEqual(["active", "paused"]);
	});

	it("creates the goal before continuing the idle session", async () => {
		const order: string[] = [];
		const invokeSessionExtension = vi.fn(async (_sessionId, token) => {
			order.push(token.id);
			return goal("active");
		});
		const runtime = {
			invokeSessionExtension,
			getState: () => ({ isStreaming: false }),
			continue: vi.fn(async () => {
				order.push("continue");
			}),
			abort: vi.fn(async () => undefined),
		};
		const controller = new DesktopGoalController(runtime as never);

		await controller.start("session-1", "Ship");

		expect(order).toEqual(["coding-agent.goal.create", "continue"]);
		expect(invokeSessionExtension).toHaveBeenCalledWith(
			"session-1",
			expect.objectContaining({ id: "coding-agent.goal.create" }),
			{ objective: "Ship" },
		);
	});

	it("pauses state before aborting so a racing natural stop cannot enqueue another continuation", async () => {
		const order: string[] = [];
		const runtime = {
			invokeSessionExtension: vi.fn(async () => {
				order.push("pause");
				return goal("paused");
			}),
			continue: vi.fn(async () => undefined),
			getState: () => ({ isStreaming: true }),
			abort: vi.fn(async () => {
				order.push("abort");
			}),
		};
		const controller = new DesktopGoalController(runtime as never);

		await controller.pause("session-1", "goal-1");

		expect(order).toEqual(["pause", "abort"]);
	});

	it("rolls a failed resume back to paused", async () => {
		const statuses: string[] = [];
		const runtime = {
			invokeSessionExtension: vi.fn(async (_sessionId, _token, input: { status?: string }) => {
				if (input.status) statuses.push(input.status);
				return goal(input.status ?? "active");
			}),
			continue: vi.fn(async () => {
				throw new Error("busy");
			}),
			getState: () => ({ isStreaming: false }),
			abort: vi.fn(async () => undefined),
		};
		const controller = new DesktopGoalController(runtime as never);

		await expect(controller.resume("session-1", "goal-1")).rejects.toThrow("busy");
		expect(statuses).toEqual(["active", "paused"]);
	});
});

function goal(status: string) {
	return {
		goalId: "goal-1",
		objective: "Ship",
		status,
		tokensUsed: 0,
		timeUsedSeconds: 0,
		continuationCount: 0,
		createdAt: "t",
		updatedAt: "t",
	};
}

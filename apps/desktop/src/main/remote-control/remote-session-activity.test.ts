import type { HistoryEntry, SessionEvent } from "@astravia/runtime-core";
import { describe, expect, it } from "vitest";
import {
	extractActivityFromHistory,
	mapBackgroundTasks,
	mapSubagents,
	mergeLiveActivitySnapshot,
	SessionActivityTracker,
} from "./remote-session-activity.js";

function assistantToolCall(name: string, args: Record<string, unknown>, timestamp: number): HistoryEntry {
	return {
		type: "message",
		message: {
			role: "assistant",
			content: [{ type: "toolCall", id: `tc-${timestamp}`, name, arguments: args }],
			timestamp,
			model: "test-model",
			provider: "test",
			api: "openai-responses",
			usage: {
				input: 0,
				output: 0,
				cacheRead: 0,
				cacheWrite: 0,
				totalTokens: 0,
				cost: { input: 0, output: 0, cacheRead: 0, cacheWrite: 0, total: 0 },
			},
			stopReason: "stop",
		},
	};
}

describe("extractActivityFromHistory", () => {
	it("extracts latest plan and normalized todo items from tool calls", () => {
		const history: HistoryEntry[] = [
			assistantToolCall(
				"TodoWrite",
				{
					todos: [
						{ id: "1", content: "Inspect codebase", status: "completed" },
						{ id: "2", content: "Implement RPC", status: "in_progress", activeForm: "Implementing RPC" },
						{ id: "3", content: "Verify tests", status: "pending" },
					],
				},
				100,
			),
			assistantToolCall("exit_plan_mode", { plan: "## Plan\n1. Ship activity panel", status: "approved" }, 200),
		];

		const snap = extractActivityFromHistory(history);
		expect(snap.plan).toEqual({ content: "## Plan\n1. Ship activity panel", status: "approved" });
		expect(snap.todos).toEqual([
			{ id: "1", content: "Inspect codebase", status: "done" },
			{ id: "2", content: "Implement RPC", status: "in_progress", activeForm: "Implementing RPC" },
			{ id: "3", content: "Verify tests", status: "pending" },
		]);
		expect(snap.backgroundTasks).toEqual([]);
	});
});

describe("SessionActivityTracker", () => {
	it("falls back to history when no live events exist and clears state on forget", () => {
		const tracker = new SessionActivityTracker();
		const history: HistoryEntry[] = [
			assistantToolCall("update_plan", { plan: [{ step: "Step A", status: "in_progress" }] }, 100),
		];
		const snap = tracker.snapshot("s1", history);
		expect(snap.todos).toEqual([{ id: "1", content: "Step A", status: "in_progress" }]);

		tracker.observe("s1", { type: "session.lifecycle", phase: "idle" } as unknown as SessionEvent);
		tracker.forget("s1");
		expect(tracker.snapshot("s1", []).todos).toEqual([]);
	});
});

describe("mapBackgroundTasks / mapSubagents / mergeLiveActivitySnapshot", () => {
	it("keeps previews valid for native JSON decoders at either Unicode boundary", () => {
		const [task, legacy] = mapBackgroundTasks([
			{ id: "cmd", tail: `🦉${"x".repeat(299)}` },
			{ id: "old", output: `${"y".repeat(199)}🦉` },
		]);
		expect(task?.detail).toBe("x".repeat(299));
		expect(legacy?.detail).toBe("y".repeat(199));
	});

	it("maps real BackgroundCommandSnapshot fields (command, tail, exitCode)", () => {
		const mapped = mapBackgroundTasks([
			{ id: "cmd-1", command: "bun run build", status: "failed", tail: "error: boom", exitCode: 1 },
			{ id: "cmd-2", command: "bun run lint", status: "completed", tail: "", exitCode: 0 },
		]);
		expect(mapped).toEqual([
			{ id: "cmd-1", kind: "bash", title: "bun run build", status: "failed", detail: "error: boom" },
			{ id: "cmd-2", kind: "bash", title: "bun run lint", status: "completed", detail: "exit 0" },
		]);
	});

	it("maps real CodingAgentSubagentSnapshot fields (title, taskName, errorMessage, todoProgress)", () => {
		const mapped = mapSubagents([
			{
				id: "sub-1",
				title: "Audit mobile UI",
				taskName: "audit",
				agentType: "research",
				status: "running",
				task: "Check screens",
				todoProgress: { done: 2, total: 5 },
				errorMessage: "",
			},
			{
				id: "sub-2",
				taskName: "fix-tests",
				agentType: "self",
				status: "failed",
				task: "Run vitest",
				errorMessage: "timeout",
			},
		]);
		expect(mapped).toEqual([
			{ id: "sub-1", kind: "subagent", title: "Audit mobile UI", status: "running", detail: "2/5" },
			{ id: "sub-2", kind: "subagent", title: "fix-tests", status: "failed", detail: "timeout" },
		]);
	});

	it("merges live hydration and pending plan review requestId", () => {
		const merged = mergeLiveActivitySnapshot(
			{ todos: [{ id: "1", content: "Old", status: "pending" }], backgroundTasks: [] },
			{
				permissionMode: "plan",
				pendingPlanRequestId: "pr-42",
				plan: { content: "# Ship", status: "pending-review" },
				bashTasks: [{ id: "cmd-1", kind: "bash", title: "sleep 10", status: "running" }],
			},
		);
		expect(merged.permissionMode).toBe("plan");
		expect(merged.plan).toEqual({
			content: "# Ship",
			status: "pending-review",
			permissionMode: "plan",
			pendingRequestId: "pr-42",
		});
		expect(merged.backgroundTasks).toHaveLength(1);
		expect(merged.todos[0]?.content).toBe("Old");
	});
});

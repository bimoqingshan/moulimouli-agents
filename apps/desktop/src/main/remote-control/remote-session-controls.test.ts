import type { RemoteSessionSummary } from "@astravia/remote-control";
import { afterEach, describe, expect, it, vi } from "vitest";
import { RemoteSearchRequests } from "./remote-search-requests.js";
import { presentRemoteQueue } from "./remote-session-queue.js";
import type { RemoteSessionSearch } from "./remote-session-search.js";

describe("paired phone search scopes", () => {
	afterEach(() => {
		vi.useRealTimers();
	});
	const summary: RemoteSessionSummary = {
		id: "chat",
		title: "Sample",
		projectCwd: "/work",
		projectName: "Project",
		status: "idle",
		live: false,
		updatedAt: 12,
	};
	const list = async () => new Map([["path", summary]]);
	const fullText = "x".repeat(511).concat("🙂中文");
	const hits: RemoteSessionSearch = async () => ({ limited: false, results: [{ path: "path", snippet: fullText }] });
	const pending: RemoteSessionSearch = () => new Promise(() => {});
	it("replaces results for one phone without interrupting another and stops on disconnect", async () => {
		const queries = new RemoteSearchRequests();
		const old = queries.run("one", { query: "code" }, pending, list);
		const other = queries.run("two", { query: "other" }, pending, list);
		const response = queries.run("one", { query: "query" }, hits, list);
		await expect(old).rejects.toMatchObject({ code: "request_timeout" });
		await expect(response).resolves.toEqual({
			results: [{ session: summary, snippet: "x".repeat(511).concat("…") }],
			hasMore: false,
		});
		queries.clear("two");
		await expect(other).rejects.toMatchObject({ code: "request_timeout" });
	});
	it("bounds catalog waits, cancels on shutdown and lets a later search succeed", async () => {
		vi.useFakeTimers();
		const queries = new RemoteSearchRequests();
		const first = queries.run("one", { query: "query" }, hits, () => new Promise(() => {}));
		vi.advanceTimersByTime(25_000);
		await expect(first).rejects.toMatchObject({ code: "request_timeout" });
		const next = queries.run("one", { query: "query" }, pending, list);
		queries.clear();
		await expect(next).rejects.toMatchObject({ code: "request_timeout" });
		await expect(queries.run("one", { query: "retry" }, hits, list)).resolves.toMatchObject({ hasMore: false });
		expect(vi.getTimerCount()).toBe(0);
	});
	it("caps visible queued messages, preserving identity and the pause state", () => {
		const entries = Array.from({ length: 51 }, (_, index) => ({
			id: String(index),
			behavior: "followUp" as const,
			displayText: fullText,
			privateContext: "hidden",
		}));
		const view = presentRemoteQueue({ entries, paused: true });
		expect(view.entries).toHaveLength(50);
		expect(view.hasMore).toBe(true);
		expect(view.paused).toBe(true);
		expect(view.entries[0]).toEqual({
			id: "0",
			behavior: "followUp",
			kind: "message",
			displayText: "x".repeat(511).concat("…"),
		});
	});
});

import { describe, expect, it, vi } from "vitest";
import type { DesktopSessionSearchEvent, DesktopSessionSearchResult } from "../../shared/session-search.js";
import { createSessionSearchRunner } from "../conversations/session-search-runner.js";
import type { SessionSearchWorkerRequest } from "../conversations/session-search-worker-protocol.js";
import { createRemoteSessionSearch } from "./remote-session-search.js";

const readable = { readHistory: true, resume: false, rename: false, delete: false };

function hit(path: string, modifiedAt: number, snippet: string): DesktopSessionSearchResult {
	return {
		session: { id: path, path, cwd: "/project", firstMessage: "Private context", modifiedAt, access: readable },
		sourceCwd: "/project",
		sourceKind: "project",
		match: { field: "userMessage", snippet, entryId: "internal-id" },
	};
}

function fixture() {
	const starts: Extract<SessionSearchWorkerRequest, { type: "start" }>[] = [];
	const active = new Map<string, (event: DesktopSessionSearchEvent) => void>();
	const resolveAccess = vi.fn(async (path: string) => (path === "revoked" ? undefined : readable));
	const run = createSessionSearchRunner({
		worker: {
			start: (request, emit) => {
				starts.push(request);
				active.set(request.requestId, emit);
				return () => active.delete(request.requestId);
			},
		},
		listSources: async () => [{ cwd: "/project", kind: "project" }],
		roots: () => [],
		resolveAccess,
	});
	return {
		run,
		search: createRemoteSessionSearch(run),
		starts,
		active,
		resolveAccess,
		reply(requestId: string, event: Omit<DesktopSessionSearchEvent, "requestId">) {
			active.get(requestId)?.({ requestId, ...event });
			if (event.done) active.delete(requestId);
		},
	};
}

describe("paired phone session search", () => {
	it("rechecks history access, replaces older title hits and returns only paths and excerpts to the mirror", async () => {
		const f = fixture();
		const paths = new Set(["older", "newer", "revoked"]);
		const response = f.search("needle", 1, new AbortController().signal, paths);
		await vi.waitFor(() => expect(f.starts).toHaveLength(1));
		const [request] = f.starts;
		expect(request.visiblePaths).toEqual(paths);
		expect(request.request).toEqual({ query: "needle", limit: 1 });
		f.reply(request.requestId, { results: [hit("older", 2, "older needle")], done: false });
		f.reply(request.requestId, {
			results: [hit("hidden", 10, "hidden"), hit("revoked", 9, "revoked"), hit("newer", 3, "new needle")],
			done: false,
		});
		f.reply(request.requestId, { done: true, limited: true });
		await expect(response).resolves.toEqual({ results: [{ path: "newer", snippet: "new needle" }], limited: true });
		expect(f.resolveAccess).not.toHaveBeenCalledWith("hidden");
	});

	it("isolates identical queries from two phones and the desktop, even after one phone cancels", async () => {
		const f = fixture();
		const desktop: DesktopSessionSearchEvent[] = [];
		const first = new AbortController();
		const paths = new Set(["file"]);
		const window = f.run("3-same", { query: "same" }, (event) => desktop.push(event), new AbortController().signal);
		const old = f.search("same", 5, first.signal, paths);
		const fresh = f.search("same", 5, new AbortController().signal, paths);
		await vi.waitFor(() => expect(f.active.size).toBe(3));
		const [, oldRequest, freshRequest] = f.starts;
		first.abort();
		await expect(old).rejects.toMatchObject({ name: "AbortError" });
		expect(f.active.has(oldRequest.requestId)).toBe(false);
		f.reply(freshRequest.requestId, { results: [hit("file", 1, "phone")], done: true });
		f.reply("3-same", { results: [hit("other", 2, "window")], done: true });
		await window;
		await expect(fresh).resolves.toEqual({ results: [{ path: "file", snippet: "phone" }], limited: false });
		expect(desktop.at(-1)?.results?.[0].match.snippet).toBe("window");
	});

	it("does not forward later batches after a pending access check fails", async () => {
		const f = fixture();
		const events: DesktopSessionSearchEvent[] = [];
		f.resolveAccess.mockRejectedValueOnce(new Error("permission unavailable"));
		const run = f.run("2-search", { query: "x" }, (event) => events.push(event), new AbortController().signal);
		await vi.waitFor(() => expect(f.starts).toHaveLength(1));
		f.reply("2-search", { results: [hit("one", 1, "x")], done: false });
		f.reply("2-search", { results: [hit("two", 2, "x")], done: false });
		f.reply("2-search", { done: true });
		await expect(run).rejects.toThrow("permission unavailable");
		expect(f.resolveAccess).not.toHaveBeenCalledWith("two");
		expect(events.flatMap((event) => event.results ?? [])).toEqual([]);
	});

	it("drops provisional results after a worker failure and does no work without visible sessions", async () => {
		const f = fixture();
		const signal = new AbortController().signal;
		await expect(f.search("x", 2, signal, new Set())).resolves.toEqual({ results: [], limited: false });
		expect(f.starts).toEqual([]);
		const result = f.search("x", 2, signal, new Set(["one"]));
		await vi.waitFor(() => expect(f.starts).toHaveLength(1));
		const [{ requestId }] = f.starts;
		f.reply(requestId, { results: [hit("one", 1, "x")], done: false });
		f.reply(requestId, { done: true, error: "search-failed" });
		await expect(result).rejects.toMatchObject({ code: "internal_error", retryable: true });
	});
});

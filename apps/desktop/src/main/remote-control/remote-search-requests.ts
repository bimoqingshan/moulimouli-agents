import type { RemoteResponsePayloads, RemoteSessionSummary } from "@astravia/remote-control";
import { compareSearchSessions } from "../../shared/session-search-results.js";
import { parseSessionSearchRequest } from "../conversations/session-search-controller.js";
import { RemoteOperationError } from "./remote-error-mapping.js";
import type { RemoteSessionSearch } from "./remote-session-search.js";
import type { RemoteSessionTagStore } from "./remote-session-tags.js";
import { sessionSnippet } from "./remote-transcript.js";

function searchOptions(payload: Record<string, unknown>) {
	const { tagId, before } = payload;
	const validId = (value: unknown): value is string =>
		typeof value === "string" && value.length <= 256 && !!value.trim();
	if ((tagId !== undefined && !validId(tagId)) || (before !== undefined && !validId(before)))
		throw new RemoteOperationError("invalid_frame", "Invalid search filters");
	let request: ReturnType<typeof parseSessionSearchRequest>;
	try {
		request = parseSessionSearchRequest(payload);
	} catch {
		throw new RemoteOperationError("invalid_frame", "Invalid session search");
	}
	const { query, limit = 50, sourceKind, projectCwd, modifiedFrom, modifiedBefore } = request;
	const filters = { sourceKind, projectCwd, modifiedFrom, modifiedBefore };
	if (limit > 50 || (!query && !tagId && !Object.values(filters).some((v) => v !== undefined)))
		throw new RemoteOperationError("invalid_frame", "Invalid session search");
	return { query, limit, filters, tagId, before };
}

/** Keep at most one in-flight body search per phone, independent of the desktop's search window. */
export class RemoteSearchRequests {
	private readonly active = new Map<string, AbortController>();
	clear(deviceId?: string): void {
		for (const [key, controller] of this.active) {
			if (deviceId === undefined || key === deviceId) {
				this.active.delete(key);
				controller.abort();
			}
		}
	}

	async run(
		deviceId: string,
		payload: Record<string, unknown>,
		search: RemoteSessionSearch | undefined,
		list: () => Promise<ReadonlyMap<string, RemoteSessionSummary>>,
		tags?: RemoteSessionTagStore,
	): Promise<RemoteResponsePayloads["session.search"]> {
		if (!search) throw new RemoteOperationError("not_found", "Desktop search unavailable");
		const { query, limit, filters, tagId, before } = searchOptions(payload);
		this.clear(deviceId);
		const controller = new AbortController();
		this.active.set(deviceId, controller);
		const { signal } = controller;
		const timeout = setTimeout(() => controller.abort(), 25_000).unref();
		// The catalog may still be loading from disk when a newer query arrives.
		const cancelled = new Promise<never>((_, reject) => {
			signal.addEventListener("abort", () => reject(signal.reason), { once: true });
		});
		try {
			const visible = await Promise.race([list(), cancelled]);
			signal.throwIfAborted();
			const tagged = tagId ? tags?.taggedPaths(tagId) : undefined;
			if (tagId && !tagged) throw new RemoteOperationError("not_found", "Tags unavailable");
			const cursor = before && [...visible].find(([, session]) => session.id === before);
			if (before && !cursor) throw new RemoteOperationError("not_found", "Search cursor expired");
			const paths = new Set<string>();
			for (const [path, session] of visible) {
				if (tagged && !tagged.has(path)) continue;
				if (filters.projectCwd && filters.projectCwd !== session.projectCwd) continue;
				if (
					cursor &&
					compareSearchSessions(
						{ path, modifiedAt: session.updatedAt },
						{ path: cursor[0], modifiedAt: cursor[1].updatedAt },
					) <= 0
				)
					continue;
				paths.add(path);
			}
			const hits = await Promise.race([search(query, limit + 1, signal, paths, filters), cancelled]);
			signal.throwIfAborted();
			const seen = new Set<string>();
			const results = [];
			for (const hit of hits.results) {
				const session = visible.get(hit.path);
				if (!session || !paths.has(hit.path) || seen.has(session.id)) continue;
				seen.add(session.id);
				if (results.length === limit) return { results, hasMore: true };
				results.push({ session, snippet: sessionSnippet(hit.snippet) });
			}
			return { results, hasMore: results.length > 0 && hits.limited };
		} catch (error) {
			if (signal.aborted)
				throw new RemoteOperationError("request_timeout", "Session search cancelled or timed out", true);
			throw error;
		} finally {
			clearTimeout(timeout);
			if (this.active.get(deviceId) === controller) this.active.delete(deviceId);
		}
	}
}

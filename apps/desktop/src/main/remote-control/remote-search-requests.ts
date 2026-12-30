import type { RemoteResponsePayloads, RemoteSessionSummary } from "@astravia/remote-control";
import { RemoteOperationError } from "./remote-error-mapping.js";
import type { RemoteSessionSearch } from "./remote-session-search.js";
import { sessionSnippet } from "./remote-transcript.js";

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
	): Promise<RemoteResponsePayloads["session.search"]> {
		if (!search) throw new RemoteOperationError("not_found", "Desktop search unavailable");
		const query = typeof payload.query === "string" ? payload.query.trim() : "";
		const limit = payload.limit === undefined ? 50 : payload.limit;
		if (
			!query ||
			query.length > 200 ||
			typeof limit !== "number" ||
			!Number.isInteger(limit) ||
			limit < 1 ||
			limit > 50
		) {
			throw new RemoteOperationError("invalid_frame", "Invalid session search");
		}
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
			const hits = await Promise.race([search(query, limit + 1, signal, new Set(visible.keys())), cancelled]);
			signal.throwIfAborted();
			const seen = new Set<string>();
			const results = [];
			for (const hit of hits.results) {
				const session = visible.get(hit.path);
				if (!session || seen.has(session.id)) continue;
				seen.add(session.id);
				if (results.length === limit) return { results, hasMore: true };
				results.push({ session, snippet: sessionSnippet(hit.snippet) });
			}
			return { results, hasMore: hits.limited };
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

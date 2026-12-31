import { randomUUID } from "node:crypto";
import type { DesktopSessionSearchRequest, DesktopSessionSearchResult } from "../../shared/session-search.js";
import { mergeSessionSearchResults } from "../../shared/session-search-results.js";
import type { SessionSearchRunner } from "../conversations/session-search-runner.js";
import { RemoteOperationError } from "./remote-error-mapping.js";

export type RemoteSessionSearch = (
	query: string,
	limit: number,
	signal: AbortSignal,
	visiblePaths: ReadonlySet<string>,
	filters?: Pick<DesktopSessionSearchRequest, "sourceKind" | "projectCwd" | "modifiedFrom" | "modifiedBefore">,
) => Promise<{ results: { path: string; snippet: string }[]; limited: boolean }>;

/** Merge provisional title hits with newer body hits before producing the phone's single response. */
export function createRemoteSessionSearch(run: SessionSearchRunner): RemoteSessionSearch {
	return async (query, limit, signal, visiblePaths, filters) => {
		signal.throwIfAborted();
		if (!visiblePaths.size) return { results: [], limited: false };
		let hits: DesktopSessionSearchResult[] = [];
		let limited = false;
		// Window requests start with their numeric WebContents id. Never trust a peer-provided worker id.
		await run(
			`phone-${randomUUID()}`,
			{ query, limit, ...filters },
			(event) => {
				if (event.error) throw new RemoteOperationError("internal_error", "Session search failed", true);
				if (event.results?.length) hits = mergeSessionSearchResults(hits, event.results, limit);
				if (event.done) limited = event.limited === true;
			},
			signal,
			visiblePaths,
		);
		signal.throwIfAborted();
		return {
			results: hits.map(({ session, match }) => ({ path: session.path, snippet: match.snippet })),
			limited,
		};
	};
}

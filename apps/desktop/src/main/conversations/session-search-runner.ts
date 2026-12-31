import type { RuntimeSessionAccess } from "@astravia/runtime-core";
import type { RuntimeConversationSessionRoot } from "@astravia/runtime-node/conversation";
import type { DesktopSessionSearchEvent, DesktopSessionSearchRequest } from "../../shared/session-search.js";
import type { SessionSearchSource } from "./session-search-service.js";
import type { SessionSearchWorkerClient } from "./session-search-worker-client.js";

export type SessionSearchRunner = (
	requestId: string,
	request: DesktopSessionSearchRequest,
	emit: (event: DesktopSessionSearchEvent) => void,
	signal: AbortSignal,
	visiblePaths?: ReadonlySet<string>,
) => Promise<void>;

interface SearchDependencies {
	readonly worker: Pick<SessionSearchWorkerClient, "start">;
	readonly listSources: () => Promise<SessionSearchSource[]>;
	readonly roots: () => RuntimeConversationSessionRoot[];
	readonly resolveAccess: (path: string) => Promise<RuntimeSessionAccess | undefined>;
}

/** Both desktop windows and paired phones use the same worker and live history-access checks. */
export function createSessionSearchRunner(deps: SearchDependencies): SessionSearchRunner {
	return async (requestId, request, emit, signal, visiblePaths) => {
		signal.throwIfAborted();
		const sources = await deps.listSources();
		signal.throwIfAborted();
		emit({
			requestId,
			sources: sources.map(({ cwd, kind, name }) => ({ cwd, kind, name })),
			done: !request.query && !visiblePaths,
		});
		if (!request.query && !visiblePaths) return;
		signal.throwIfAborted();
		await new Promise<void>((done, reject) => {
			let chain = Promise.resolve();
			// A terminal event or a read failure can overtake already queued callbacks.
			let stopped = false;
			const finish = () => {
				stopped = true;
				signal.removeEventListener("abort", abort);
			};
			const cancel = deps.worker.start(
				{ type: "start", requestId, request, sources, roots: deps.roots(), visiblePaths },
				(event) => {
					// Access checks must finish in delivery order and before the terminal event.
					chain = chain
						.then(async () => {
							if (stopped) return;
							const results = [];
							for (const result of event.results ?? []) {
								if (visiblePaths && !visiblePaths.has(result.session.path)) continue;
								const access = await deps.resolveAccess(result.session.path);
								if (stopped) return;
								if (access?.readHistory) results.push({ ...result, session: { ...result.session, access } });
							}
							emit({ ...event, results });
							if (event.done) {
								finish();
								done();
							}
						})
						.catch((error: unknown) => {
							if (stopped) return;
							finish();
							cancel();
							reject(error);
						});
				},
			);
			const abort = () => {
				finish();
				cancel();
				done();
			};
			if (signal.aborted) abort();
			else signal.addEventListener("abort", abort, { once: true });
		});
	};
}

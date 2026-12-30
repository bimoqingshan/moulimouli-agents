import type { WebContents } from "electron";
import { SESSION_SEARCH_CHANNELS } from "../../shared/session-search.js";
import { getSharedRuntime } from "../runtime.js";
import { onConversationListChanged } from "./conversation-list-events.js";
import { resolveDesktopRuntimeSessionRoots } from "./session-catalog-roots.js";
import { SessionSearchController } from "./session-search-controller.js";
import { createSessionSearchRunner } from "./session-search-runner.js";
import { listDesktopSessionSearchSources } from "./session-search-sources.js";
import { SessionSearchWorkerClient } from "./session-search-worker-client.js";

const worker = new SessionSearchWorkerClient();
onConversationListChanged(() => worker.invalidate());

export const runDesktopSessionSearch = createSessionSearchRunner({
	worker,
	listSources: listDesktopSessionSearchSources,
	roots: resolveDesktopRuntimeSessionRoots,
	resolveAccess: (path) => getSharedRuntime().resolveSessionAccess(path),
});

export const desktopSessionSearch = new SessionSearchController({
	send: (owner, event) => (owner as WebContents).send(SESSION_SEARCH_CHANNELS.event, event),
	run: runDesktopSessionSearch,
});

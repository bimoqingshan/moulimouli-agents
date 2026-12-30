import type { RuntimeConversationSessionRoot } from "@astravia/runtime-node/conversation";
import type { DesktopSessionSearchRequest } from "../../shared/session-search.js";
import type { SessionSearchSource } from "./session-search-service.js";

export type SessionSearchWorkerRequest =
	| {
			type: "start";
			requestId: string;
			request: DesktopSessionSearchRequest;
			sources: SessionSearchSource[];
			roots: RuntimeConversationSessionRoot[];
			/** Main-process scope for paired devices, never supplied by renderer IPC. */
			visiblePaths?: ReadonlySet<string>;
	  }
	| { type: "cancel"; requestId: string }
	| { type: "invalidate" };

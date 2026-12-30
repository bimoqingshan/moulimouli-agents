import { activeSessionAtom } from "@shared/store/chat-atoms";
import { getDefaultStore } from "jotai";
import { fullHistoryToChat } from "./chat-service";
import { dispatchConversationFeed, nextConversationHistoryRevision } from "./conversation-feed-store";

/** Replace the durable branch without losing deltas or draft messages received while reading it. */
export async function refreshChangedHistory(sessionPath: string): Promise<void> {
	const store = getDefaultStore();
	const active = store.get(activeSessionAtom);
	if (active?.sessionPath !== sessionPath) return;
	const { runtimeId } = active;
	const revision = nextConversationHistoryRevision();
	const history = await window.astravia.session.getFullHistory(runtimeId);
	if (store.get(activeSessionAtom)?.runtimeId === runtimeId) {
		dispatchConversationFeed(
			{ type: "history.loaded", runtimeId, revision, items: fullHistoryToChat(history) },
			store,
		);
	}
}

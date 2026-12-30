import type { RemoteResponsePayloads, RemoteTimelineHit, RemoteTranscriptEntry } from "@astravia/remote-control";
import { RemoteOperationError } from "./remote-error-mapping.js";

const PAGE_SIZE = 40;

function excerpt(text: string, index: number, length: number): string {
	let start = Math.max(0, index - 50);
	let end = Math.min(text.length, index + length + 110);
	if (start > 0 && text.codePointAt(start - 1)! > 0xffff) start--;
	if (end < text.length && text.codePointAt(end - 1)! > 0xffff) end--;
	return (start ? "…" : "") + text.slice(start, end) + (end < text.length ? "…" : "");
}

export function conversationTimeline(
	entries: readonly RemoteTranscriptEntry[],
	payload: Record<string, unknown>,
): RemoteResponsePayloads["session.timeline"] {
	const { query, before } = payload;
	if (
		typeof query !== "string" ||
		query.length > 200 ||
		(before !== undefined && (typeof before !== "string" || !before))
	)
		throw new RemoteOperationError("invalid_frame", "Invalid timeline search");
	const end = before === undefined ? entries.length : entries.findIndex((item) => item.id === before);
	if (end < 0) throw new RemoteOperationError("not_found", "The selected message is no longer available");
	// Match literal text. Unlike lowercasing, this keeps the original UTF-16 offsets for the snippet.
	const needle = query.trim();
	const pattern = needle ? new RegExp(needle.replace(/[.*+?^${}()|[\]\\]/g, "\\$&"), "iu") : undefined;
	const hits: RemoteTimelineHit[] = [];
	for (let i = end - 1; i >= 0; i--) {
		const entry = entries[i];
		if (entry.kind === "marker" || !entry.text.trim()) continue;
		const match = pattern?.exec(entry.text);
		if (pattern && !match) continue;
		if (hits.length === PAGE_SIZE) return { hits, hasMore: true };
		hits.push({
			id: entry.id,
			kind: entry.kind,
			snippet: excerpt(entry.text, match?.index ?? 0, needle.length),
			at: entry.at,
		});
	}
	return { hits, hasMore: false };
}

/** The phone supplies localized Markdown headings. No runtime fields leave the computer. */
export function conversationExport(entries: readonly RemoteTranscriptEntry[]): string {
	const messages: { kind: "user" | "assistant"; text: string }[] = [];
	for (const entry of entries) {
		if (entry.kind !== "marker" && entry.text.trim()) messages.push({ kind: entry.kind, text: entry.text });
	}
	return JSON.stringify(messages);
}

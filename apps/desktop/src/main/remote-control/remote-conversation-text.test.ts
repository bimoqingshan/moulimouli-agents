import type { HistoryEntry } from "@astravia/runtime-core";
import { describe, expect, it } from "vitest";
import { conversationExport, conversationTimeline } from "./remote-conversation-text.js";
import { toTranscript } from "./remote-transcript.js";

const history = [
	{ type: "message", message: { role: "user", content: "Show 🐿️", timestamp: 1 } },
	{
		type: "message",
		message: {
			role: "assistant",
			content: [
				{ type: "thinking", thinking: "private" },
				{ type: "toolCall", id: "tool", name: "read", arguments: { path: "private" } },
				{ type: "text", text: "Visible Answer" },
			],
			timestamp: 2,
		},
	},
	{
		type: "message",
		message: {
			role: "toolResult",
			toolCallId: "tool",
			toolName: "read",
			content: [{ type: "text", text: "private" }],
		},
	},
	{ type: "compaction", timestamp: "2026-02-01", summary: "private" },
	{ type: "error", timestamp: "2026-02-01", message: "private" },
	{
		type: "message",
		message: { role: "user", content: `${"B".repeat(25)}🐿${"X".repeat(49)}needle`, timestamp: 3 },
	},
] as unknown as HistoryEntry[];
describe("visible conversation text", () => {
	it("exports only authored text, including whitespace, with no reasoning, paths, IDs or tool output", () => {
		expect(JSON.parse(conversationExport(toTranscript(history, "text")))).toEqual([
			{ kind: "user", text: "Show 🐿️" },
			{ kind: "assistant", text: "Visible Answer" },
			{ kind: "user", text: `${"B".repeat(25)}🐿${"X".repeat(49)}needle` },
		]);
		expect(conversationExport([])).toBe("[]");
	});
	it("uses history IDs but only matches question and reply text", () => {
		const full = toTranscript(history);
		const entries = toTranscript(history, "text");
		expect(entries.map((e) => e.id)).toEqual(full.map((e) => e.id));
		expect(entries[1]).toMatchObject({ kind: "assistant", toolCalls: [], thinking: undefined });
		expect(conversationTimeline(entries, { query: "PRIVATE" })).toEqual({ hits: [], hasMore: false });
		expect(conversationTimeline(entries, { query: "answer" }).hits).toEqual([
			{ id: full[1].id, kind: "assistant", snippet: "Visible Answer", at: 2 },
		]);
		expect(conversationTimeline(entries, { query: "needle" }).hits[0].snippet).toBe(`…🐿${"X".repeat(49)}needle`);
		expect(conversationTimeline(entries, { query: "" }).hits.map((e) => e.id)).toEqual([
			full.at(-1)?.id,
			full[1].id,
			full[0].id,
		]);
	});
});

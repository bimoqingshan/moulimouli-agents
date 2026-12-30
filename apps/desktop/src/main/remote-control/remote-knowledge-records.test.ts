import type { HistoryEntry } from "@astravia/runtime-core";
import { describe, expect, it, vi } from "vitest";
import { readProcessingRecord } from "./remote-knowledge-records.js";
import { keyForPath } from "./remote-transcript.js";

const latest = { path: "/work/processing/new.jsonl", modifiedAt: 700, access: { readHistory: true } };
const old = { ...latest, path: "/work/processing/old.jsonl", modifiedAt: 100 };
const hidden = { ...latest, path: "/work/processing/hidden.jsonl", modifiedAt: 900, access: { readHistory: false } };
const records = [old, hidden, latest];

describe("read-only knowledge processing records", () => {
	it("opens the most recent readable record, follows both directions and keeps diagnostic internals local", async () => {
		const history = [
			{ type: "message", message: { role: "user", content: "INTERNAL processing instructions" } },
			{
				type: "message",
				message: {
					role: "assistant",
					content: [
						{ type: "thinking", thinking: "INTERNAL thought" },
						{ type: "toolCall", name: "read", arguments: { file: "INTERNAL file" } },
						{ type: "text", text: "Reading two documents" },
					],
					stopReason: "toolUse",
				},
			},
			{
				type: "message",
				message: {
					role: "toolResult",
					isError: false,
					toolName: "read",
					content: [{ type: "text", text: "INTERNAL source" }],
				},
			},
			{
				type: "message",
				message: {
					role: "toolResult",
					isError: true,
					toolName: "convert",
					content: [{ type: "text", text: "INTERNAL command output" }],
				},
			},
			{
				type: "message",
				message: {
					role: "assistant",
					content: [],
					stopReason: "error",
					errorMessage: "INTERNAL failure",
					failure: { code: "AI_RATE_LIMITED" },
				},
			},
			{
				type: "error",
				code: "AI_RATE_LIMITED",
				message: "INTERNAL provider error",
				timestamp: "2026-10-25T09:00:00Z",
			},
		] as unknown as HistoryEntry[];
		const read = vi.fn(async (path: string) => (path === latest.path ? history : []));
		const { record } = await readProcessingRecord(records, read);
		expect(record).toEqual({
			id: keyForPath(latest.path),
			updatedAt: 700,
			olderId: keyForPath(old.path),
			truncated: false,
			items: [
				{ kind: "reply", text: "Reading two documents" },
				{ kind: "tool", text: "convert" },
				{ kind: "rate", text: "" },
			],
		});
		expect(JSON.stringify(record)).not.toContain("INTERNAL");
		expect(JSON.stringify(record)).not.toContain("/work/");
		const previous = await readProcessingRecord(records, read, record!.olderId);
		expect(previous.record).toMatchObject({ id: keyForPath(old.path), newerId: record!.id, items: [] });
		expect((await readProcessingRecord(records, read, previous.record!.newerId)).record).toEqual(record);
		expect(read.mock.calls.flat()).toEqual([latest.path, old.path, latest.path]);
	});

	it("keeps a specific model failure when the same turn also has a generic error, without merging different turns", async () => {
		const history = [
			{
				type: "message",
				turnId: "a",
				message: { role: "assistant", stopReason: "error", content: [], failure: { code: "AI_TIMEOUT" } },
			},
			{ type: "error", turnId: "a", message: "internal", timestamp: "1" },
			{ type: "message", turnId: "b", message: { role: "assistant", stopReason: "aborted", content: [] } },
			{ type: "error", turnId: "c", code: "AI_RATE_LIMITED", message: "internal", timestamp: "2" },
		] as unknown as HistoryEntry[];
		const { record } = await readProcessingRecord(records, async () => history);
		expect(record?.items.map((item) => item.kind)).toEqual(["timeout", "aborted", "rate"]);
	});

	it("distinguishes empty records from a removed record and checks access again before reading", async () => {
		const read = vi.fn(async () => []);
		expect(await readProcessingRecord([hidden], read)).toEqual({ record: null });
		await expect(readProcessingRecord([hidden], read, keyForPath(hidden.path))).rejects.toMatchObject({
			code: "not_found",
		});
		await expect(readProcessingRecord([], read, keyForPath(old.path))).rejects.toMatchObject({ code: "not_found" });
		expect(read).not.toHaveBeenCalled();
	});

	it("bounds even escaped output without splitting a character and retains the most recent failure", async () => {
		const rows: HistoryEntry[] = Array.from({ length: 70 }, () => ({
			type: "error",
			code: "AI_TIMEOUT",
			message: "private",
			timestamp: "0",
		}));
		rows.push({
			type: "message",
			message: {
				role: "assistant",
				content: [{ type: "text", text: `${"\0".repeat(1999)}🦉more` }],
				stopReason: "aborted",
			},
		} as unknown as HistoryEntry);
		const { record } = await readProcessingRecord([old], async () => rows);
		expect(record?.truncated).toBe(true);
		expect(record?.items.length).toBeLessThanOrEqual(64);
		expect(record?.items.at(-1)).toMatchObject({ kind: "aborted" });
		expect(record?.items.at(-2)?.text).toBe(`${"\0".repeat(1999)}…`);
		expect(record?.items[0].kind).toBe("timeout");
	});
});

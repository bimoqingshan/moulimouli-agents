import { basename } from "node:path";
import type { Message } from "@astravia/ai";
import type {
	CodingAgentQuestionFunctionRequest,
	CodingAgentQuestionResult,
} from "@astravia/coding-agent/function-extensions";
import type {
	RemoteQuestionRequest,
	RemoteToolCall,
	RemoteToolCallSummary,
	RemoteToolMedia,
	RemoteToolResult,
	RemoteTranscriptEntry,
} from "@astravia/remote-control";
import { MAX_SEALED_CIPHERTEXT_CHARS, REMOTE_MAX_TOOL_RESULT_CHARS, sha256Hex } from "@astravia/remote-control";
import type { HistoryEntry } from "@astravia/runtime-core";
import { RemoteOperationError } from "./remote-error-mapping.js";
import { historyUserPrompt, presentUserPrompt } from "./remote-user-turn.js";

const PREVIEW_CHARS = 1_200;
// Base64 expands three bytes to four characters. Reserve space for the request ID, envelope and tag.
const TOOL_PAYLOAD_BYTES = Math.floor((MAX_SEALED_CIPHERTEXT_CHARS * 3) / 4) - 4096;
/** A phone that asks for no page size, as phones did before paging, gets this many of the newest entries. */
const LEGACY_PAGE_ENTRIES = 240;
const MAX_PAGE_ENTRIES = 120;
/**
 * A page's entries in UTF-8 bytes. Sealed and base64-encoded it stays well under the
 * relay's and the P2P channel's 1.5 MB per frame; a long chat sent whole went over and
 * was dropped, so the phone waited out the request and showed the history as failed.
 */
const PAGE_BUDGET_BYTES = 400 * 1024;
/** What one entry's reply and thinking keep when that entry alone is past the budget. */
const OVERSIZED_TEXT_CHARS = 100_000;
const OVERSIZED_THINKING_CHARS = 20_000;

export interface TranscriptPage {
	readonly entries: RemoteTranscriptEntry[];
	/** Older entries exist before the page; the phone asks for them with `before`. */
	readonly hasMore: boolean;
}

/** Pure conversions between runtime history/questions and the phone-facing contract. */

export function keyForPath(path: string): string {
	return sha256Hex(path).slice(0, 24);
}

export function toTranscript(
	history: readonly HistoryEntry[],
	detail: "full" | "text" = "full",
): RemoteTranscriptEntry[] {
	const entries: RemoteTranscriptEntry[] = [];
	let counter = 0;
	const nextId = (prefix: string): string => `${prefix}-${++counter}`;
	for (const [position, entry] of history.entries()) {
		if (entry.type === "compaction") {
			entries.push({ kind: "marker", id: nextId("m"), text: "context compacted", at: epochMs(entry.timestamp) });
			continue;
		}
		if (entry.type === "error") {
			// A failure belongs to the turn it ended, like on the desktop: attach it to that
			// turn's reply instead of a marker, which would split the turn on the phone.
			const last = entries[entries.length - 1];
			if (last?.kind === "assistant" && (!last.error || last.error === entry.message)) {
				entries[entries.length - 1] = { ...last, error: entry.message };
			} else {
				entries.push({
					kind: "assistant",
					id: entry.entryId ?? nextId("e"),
					text: "",
					toolCalls: [],
					at: epochMs(entry.timestamp),
					error: entry.message,
				});
			}
			continue;
		}
		if (entry.type !== "message") continue;
		const message = entry.message;
		if (message.role === "user") {
			const prompt = historyUserPrompt(history, position, message, textOf(message.content));
			const { display } = presentUserPrompt(prompt);
			entries.push({
				kind: "user",
				id: entry.entryId ?? nextId("u"),
				text: display.text,
				...(detail === "full" ? { materials: display.materials } : {}),
				at: message.timestamp,
			});
			continue;
		}
		if (message.role === "assistant") {
			const toolCalls: RemoteToolCallSummary[] = [];
			let text = "";
			let thinking = "";
			for (const part of message.content) {
				if (part.type === "text") text += part.text;
				else if (detail === "text") continue;
				else if (part.type === "thinking") thinking += part.thinking;
				else if (part.type === "toolCall")
					toolCalls.push({ toolCallId: part.id, toolName: part.name, args: preview(part.arguments) });
			}
			entries.push({
				kind: "assistant",
				id: entry.entryId ?? nextId("a"),
				text,
				thinking: thinking || undefined,
				toolCalls,
				at: message.timestamp,
				error: message.errorMessage,
			});
			continue;
		}
		if (detail === "full" && message.role === "toolResult") {
			for (let index = entries.length - 1; index >= 0; index -= 1) {
				const candidate = entries[index];
				if (candidate?.kind !== "assistant") continue;
				const call = candidate.toolCalls.find((item) => item.toolCallId === message.toolCallId);
				if (!call) continue;
				const fullText = textOf(message.content);
				const media = extractToolMedia(fullText);
				const updated: RemoteToolCallSummary = {
					...call,
					result: preview(fullText),
					isError: message.isError,
					...(media.length > 0 ? { media } : {}),
				};
				entries[index] = {
					...candidate,
					toolCalls: candidate.toolCalls.map((item) => (item === call ? updated : item)),
				};
				break;
			}
		}
	}
	return entries;
}

/**
 * The newest entries before `before` (the whole transcript's end when absent), at most
 * `limit` and within a frame's budget. A page starts at a user message when that costs at
 * most half of it, so a turn split across two pages does not show up as two turns until
 * the older page comes; a longer turn is split, and joins up once its start arrives.
 * An unknown `before` is an empty page: the transcript it came from is gone.
 */
export function pageTranscript(
	entries: readonly RemoteTranscriptEntry[],
	request: { readonly limit?: unknown; readonly before?: unknown },
): TranscriptPage {
	const paged = typeof request.limit === "number" && Number.isFinite(request.limit);
	const limit = paged
		? Math.max(1, Math.min(MAX_PAGE_ENTRIES, Math.floor(request.limit as number)))
		: LEGACY_PAGE_ENTRIES;
	let end = entries.length;
	if (typeof request.before === "string") {
		end = entries.findIndex((entry) => entry.id === request.before);
		if (end < 0) return { entries: [], hasMore: false };
	}
	const page: RemoteTranscriptEntry[] = [];
	let bytes = 0;
	let start = end;
	while (start > 0 && page.length < limit) {
		const entry = fitEntry(entries[start - 1] as RemoteTranscriptEntry);
		const size = Buffer.byteLength(JSON.stringify(entry));
		if (page.length > 0 && bytes + size > PAGE_BUDGET_BYTES) break;
		page.unshift(entry);
		bytes += size;
		start -= 1;
	}
	if (start > 0 && page[0]?.kind !== "user") {
		const firstUser = page.findIndex((entry) => entry.kind === "user");
		// A turn longer than half a page stays split: cut, the page would hold little else.
		if (firstUser > 0 && firstUser <= page.length / 2) {
			page.splice(0, firstUser);
			start += firstUser;
		}
	}
	return { entries: page, hasMore: start > 0 };
}

/** Keep the material list intact when one user message exceeds a history page. */
function fitEntry(entry: RemoteTranscriptEntry): RemoteTranscriptEntry {
	if (entry.kind === "marker" || Buffer.byteLength(JSON.stringify(entry)) <= PAGE_BUDGET_BYTES) return entry;
	if (entry.kind === "user") {
		const overhead = Buffer.byteLength(JSON.stringify([{ ...entry, text: "…" }]));
		// One UTF-16 code unit can take six bytes after JSON escaping.
		const end = Math.max(0, Math.floor((PAGE_BUDGET_BYTES - overhead) / 6));
		return { ...entry, text: `${entry.text.slice(0, end).replace(/[\uD800-\uDBFF]$/u, "")}…` };
	}
	const clip = (text: string, max: number) => (text.length > max ? `${text.slice(0, max)}…` : text);
	return {
		...entry,
		text: clip(entry.text, OVERSIZED_TEXT_CHARS),
		thinking: entry.thinking === undefined ? undefined : clip(entry.thinking, OVERSIZED_THINKING_CHARS),
	};
}

export function toRemoteQuestion(request: CodingAgentQuestionFunctionRequest): RemoteQuestionRequest {
	return {
		requestId: request.requestId,
		questions: request.questions.map((item) => ({
			question: item.question,
			header: item.header,
			options: item.options.map((option) => ({ label: option.label, description: option.description })),
			multiSelect: item.multiSelect === true,
		})),
	};
}

export function readQuestionResult(payload: Record<string, unknown>): CodingAgentQuestionResult {
	if (typeof payload.cancelled !== "boolean" || !Array.isArray(payload.answers)) {
		throw new RemoteOperationError("invalid_frame", "question response is invalid");
	}
	const answers = payload.answers
		.filter((answer): answer is Record<string, unknown> => typeof answer === "object" && answer !== null)
		.map((answer) => ({
			question: typeof answer.question === "string" ? answer.question : "",
			answers: Array.isArray(answer.answers)
				? answer.answers.filter((value): value is string => typeof value === "string")
				: [],
		}))
		.filter((answer) => answer.question.length > 0);
	return { cancelled: payload.cancelled, answers };
}

/**
 * A tool call's whole result for `tool.result`, where history and events carry a preview.
 * The newest result wins should a call id ever repeat.
 */
export function findToolResult(history: readonly HistoryEntry[], toolCallId: string): RemoteToolResult {
	for (let index = history.length - 1; index >= 0; index -= 1) {
		const entry = history[index];
		if (entry?.type !== "message" || entry.message.role !== "toolResult") continue;
		const message = entry.message;
		if (message.toolCallId !== toolCallId) continue;
		const result = textOf(message.content);
		const payload = { toolCallId, toolName: message.toolName, result, isError: message.isError };
		if (
			result.length > REMOTE_MAX_TOOL_RESULT_CHARS ||
			Buffer.byteLength(JSON.stringify(payload)) > TOOL_PAYLOAD_BYTES
		) {
			throw new RemoteOperationError("too_large", "Tool result is too large to send");
		}
		return payload;
	}
	throw new RemoteOperationError("not_found", "Tool result was not found");
}

/**
 * A tool call's complete arguments and, once it ran, its result, for `tool.call`: a plugin's
 * view (`render_ui`) is the arguments themselves, which events and history cut to a preview.
 * The newest call wins should an id ever repeat; a call still running has no result.
 */
export function findToolCall(history: readonly HistoryEntry[], toolCallId: string): RemoteToolCall {
	let call: { toolName: string; args: string } | undefined;
	let result: { text: string; isError: boolean } | undefined;
	for (let index = history.length - 1; index >= 0 && !call; index -= 1) {
		const entry = history[index];
		if (entry?.type !== "message") continue;
		const message = entry.message;
		if (message.role === "toolResult" && message.toolCallId === toolCallId) {
			result ??= { text: textOf(message.content), isError: message.isError };
		} else if (message.role === "assistant") {
			for (const part of message.content) {
				if (part.type === "toolCall" && part.id === toolCallId) {
					call = { toolName: part.name, args: JSON.stringify(part.arguments ?? {}) };
				}
			}
		}
	}
	if (!call) throw new RemoteOperationError("not_found", "Tool call was not found");
	if (call.args.length + (result?.text.length ?? 0) > REMOTE_MAX_TOOL_RESULT_CHARS) {
		throw new RemoteOperationError("too_large", "Tool call is too large to send");
	}
	return {
		toolCallId,
		toolName: call.toolName,
		args: call.args,
		...(result ? { result: result.text, isError: result.isError } : {}),
	};
}

export function textOf(content: Message["content"]): string {
	if (typeof content === "string") return content;
	return content
		.filter((part): part is { type: "text"; text: string } => part.type === "text")
		.map((part) => part.text)
		.join("");
}

export function lastUserTimestamp(messages: readonly Message[]): number {
	for (let index = messages.length - 1; index >= 0; index -= 1) {
		const message = messages[index];
		if (message?.role === "user") return message.timestamp;
	}
	return 0;
}

/** Timestamp of the user message before the latest one, so the latest can still be announced. */
export function previousUserTimestamp(messages: readonly Message[]): number {
	let seenLatest = false;
	for (let index = messages.length - 1; index >= 0; index -= 1) {
		const message = messages[index];
		if (message?.role !== "user") continue;
		if (!seenLatest) {
			seenLatest = true;
			continue;
		}
		return message.timestamp;
	}
	return 0;
}

export function modelLabel(model: unknown): string | undefined {
	if (typeof model !== "object" || model === null) return undefined;
	const record = model as Record<string, unknown>;
	if (typeof record.name === "string" && record.name) return record.name;
	if (typeof record.id === "string" && record.id) return record.id;
	return undefined;
}

export function extractToolMedia(raw: unknown): RemoteToolMedia[] {
	let text: string;
	if (typeof raw === "string") {
		text = raw;
	} else {
		try {
			text = JSON.stringify(raw);
		} catch {
			return [];
		}
	}
	if (!text) return [];
	const out: RemoteToolMedia[] = [];
	const seen = new Set<string>();
	const push = (item: RemoteToolMedia) => {
		if (!item.path || seen.has(item.path) || out.length >= 8) return;
		seen.add(item.path);
		out.push(item);
	};

	const parseTag = (open: string, close: string, kind: "image" | "video", fallbackMime: string) => {
		let pos = 0;
		while (pos < text.length) {
			const start = text.indexOf(open, pos);
			if (start < 0) break;
			const end = text.indexOf(close, start + open.length);
			if (end < 0) break;
			const rawJson = text.slice(start + open.length, end).trim();
			pos = end + close.length;
			try {
				const parsed: unknown = JSON.parse(rawJson);
				if (!Array.isArray(parsed)) continue;
				for (const entry of parsed) {
					const m = normalizeMediaRecord(entry, kind, fallbackMime);
					if (m) push(m);
				}
			} catch {
				// Ignore malformed marker blocks.
			}
		}
	};

	parseTag("<astravia-images>", "</astravia-images>", "image", "image/png");
	parseTag("<astravia-videos>", "</astravia-videos>", "video", "video/mp4");

	if (out.length === 0) {
		try {
			const parsed: unknown = JSON.parse(text);
			if (typeof parsed === "object" && parsed !== null && !Array.isArray(parsed)) {
				const rec = parsed as Record<string, unknown>;
				if (Array.isArray(rec.images)) {
					for (const entry of rec.images) {
						const m = normalizeMediaRecord(entry, "image", "image/png");
						if (m) push(m);
					}
				}
				if (Array.isArray(rec.videos)) {
					for (const entry of rec.videos) {
						const m = normalizeMediaRecord(entry, "video", "video/mp4");
						if (m) push(m);
					}
				}
				if (Array.isArray(rec.files)) {
					for (const entry of rec.files) {
						const m = normalizeMediaRecord(entry, "file", "application/octet-stream");
						if (m) push(m);
					}
				}
				for (const key of ["filePath", "outputPath", "path"]) {
					const val = rec[key];
					if (typeof val === "string" && isRichMediaPath(val)) {
						const m = inferMediaFromPath(val);
						if (m) push(m);
					}
				}
			}
		} catch {
			// Plain text tool output.
		}
	}
	return out;
}

const RICH_IMAGE_EXT = new Set(["png", "jpg", "jpeg", "webp", "gif", "heic", "heif", "svg"]);
const RICH_VIDEO_EXT = new Set(["mp4", "m4v", "mov", "webm"]);
const RICH_DOC_EXT = new Set(["pptx", "ppt", "docx", "doc", "xlsx", "xls", "pdf"]);

function pathExt(value: string): string {
	const clean = value.split("?")[0] ?? value;
	const dot = clean.lastIndexOf(".");
	return dot > 0 ? clean.slice(dot + 1).toLowerCase() : "";
}

function isRichMediaPath(value: string): boolean {
	const ext = pathExt(value);
	return RICH_IMAGE_EXT.has(ext) || RICH_VIDEO_EXT.has(ext) || RICH_DOC_EXT.has(ext);
}

function mediaBaseName(rawPath: string): string {
	if (/^astravia-media:\/\//i.test(rawPath)) {
		try {
			const pathParam = new URL(rawPath).searchParams.get("path");
			if (pathParam) return basename(decodeURIComponent(pathParam));
		} catch {
			// Fall through to normal path parsing.
		}
	}
	return basename(rawPath.split("?")[0] ?? rawPath);
}

function inferMediaFromPath(rawPath: string): RemoteToolMedia | undefined {
	const trimmed = rawPath.trim();
	if (!trimmed) return undefined;
	const ext = pathExt(trimmed);
	const cleanName = mediaBaseName(trimmed) || trimmed;
	if (RICH_IMAGE_EXT.has(ext)) {
		return { kind: "image", path: trimmed, name: cleanName, mimeType: ext === "jpg" ? "image/jpeg" : `image/${ext}` };
	}
	if (RICH_VIDEO_EXT.has(ext)) {
		return {
			kind: "video",
			path: trimmed,
			name: cleanName,
			mimeType: ext === "mov" ? "video/quicktime" : `video/${ext}`,
		};
	}
	if (RICH_DOC_EXT.has(ext)) {
		const mime =
			ext === "pdf"
				? "application/pdf"
				: ext === "pptx"
					? "application/vnd.openxmlformats-officedocument.presentationml.presentation"
					: ext === "docx"
						? "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
						: ext === "xlsx"
							? "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
							: "application/octet-stream";
		return { kind: "file", path: trimmed, name: cleanName, mimeType: mime };
	}
	return undefined;
}

function normalizeMediaRecord(
	value: unknown,
	defaultKind: RemoteToolMedia["kind"],
	fallbackMime: string,
): RemoteToolMedia | undefined {
	if (typeof value !== "object" || value === null || Array.isArray(value)) return undefined;
	const rec = value as Record<string, unknown>;
	const rawPath =
		typeof rec.url === "string" && rec.url.trim()
			? rec.url.trim()
			: typeof rec.path === "string" && rec.path.trim()
				? rec.path.trim()
				: typeof rec.filePath === "string" && rec.filePath.trim()
					? rec.filePath.trim()
					: "";
	if (!rawPath) return undefined;
	const mimeType = typeof rec.mimeType === "string" && rec.mimeType.trim() ? rec.mimeType.trim() : fallbackMime;
	const rawName = typeof rec.name === "string" && rec.name.trim() ? rec.name.trim() : mediaBaseName(rawPath);
	const fallbackExt = defaultKind === "image" ? ".png" : defaultKind === "video" ? ".mp4" : "";
	const name = rawName && rawName !== "." ? rawName : `${defaultKind}${fallbackExt}`;
	const title =
		typeof rec.title === "string" && rec.title.trim()
			? rec.title.trim()
			: typeof rec.prompt === "string" && rec.prompt.trim()
				? rec.prompt.trim()
				: undefined;
	const width = typeof rec.width === "number" && Number.isFinite(rec.width) ? rec.width : undefined;
	const height = typeof rec.height === "number" && Number.isFinite(rec.height) ? rec.height : undefined;
	const durationSeconds =
		typeof rec.durationSeconds === "number" && Number.isFinite(rec.durationSeconds) ? rec.durationSeconds : undefined;
	return {
		kind: defaultKind,
		path: rawPath,
		name,
		mimeType,
		...(title ? { title } : {}),
		...(width !== undefined ? { width } : {}),
		...(height !== undefined ? { height } : {}),
		...(durationSeconds !== undefined ? { durationSeconds } : {}),
	};
}

/** Bounded snippets must not split a UTF-16 surrogate pair on the wire. */
export function sessionSnippet(text: string, limit = 512): string {
	if (text.length <= limit) return text;
	return text
		.slice(0, limit)
		.replace(/[\uD800-\uDBFF]$/, "")
		.concat("…");
}

export function preview(value: unknown): string {
	let text: string;
	try {
		text = typeof value === "string" ? value : JSON.stringify(value);
	} catch {
		text = String(value);
	}
	if (typeof text !== "string") return "";
	return sessionSnippet(text, PREVIEW_CHARS);
}

export function safeErrorMessage(error: unknown): string {
	if (typeof error === "object" && error !== null && "message" in error && typeof error.message === "string") {
		return error.message.slice(0, 200);
	}
	return "Desktop turn failed";
}

export function describe(error: unknown): string {
	return error instanceof Error ? error.message : String(error);
}

function epochMs(value: unknown): number | undefined {
	if (typeof value === "number") return value;
	if (typeof value === "string") {
		const parsed = Date.parse(value);
		return Number.isNaN(parsed) ? undefined : parsed;
	}
	return undefined;
}

export function projectDisplayName(cwd: string, name?: string): string {
	return name?.trim() || basename(cwd) || cwd;
}

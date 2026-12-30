import type {
	RemoteFileInfo,
	RemoteResourceCategory,
	RemoteResourceItem,
	RemoteResourceListRequest,
	RemoteResourceOrigin,
	RemoteSessionSummary,
} from "@astravia/remote-control";
import { sha256Hex } from "@astravia/remote-control";
import type { HistoryEntry } from "@astravia/runtime-core";
import { extractToolMedia, textOf } from "./remote-transcript.js";

const DEFAULT_MAX_SESSIONS = 40;
const DEFAULT_LIMIT = 200;
const MAX_LIMIT = 400;
const MAX_CANDIDATES_PER_SESSION = 60;
const MAX_PATH_LENGTH = 512;

const ORIGIN_PRIORITY: Readonly<Record<RemoteResourceOrigin, number>> = {
	tool_media: 4,
	upload: 3,
	tool_file: 2,
	reply_link: 1,
};

const IMAGE_EXTENSIONS = new Set([
	"png",
	"jpg",
	"jpeg",
	"webp",
	"gif",
	"heic",
	"heif",
	"svg",
	"bmp",
	"ico",
	"tif",
	"tiff",
]);
const VIDEO_EXTENSIONS = new Set(["mp4", "m4v", "mov", "webm"]);
const DOCUMENT_EXTENSIONS = new Set([
	"pdf",
	"ppt",
	"pptx",
	"key",
	"doc",
	"docx",
	"pages",
	"xls",
	"xlsx",
	"numbers",
	"csv",
	"tsv",
	"md",
	"markdown",
	"mdx",
	"html",
	"htm",
	"xhtml",
	"rtf",
]);
const CODE_EXTENSIONS = new Set([
	"txt",
	"log",
	"json",
	"xml",
	"yaml",
	"yml",
	"toml",
	"ts",
	"tsx",
	"js",
	"jsx",
	"py",
	"go",
	"swift",
	"kt",
	"java",
	"rs",
	"c",
	"cpp",
	"h",
	"cs",
	"rb",
	"php",
	"sh",
	"bash",
	"zsh",
	"sql",
	"css",
	"scss",
	"vue",
	"svelte",
	"ini",
	"conf",
]);

const TOOL_PATH_KEYS = ["path", "file_path", "filePath", "output_path", "outputPath", "target_path", "destination"];

const MARKDOWN_LINK_PATTERN = /\[[^\]]*\]\(([^)]+)\)/g;
const REMOTE_UPLOAD_PATH_PATTERN = /((?:~\/|\/|[A-Za-z]:[\\/])[^\s"'`<>()]*remote-uploads[^\s"'`<>()]*)/g;
const FILE_SCHEME_PATTERN = /((?:file|astravia-file|astravia-media):\/\/[^\s"'`<>)]+)/gi;

export interface SessionResourceCandidate {
	readonly rawPath: string;
	readonly origin: RemoteResourceOrigin;
	readonly kindHint?: string;
	readonly at?: number;
}

export interface RemoteResourceSessionRef {
	readonly summary: RemoteSessionSummary;
	readonly cwd: string;
}

export interface CollectRemoteResourcesOptions {
	readonly request?: RemoteResourceListRequest;
	readonly maxSessions?: number;
}

function extensionOf(name: string): string {
	const clean = name.split("?")[0] ?? name;
	const dot = clean.lastIndexOf(".");
	return dot > 0 ? clean.slice(dot + 1).toLowerCase() : "";
}

/** Shared resource category classifier matching the MouliMouli Cloud API taxonomy. */
export function classifyRemoteResourceCategory(
	name: string,
	mimeType: string,
	kindHint?: string,
): RemoteResourceCategory {
	const normKind = (kindHint ?? "").trim().toLowerCase();
	const normMime = (mimeType.split(";")[0] ?? "").trim().toLowerCase();
	const ext = extensionOf(name);

	if (normKind === "image" || normMime.startsWith("image/") || IMAGE_EXTENSIONS.has(ext)) {
		return "image";
	}
	if (normKind === "video" || normMime.startsWith("video/") || VIDEO_EXTENSIONS.has(ext)) {
		return "video";
	}
	if (
		normKind === "html" ||
		normKind === "slides" ||
		normKind === "chart" ||
		normKind === "pptx" ||
		normKind === "docx" ||
		normKind === "xlsx" ||
		normKind === "pdf" ||
		DOCUMENT_EXTENSIONS.has(ext)
	) {
		return "document";
	}
	if (
		normMime === "application/pdf" ||
		normMime === "text/html" ||
		normMime === "application/xhtml+xml" ||
		normMime === "text/markdown" ||
		normMime === "text/csv" ||
		normMime === "text/tab-separated-values" ||
		normMime === "application/rtf" ||
		normMime.includes("wordprocessingml") ||
		normMime.includes("presentationml") ||
		normMime.includes("spreadsheetml") ||
		normMime === "application/msword" ||
		normMime === "application/vnd.ms-excel" ||
		normMime === "application/vnd.ms-powerpoint"
	) {
		return "document";
	}
	if (
		CODE_EXTENSIONS.has(ext) ||
		normMime.startsWith("text/") ||
		normMime === "application/json" ||
		normMime === "application/xml" ||
		normMime === "application/javascript"
	) {
		return "code";
	}
	return "other";
}

function cleanCandidatePath(raw: string): string | undefined {
	let value = raw.trim();
	if (!value) return undefined;
	if (value.startsWith("<") && value.endsWith(">")) {
		value = value.slice(1, -1).trim();
	}
	// Strip trailing markdown title if present, e.g. `(path/to/file.md "title")`.
	const titleMatch = value.match(/^(\S+)\s+["'][^"']*["']$/);
	if (titleMatch?.[1]) {
		value = titleMatch[1];
	}
	// Strip trailing line anchor like `#L12` or `:12:4`.
	value = value.replace(/#L\d+(?:-L\d+)?$/i, "");
	if (!value || value.length > MAX_PATH_LENGTH || /[\r\n\0]/.test(value)) return undefined;
	if (value.startsWith("#")) return undefined;
	if (/^(?:https?|mailto|tel|data|javascript):/i.test(value)) return undefined;
	// Ignore bare directories / glob patterns.
	if (value.endsWith("/") || value.endsWith("\\") || value.includes("*")) return undefined;
	// Ignore trailing punctuation commonly stuck to inline paths.
	value = value.replace(/[.,;:]+$/, "");
	return value || undefined;
}

function extractMarkdownLinkTargets(text: string): string[] {
	const results: string[] = [];
	MARKDOWN_LINK_PATTERN.lastIndex = 0;
	let match = MARKDOWN_LINK_PATTERN.exec(text);
	while (match !== null) {
		const target = match[1];
		if (target) {
			const cleaned = cleanCandidatePath(target);
			if (cleaned) results.push(cleaned);
		}
		match = MARKDOWN_LINK_PATTERN.exec(text);
	}
	return results;
}

function epochMs(value: unknown): number | undefined {
	if (typeof value === "number" && Number.isFinite(value)) return value;
	if (typeof value === "string") {
		const parsed = Date.parse(value);
		return Number.isNaN(parsed) ? undefined : parsed;
	}
	return undefined;
}

/**
 * Extracts file path candidates referenced in one session's transcript history.
 * Candidates are unverified; callers MUST resolve and validate every path through
 * `RemoteFiles.stat` so the desktop's preview scope and phone blocklist apply.
 */
export function extractSessionResourceCandidates(history: readonly HistoryEntry[]): SessionResourceCandidate[] {
	const byKey = new Map<string, SessionResourceCandidate>();

	const record = (raw: string | undefined, origin: RemoteResourceOrigin, kindHint?: string, at?: number) => {
		if (!raw) return;
		const cleaned = cleanCandidatePath(raw);
		if (!cleaned) return;
		const existing = byKey.get(cleaned);
		if (existing) {
			const nextOrigin = ORIGIN_PRIORITY[origin] > ORIGIN_PRIORITY[existing.origin] ? origin : existing.origin;
			const nextAt = Math.max(existing.at ?? 0, at ?? 0) || undefined;
			byKey.set(cleaned, {
				rawPath: cleaned,
				origin: nextOrigin,
				kindHint: existing.kindHint ?? kindHint,
				at: nextAt,
			});
			return;
		}
		if (byKey.size >= MAX_CANDIDATES_PER_SESSION) return;
		byKey.set(cleaned, { rawPath: cleaned, origin, ...(kindHint ? { kindHint } : {}), ...(at ? { at } : {}) });
	};

	for (let index = history.length - 1; index >= 0; index -= 1) {
		const entry = history[index];
		if (!entry || entry.type !== "message") continue;
		const message = entry.message;
		const at = epochMs(message.timestamp);

		if (message.role === "user") {
			const text = textOf(message.content);
			if (!text) continue;
			for (const target of extractMarkdownLinkTargets(text)) {
				record(target, "upload", undefined, at);
			}
			REMOTE_UPLOAD_PATH_PATTERN.lastIndex = 0;
			let uploadMatch = REMOTE_UPLOAD_PATH_PATTERN.exec(text);
			while (uploadMatch !== null) {
				record(uploadMatch[1], "upload", undefined, at);
				uploadMatch = REMOTE_UPLOAD_PATH_PATTERN.exec(text);
			}
			FILE_SCHEME_PATTERN.lastIndex = 0;
			let schemeMatch = FILE_SCHEME_PATTERN.exec(text);
			while (schemeMatch !== null) {
				record(schemeMatch[1], "upload", undefined, at);
				schemeMatch = FILE_SCHEME_PATTERN.exec(text);
			}
			continue;
		}

		if (message.role === "assistant") {
			for (const part of message.content) {
				if (part.type === "toolCall") {
					const args =
						typeof part.arguments === "object" && part.arguments !== null && !Array.isArray(part.arguments)
							? (part.arguments as Record<string, unknown>)
							: undefined;
					if (args) {
						for (const key of TOOL_PATH_KEYS) {
							const value = args[key];
							if (typeof value === "string") {
								record(value, "tool_file", undefined, at);
							}
						}
					}
				} else if (part.type === "text" && part.text) {
					for (const media of extractToolMedia(part.text)) {
						record(media.path, "tool_media", media.kind, at);
					}
					for (const target of extractMarkdownLinkTargets(part.text)) {
						record(target, "reply_link", undefined, at);
					}
				}
			}
			continue;
		}

		if (message.role === "toolResult") {
			const fullText = textOf(message.content);
			if (!fullText) continue;
			for (const media of extractToolMedia(fullText)) {
				record(media.path, "tool_media", media.kind, at);
			}
		}
	}

	return [...byKey.values()];
}

const VALID_CATEGORIES = new Set<RemoteResourceCategory>(["image", "video", "document", "code", "other"]);

export function readResourceListRequest(payload: unknown): RemoteResourceListRequest {
	if (typeof payload !== "object" || payload === null || Array.isArray(payload)) {
		return {};
	}
	const rec = payload as Record<string, unknown>;
	const rawCategory = typeof rec.category === "string" ? rec.category.trim().toLowerCase() : "";
	const category = VALID_CATEGORIES.has(rawCategory as RemoteResourceCategory)
		? (rawCategory as RemoteResourceCategory)
		: undefined;
	const query = typeof rec.query === "string" && rec.query.trim() ? rec.query.trim() : undefined;
	const sessionId = typeof rec.sessionId === "string" && rec.sessionId.trim() ? rec.sessionId.trim() : undefined;
	const limit =
		typeof rec.limit === "number" && Number.isFinite(rec.limit)
			? Math.max(1, Math.min(MAX_LIMIT, Math.floor(rec.limit)))
			: undefined;
	return {
		...(category ? { category } : {}),
		...(query ? { query } : {}),
		...(sessionId ? { sessionId } : {}),
		...(limit !== undefined ? { limit } : {}),
	};
}

/**
 * Aggregates and validates files referenced across desktop sessions.
 * Every candidate goes through `statFile` (backed by `RemoteFiles.stat`), so missing,
 * directory, out-of-scope, and sensitive paths are automatically excluded.
 */
export async function collectRemoteResources(
	sessions: readonly RemoteResourceSessionRef[],
	readHistory: (session: RemoteResourceSessionRef) => readonly HistoryEntry[],
	statFile: (cwd: string, path: string) => Promise<RemoteFileInfo | undefined>,
	options: CollectRemoteResourcesOptions = {},
): Promise<RemoteResourceItem[]> {
	const request = options.request ?? {};
	const maxSessions = options.maxSessions ?? DEFAULT_MAX_SESSIONS;
	const limit = Math.max(1, Math.min(MAX_LIMIT, request.limit ?? DEFAULT_LIMIT));
	const queryNeedle = request.query?.trim().toLowerCase() ?? "";

	const targetSessions = request.sessionId
		? sessions.filter((s) => s.summary.id === request.sessionId)
		: sessions.slice(0, maxSessions);

	const deduped = new Map<string, RemoteResourceItem>();

	for (const session of targetSessions) {
		let history: readonly HistoryEntry[];
		try {
			history = readHistory(session);
		} catch {
			continue;
		}
		const candidates = extractSessionResourceCandidates(history);
		for (const candidate of candidates) {
			let info: RemoteFileInfo | undefined;
			try {
				info = await statFile(session.cwd, candidate.rawPath);
			} catch {
				continue;
			}
			if (!info || info.isDirectory) continue;

			const category = classifyRemoteResourceCategory(info.name, info.mimeType, candidate.kindHint);
			if (request.category && category !== request.category) continue;

			const sessionTitle = session.summary.title || session.summary.preview || session.summary.projectName;
			if (queryNeedle) {
				const haystack =
					`${info.name}\0${info.displayPath}\0${sessionTitle}\0${session.summary.projectName}`.toLowerCase();
				if (!haystack.includes(queryNeedle)) continue;
			}

			const dedupeKey = `${session.summary.id}\0${info.path}`;
			const existing = deduped.get(dedupeKey);
			const modifiedAt = info.modifiedAt || candidate.at || session.summary.updatedAt;
			if (existing) {
				const bestOrigin =
					ORIGIN_PRIORITY[candidate.origin] > ORIGIN_PRIORITY[existing.origin]
						? candidate.origin
						: existing.origin;
				deduped.set(dedupeKey, {
					...existing,
					origin: bestOrigin,
					modifiedAt: Math.max(existing.modifiedAt, modifiedAt),
				});
				continue;
			}

			deduped.set(dedupeKey, {
				id: sha256Hex(dedupeKey).slice(0, 24),
				sessionId: session.summary.id,
				sessionTitle,
				projectCwd: session.summary.projectCwd,
				projectName: session.summary.projectName,
				path: info.path,
				displayPath: info.displayPath,
				name: info.name,
				mimeType: info.mimeType,
				category,
				origin: candidate.origin,
				size: info.size,
				modifiedAt,
			});
		}
	}

	return [...deduped.values()]
		.sort((a, b) => (b.modifiedAt !== a.modifiedAt ? b.modifiedAt - a.modifiedAt : a.name.localeCompare(b.name)))
		.slice(0, limit);
}

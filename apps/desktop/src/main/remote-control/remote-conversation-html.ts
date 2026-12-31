import type { ImageContent } from "@astravia/ai";
import type { HistoryEntry } from "@astravia/runtime-core";
import { RemoteOperationError } from "./remote-error-mapping.js";
import { MAX_SNAPSHOT_BYTES } from "./remote-text-snapshots.js";
import { textOf } from "./remote-transcript.js";
import { historyUserPrompt, presentUserPrompt } from "./remote-user-turn.js";

interface Labels {
	readonly user: string;
	readonly assistant: string;
	readonly image: string;
}

function escapeHtml(text: string): string {
	return text.replaceAll("&", "&amp;").replaceAll("<", "&lt;").replaceAll(">", "&gt;").replaceAll('"', "&quot;");
}

function photo({ mimeType, data }: ImageContent, label: string): string {
	if (
		!["image/jpeg", "image/png", "image/webp", "image/gif"].includes(mimeType) ||
		!data ||
		data.length % 4 ||
		!/^[a-zA-Z0-9+/]+={0,2}$/.test(data)
	) {
		throw new RemoteOperationError("invalid_frame", "Unsupported inline image");
	}
	return `<img src="data:${mimeType};base64,${data}" alt="${escapeHtml(label)}">`;
}

const header = `<!doctype html>
<html><head><meta charset="utf-8">
<meta http-equiv="Content-Security-Policy" content="default-src 'none'; img-src data:; style-src 'unsafe-inline'; base-uri 'none'; form-action 'none'">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>MouliMouli</title>
<style>
:root{color-scheme:light dark;font:16px/1.65 system-ui,sans-serif;--ink:#20312d;--soft:#eff6f2;--accent:#26644e;--paper:#fff}
body{background:var(--paper);color:var(--ink);max-width:46rem;margin:auto;padding:1.25rem}
header{font-weight:700;font-size:1.2rem;letter-spacing:-.03em;padding:.5rem 0 1rem;border-bottom:1px solid #8c999640}
article{margin:2rem 0;overflow-wrap:anywhere}h2{color:var(--accent);font-size:.87rem;margin:0 0 .45rem}
.user{padding:1rem 1.3rem;background:var(--soft);border-radius:1.2rem;margin-left:8%}
p{white-space:pre-wrap;margin:0}img{display:block;max-width:100%;height:auto;margin-top:.8rem;border-radius:.55rem}
@media(prefers-color-scheme:dark){:root{--paper:#16201e;--ink:#e7efed;--soft:#223531;--accent:#92dcb9}}
@media print{article{break-inside:avoid}body{padding:0}}
</style></head><body><header>MouliMouli</header><main>`;

const footer = "</main></body></html>";

/** A static document from the same branch as Markdown. Never resolve attachment paths or fetch a URL. */
export function conversationHtml(history: readonly HistoryEntry[], labels: Labels): string {
	const turns: string[] = [];
	let bytes = Buffer.byteLength(header) + Buffer.byteLength(footer);
	const tooLarge = () => new RemoteOperationError("too_large", "HTML exceeds the mobile limit");
	for (const [position, entry] of history.entries()) {
		if (entry.type !== "message") continue;
		const { message } = entry;
		if (message.role !== "user" && message.role !== "assistant") continue;
		const body = textOf(message.content);
		const prompt = message.role === "user" ? historyUserPrompt(history, position, message, body) : undefined;
		const text = prompt ? presentUserPrompt(prompt).display.text : body;
		const images = prompt?.images ?? [];
		if (!text.trim() && !images.length) continue;
		if (turns.length) bytes++;
		if (bytes + text.length + images.reduce((sum, image) => sum + image.data.length, 0) > MAX_SNAPSHOT_BYTES)
			throw tooLarge();
		const content =
			(text ? `<p dir="auto">${escapeHtml(text)}</p>` : "") +
			images.map((image) => photo(image, labels.image)).join("");
		const turn = `<article class="${message.role}"><h2>${escapeHtml(labels[message.role])}</h2>${content}</article>`;
		bytes += Buffer.byteLength(turn);
		if (bytes > MAX_SNAPSHOT_BYTES) throw tooLarge();
		turns.push(turn);
	}
	return turns.length ? header + turns.join("\n") + footer : "";
}

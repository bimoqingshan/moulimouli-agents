import { win32 } from "node:path";
import type { UserMessage } from "@astravia/ai";
import type { RemoteMessageVersion } from "@astravia/remote-control";
import type { HistoryEntry, PromptRequest } from "@astravia/runtime-core";
import { userAuthoredText } from "../../renderer/shared/conversation/attachment-only-text.js";
import { promptResourceRefSchema } from "../conversations/prompt-request-schema.js";
import { queueDisplayText } from "./remote-queue-drafts.js";

/** Read the records attached to this turn, stopping at the preceding message boundary. */
export function historyUserPrompt(
	history: readonly HistoryEntry[],
	position: number,
	message: UserMessage,
	text: string,
): PromptRequest {
	const prompt: PromptRequest = { text };
	if (typeof message.content !== "string") {
		const images = message.content.filter((part) => part.type === "image");
		if (images.length) prompt.images = images;
	}
	for (let i = position - 1; i >= 0; i--) {
		const entry = history[i]!;
		if (entry.type === "message" || entry.type === "compaction" || entry.type === "error") break;
		if (entry.type === "prompt_attachments_marker") prompt.attachments ??= entry.attachments;
		if (entry.type === "prompt_ref_marker") prompt.promptRef ??= entry.promptRef;
		if (!prompt.promptRef && entry.type === "custom_marker" && entry.customType === "skill_expansion") {
			const { details } = entry;
			if (details && typeof details === "object" && "promptRef" in details) {
				const ref = promptResourceRefSchema.safeParse(details.promptRef);
				if (ref.success) prompt.promptRef = { kind: ref.data.kind, name: ref.data.name };
			}
		}
	}
	return prompt;
}

/** The editor needs exact indices. Transcript previews may show the first 100 visible items. */
export function presentUserPrompt(prompt: PromptRequest) {
	const references = prompt.promptRef ? [prompt.promptRef] : (prompt.promptRefs ?? []);
	const parts: NonNullable<RemoteMessageVersion["materials"]> = [
		...(prompt.attachments ?? []).map(({ kind, path }) => ({ kind, name: win32.basename(path) })),
		...(prompt.images ?? []).map(() => ({ kind: "image" as const })),
		...references.map(({ name }) => ({ kind: "reference" as const, name: win32.basename(name) })),
	];
	const materials = parts
		.slice(0, 100)
		.filter(({ name }) => name === undefined || (name.length > 0 && name.length <= 256));
	const text = parts.length ? queueDisplayText(userAuthoredText(prompt.text)) : prompt.text;
	return { display: { text, materials }, complete: materials.length === parts.length };
}

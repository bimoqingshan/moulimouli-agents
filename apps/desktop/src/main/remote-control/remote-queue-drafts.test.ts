import { afterEach, expect, it, vi } from "vitest";
import { ATTACHMENT_ONLY_PROMPT_TEXT } from "../../renderer/shared/conversation/attachment-only-text.js";
import { queueDisplayText, RemoteQueueDrafts } from "./remote-queue-drafts.js";

const scope = { deviceId: "phone", sessionKey: "chat" };
const original = {
	id: "queued",
	text: 'Check @"/folder/annual report.md" and @C:\\folder\\note.md',
	attachments: [
		{ kind: "file" as const, path: "/folder/annual report.md" },
		{ kind: "file" as const, path: "C:\\folder\\note.md" },
	],
};
const runtime = {
	peekQueuedMessage: () => original,
	removeQueuedMessage: () => true,
};

function preview(store: RemoteQueueDrafts) {
	const offer = store.offer(scope, original.id, original);
	if (!("materials" in offer) || !offer.materials) throw new Error("missing file references");
	return { id: offer.materials.id, text: offer.text };
}

afterEach(() => {
	vi.useRealTimers();
});

it("only shortens attachment tokens, leaving surrounding text and punctuation untouched", () => {
	expect(queueDisplayText('Compare /docs/id to @/docs/id, @"/docs/id" and email@/docs/id')).toBe(
		'Compare /docs/id to @id, @"id" and email@/docs/id',
	);
	expect(queueDisplayText(original.text)).toBe('Check @"annual report.md" and @note.md');
	expect(queueDisplayText("See @/docs/report.md, then /docs/report.md.bak")).toBe(
		"See @report.md, then /docs/report.md.bak",
	);
	expect(queueDisplayText("/skill:Review\n@/docs/annual report.md\nCompare @/docs/picture.png.")).toBe(
		"/skill:Review\n@annual report.md\nCompare @picture.png.",
	);
});

it("expires 30 minutes after taking the message back and forgets a deleted chat immediately", async () => {
	vi.useFakeTimers({ toFake: ["setTimeout", "clearTimeout"] });
	const store = new RemoteQueueDrafts();
	const draft = preview(store);
	vi.advanceTimersByTime(29 * 60_000);
	store.take(scope, draft.id, original.id, runtime, "runtime");
	vi.advanceTimersByTime(60_000);
	await expect(
		store.send(scope, draft.id, draft.text, async () => {
			throw new Error("admission rejected");
		}),
	).rejects.toThrow("admission rejected");
	vi.advanceTimersByTime(29 * 60_000);
	const submit = vi.fn(async () => ({ accepted: true as const }));
	await expect(store.send(scope, draft.id, draft.text, submit)).rejects.toMatchObject({ code: "not_found" });
	const next = preview(store);
	store.take(scope, next.id, original.id, runtime, "runtime");
	store.forgetSession(scope.sessionKey);
	await expect(store.send(scope, next.id, next.text, submit)).rejects.toMatchObject({ code: "not_found" });
	expect(submit).not.toHaveBeenCalled();
});

it("submits an unchanged draft with the original inline tokens and excludes a second concurrent sender", async () => {
	const store = new RemoteQueueDrafts();
	const draft = preview(store);
	store.take(scope, draft.id, original.id, runtime, "runtime");
	let accept!: () => void;
	const gate = new Promise<void>((resolve) => {
		accept = resolve;
	});
	const sending = store.send(scope, draft.id, draft.text, async (prompt) => {
		expect(prompt).toEqual({ text: original.text, attachments: original.attachments });
		await gate;
		return { accepted: true };
	});
	const duplicate = vi.fn(async () => ({ accepted: true as const }));
	await expect(store.send(scope, draft.id, draft.text, duplicate)).rejects.toMatchObject({ code: "not_found" });
	accept();
	await expect(sending).resolves.toEqual({ accepted: true });
	await expect(store.send(scope, draft.id, draft.text, duplicate)).rejects.toMatchObject({ code: "not_found" });
	expect(duplicate).not.toHaveBeenCalled();
});

it("keeps an attachment-only draft editable without showing the model's placeholder as user input", async () => {
	const store = new RemoteQueueDrafts();
	const item = { ...original, text: ATTACHMENT_ONLY_PROMPT_TEXT };
	const offer = store.offer(scope, item.id, item);
	if (!("materials" in offer) || !offer.materials) throw new Error("missing file references");
	expect(offer.text).toBe("");
	store.take(scope, offer.materials.id, item.id, { ...runtime, peekQueuedMessage: () => item }, "runtime");
	await store.send(scope, offer.materials.id, "compare these", async (prompt) => {
		expect(prompt).toEqual({ text: "compare these", attachments: item.attachments });
		return { accepted: true };
	});
});

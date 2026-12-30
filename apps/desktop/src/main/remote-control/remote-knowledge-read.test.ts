import { mkdtemp, rm, writeFile } from "node:fs/promises";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { REMOTE_FILE_CHUNK_BYTES } from "@astravia/remote-control";
import { expect, it } from "vitest";
import { knowledgeRange, readKnowledgeContent } from "./remote-knowledge-read.js";

it("reassembles large knowledge files, rejects version drift and preserves single-frame readers", async () => {
	const root = await mkdtemp(join(tmpdir(), "knowledge-test-"));
	try {
		const file = { name: "notes.pdf", mimeType: "application/pdf", isWiki: false };
		const path = join(root, file.name);
		await writeFile(path, "a");
		expect(await readKnowledgeContent(path, file)).toMatchObject({ size: 1, dataBase64: "YQ==" });
		const source = Buffer.alloc(REMOTE_FILE_CHUNK_BYTES + 17, 8);
		await writeFile(path, source);
		await expect(readKnowledgeContent(path, file)).rejects.toMatchObject({ code: "too_large" });
		const first = await readKnowledgeContent(path, file, knowledgeRange({ offset: 0, length: source.length }));
		if (!("data" in first)) throw new Error("expected chunk");
		expect(first.totalSize).toBe(source.length);
		const offset = REMOTE_FILE_CHUNK_BYTES;
		const second = await readKnowledgeContent(path, file, knowledgeRange({ offset, modifiedAt: first.modifiedAt }));
		if (!("data" in second)) throw new Error("expected chunk");
		expect(
			Buffer.concat([Buffer.from(first.data, "base64"), Buffer.from(second.data, "base64")]).equals(source),
		).toBe(true);
		await expect(
			readKnowledgeContent(path, file, knowledgeRange({ offset, modifiedAt: first.modifiedAt + 1 })),
		).rejects.toMatchObject({ code: "file_changed" });
		expect(() => knowledgeRange({ offset })).toThrow();
		expect(() => knowledgeRange({ offset: -1 })).toThrow();
	} finally {
		await rm(root, { recursive: true, force: true });
	}
});

import { link, mkdir, mkdtemp, rename, rm, symlink, writeFile } from "node:fs/promises";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { afterEach, beforeEach, describe, expect, it } from "vitest";
import { allowProjectRoot } from "../filesystem/filesystem-service.js";
import { remoteFileReferences } from "./remote-file-references.js";

describe("phone project references", () => {
	let root: string;
	let cwd: string;
	beforeEach(async () => {
		root = await mkdtemp(join(tmpdir(), "prompt-refs-"));
		cwd = join(root, "first");
		for (const project of [cwd, join(root, "second")]) {
			allowProjectRoot(project);
			await mkdir(join(project, "读我"), { recursive: true });
			await writeFile(join(project, "读我", "a b.md"), "text");
		}
	});
	afterEach(async () => {
		await rm(root, { force: true, recursive: true });
	});

	it("lists relative files and directories using the desktop index and turns only verified choices into attachments", async () => {
		await writeFile(join(cwd, "cover.PNG"), "image");
		await writeFile(join(cwd, ".env"), "");
		await writeFile(join(cwd, "private.key"), "");
		await link(join(cwd, "private.key"), join(cwd, "alias"));
		await symlink(root, join(cwd, "outside"), "dir");
		const result = await remoteFileReferences.search(cwd, "");
		expect(result.hasMore).toBe(false);
		expect(result.entries.map((item) => item.path).sort()).toEqual(["cover.PNG", "读我", "读我/a b.md"]);
		expect(JSON.stringify(result)).not.toContain(root);
		const { entries } = await remoteFileReferences.search(cwd, "A B");
		expect(entries).toHaveLength(1);
		const directory = result.entries.find((e) => e.isDirectory);
		const image = result.entries.find((e) => e.path === "cover.PNG");
		expect(await remoteFileReferences.resolve(cwd, [directory, ...entries, image])).toEqual([
			{ kind: "directory", path: join(cwd, "读我") },
			{ kind: "file", path: join(cwd, "读我", "a b.md") },
			{ kind: "image", path: join(cwd, "cover.PNG") },
		]);
		await expect(remoteFileReferences.resolve(join(root, "second"), entries)).rejects.toMatchObject({
			code: "file_changed",
		});
		await rename(join(cwd, "读我"), join(cwd, "other"));
		await symlink(join(root, "second", "读我"), join(cwd, "读我"), "dir");
		await expect(remoteFileReferences.resolve(cwd, entries)).rejects.toMatchObject({ code: "forbidden" });
	});

	it("rejects replaced and missing targets, duplicates, hidden paths, SSH and oversized selections", async () => {
		const { entries } = await remoteFileReferences.search(cwd, ".md");
		const ref = entries[0]!;
		for (const path of ["../a", ".git/HEAD", "x.pem", "/home/name", "a/.hidden", "a\\b"]) {
			await expect(remoteFileReferences.resolve(cwd, [{ ...ref, path }])).rejects.toBeDefined();
		}
		for (const invalid of [null, "file", [], [ref, ref], Array(7).fill(ref), [{ ...ref, isDirectory: "false" }]]) {
			await expect(remoteFileReferences.resolve(cwd, invalid)).rejects.toMatchObject({ code: "invalid_frame" });
		}
		await expect(remoteFileReferences.search("ssh://host/tmp", "")).rejects.toMatchObject({ code: "forbidden" });
		await expect(remoteFileReferences.search(cwd, "x".repeat(201))).rejects.toMatchObject({ code: "invalid_frame" });
		await rename(join(cwd, ref.path), join(cwd, "old.md"));
		await expect(remoteFileReferences.resolve(cwd, [ref])).rejects.toMatchObject({ code: "file_changed" });
		await writeFile(join(cwd, ref.path), "new text");
		await expect(remoteFileReferences.resolve(cwd, [ref])).rejects.toMatchObject({ code: "file_changed" });
	});

	it("returns bounded results and ranks the exact name first", async () => {
		for (let i = 0; i < 53; i++) await writeFile(join(cwd, `a${i}main.ts`), "");
		await writeFile(join(cwd, "main.ts"), "");
		const result = await remoteFileReferences.search(cwd, "main.ts");
		expect(result.entries[0]?.path).toBe("main.ts");
		expect(result.hasMore).toBe(true);
		expect(result.entries).toHaveLength(50);
	});
});

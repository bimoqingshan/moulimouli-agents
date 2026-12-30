import { chmod, link, mkdir, mkdtemp, readdir, readFile, rm, stat, symlink, writeFile } from "node:fs/promises";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { afterEach, beforeEach, describe, expect, it } from "vitest";
import { getFileRevision } from "../filesystem/editable-text.js";
import {
	allowProjectRoot,
	assertFilesystemRealPathWithinProject,
	readEditableTextFile,
	saveEditableTextFile,
} from "../filesystem/filesystem-service.js";
import { RemoteOperationError } from "./remote-error-mapping.js";
import { RemoteFileEditor } from "./remote-file-editor.js";

describe("paired phone editing a local file", () => {
	const path = "docs/说明 1.md";
	const original = "\uFEFFhello\r\n";
	let root: string;
	let cwd: string;
	let target: string;
	let allowed: boolean;
	let editor: RemoteFileEditor;

	beforeEach(async () => {
		root = await mkdtemp(join(tmpdir(), "phone-editor-"));
		cwd = join(root, "project");
		target = join(cwd, path);
		await mkdir(join(cwd, "docs"), { recursive: true });
		await writeFile(target, original, { mode: 0o640 });
		allowed = true;
		editor = new RemoteFileEditor(async (name) => {
			if (!allowed || !name.startsWith(cwd)) throw new Error("not permitted");
		});
	});
	afterEach(async () => {
		await rm(root, { force: true, recursive: true });
	});

	it("opens a snapshot, saves edits, and can continue editing from the returned revision", async () => {
		const snapshot = await editor.edit(cwd, { path });
		expect(snapshot).toEqual({ version: getFileRevision(Buffer.from(original)), text: "hello\r\n" });
		const mode = (await stat(target)).mode;
		const text = "  改动 🐈\r\n\r\n";
		const saved = await editor.save(cwd, { path, version: snapshot.version, text });
		expect(await readFile(target, "utf8")).toBe(`\uFEFF${text}`);
		expect((await stat(target)).mode).toBe(mode);
		expect(await editor.edit(cwd, { path })).toEqual({ ...saved, text });
		await editor.save(cwd, { path, version: saved.version, text: "" });
		expect(await readFile(target, "utf8")).toBe("\uFEFF");
		expect(await readdir(join(cwd, "docs"))).toHaveLength(1);
	});

	it("checks current bytes even when a desktop edit has the same size or a phone retries", async () => {
		const { version } = await editor.edit(cwd, { path });
		const request = { path, version, text: "mobile", force: true };
		await writeFile(target, "\uFEFFworld\r\n");
		await expect(editor.save(cwd, request)).rejects.toMatchObject({ code: "file_changed" });
		expect(await readFile(target, "utf8")).toBe("\uFEFFworld\r\n");
		const latest = await editor.edit(cwd, { path });
		const pending = await Promise.allSettled(
			["one", "two"].map((text) => editor.save(cwd, { path, version: latest.version, text })),
		);
		const winners = pending.flatMap((result, index) => (result.status === "fulfilled" ? [index] : []));
		expect(winners).toHaveLength(1);
		expect(await readFile(target, "utf8")).toBe(`\uFEFF${["one", "two"][winners[0]!]}`);
		await expect(editor.save(cwd, { path, version: latest.version, text: "replay" })).rejects.toMatchObject({
			code: "file_changed",
		});
	});

	it("never creates missing files or saves after the project is no longer allowed", async () => {
		const snapshot = await editor.edit(cwd, { path });
		allowed = false;
		await expect(editor.save(cwd, { path, ...snapshot, text: "no" })).rejects.toMatchObject({ code: "forbidden" });
		expect(await readFile(target, "utf8")).toBe(original);
		allowed = true;
		await rm(target);
		await expect(editor.save(cwd, { path, ...snapshot, text: "no" })).rejects.toMatchObject({ code: "file_changed" });
		expect(await readdir(join(cwd, "docs"))).toEqual([]);
	});

	it("shares revisions and write ordering with the desktop editor", async () => {
		allowProjectRoot(cwd);
		const phone = new RemoteFileEditor(assertFilesystemRealPathWithinProject);
		const snapshot = await phone.edit(cwd, { path });
		const desktop = await readEditableTextFile(target);
		expect(snapshot.version).toBe(desktop.revision);
		const [mobile, local] = await Promise.all([
			phone.save(cwd, { path, ...snapshot, text: "phone" }).then(
				() => "saved",
				(error: unknown) => {
					expect(error).toMatchObject({ code: "file_changed" });
					return "conflict";
				},
			),
			saveEditableTextFile(target, "desktop", { expectedRevision: desktop.revision, encoding: desktop.encoding }),
		]);
		expect([mobile, local.status].sort()).toEqual(["conflict", "saved"]);
		expect((await readEditableTextFile(target)).content).toBe(mobile === "saved" ? "phone" : "desktop");
	});

	it("discards the pending save if the phone is revoked while the write is in flight", async () => {
		const snapshot = await editor.edit(cwd, { path });
		await expect(
			editor.save(cwd, { ...snapshot, path, text: "draft" }, () => {
				throw new RemoteOperationError("forbidden", "Revoked");
			}),
		).rejects.toMatchObject({ code: "forbidden" });
		expect(await readFile(target, "utf8")).toBe(original);
		expect(await readdir(join(cwd, "docs"))).toHaveLength(1);
	});

	it("checks the destination again immediately before replacing it", async () => {
		const snapshot = await editor.edit(cwd, { path });
		let checks = 0;
		const racing = new RemoteFileEditor(async () => {
			if (++checks === 2) await writeFile(target, "edited on desktop");
		});
		await expect(racing.save(cwd, { path, ...snapshot, text: "phone" })).rejects.toMatchObject({
			code: "file_changed",
		});
		expect(await readFile(target, "utf8")).toBe("edited on desktop");
		expect(await readdir(join(cwd, "docs"))).toHaveLength(1);
	});

	it("rejects ambiguous paths, hidden metadata, remote projects and links", async () => {
		await mkdir(join(cwd, ".git"));
		await writeFile(join(cwd, ".git", "config"), "user settings");
		await writeFile(join(cwd, ".env"), "example");
		await writeFile(join(root, "outside"), "unrelated");
		await link(target, join(cwd, "hardlink"));
		for (const path of [
			null,
			3,
			"",
			"~",
			"~/a",
			"./a",
			"a/../b",
			"../outside",
			"a\\b",
			"a//b",
			target,
			".git/config",
			".env",
			"C:/example",
			"a\0b",
			"file://test",
			"hardlink",
		]) {
			await expect(editor.edit(cwd, { path })).rejects.toMatchObject({
				code: expect.stringMatching(/forbidden|invalid_frame/),
			});
		}
		await expect(editor.edit("ssh://host/tmp", { path })).rejects.toMatchObject({ code: "forbidden" });
		if (process.platform !== "win32") {
			await symlink(join(root, "outside"), join(cwd, "alias"));
			await symlink(join(cwd, "docs"), join(cwd, "folder"));
			await expect(editor.edit(cwd, { path: "alias" })).rejects.toMatchObject({ code: "forbidden" });
			await expect(editor.edit(cwd, { path: "folder/说明 1.md" })).rejects.toMatchObject({ code: "forbidden" });
		}
	});

	it("rejects invalid saves without touching the original and limits both plain and escaped text", async () => {
		const snapshot = await editor.edit(cwd, { path });
		for (const patch of [
			{ version: "" },
			{ version: "A".repeat(64) },
			{ text: 3 },
			{ text: "\ud800" },
			{ text: "a\0b" },
		]) {
			await expect(editor.save(cwd, { path, ...snapshot, ...patch })).rejects.toMatchObject({
				code: "invalid_frame",
			});
		}
		for (const text of ["文".repeat(44000), "\n".repeat(90000)]) {
			await expect(editor.save(cwd, { path, ...snapshot, text })).rejects.toMatchObject({ code: "too_large" });
		}
		expect(await readFile(target, "utf8")).toBe(original);
		for (const bytes of [Buffer.from([255, 254, 65, 0]), Buffer.from([0xff]), Buffer.from("ab\0cd")]) {
			await writeFile(target, bytes);
			await expect(editor.edit(cwd, { path })).rejects.toMatchObject({ code: "forbidden" });
		}
		await writeFile(target, "x".repeat(128 * 1024 + 1));
		await expect(editor.edit(cwd, { path })).rejects.toMatchObject({ code: "too_large" });
		if (process.platform !== "win32") {
			await writeFile(target, "readonly");
			await chmod(target, 0o444);
			await expect(editor.edit(cwd, { path })).rejects.toMatchObject({ code: "forbidden" });
		}
	});
});

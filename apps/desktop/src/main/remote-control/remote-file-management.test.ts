import { readdirSync } from "node:fs";
import {
	link,
	mkdir,
	mkdtemp,
	readdir,
	readFile,
	realpath,
	rename,
	rm,
	stat,
	symlink,
	truncate,
	writeFile,
} from "node:fs/promises";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { allowProjectRoot } from "../filesystem/filesystem-service.js";
import { RemoteOperationError } from "./remote-error-mapping.js";
import { RemoteFileManagement } from "./remote-file-management.js";

describe("local file management on a paired phone", () => {
	let root: string;
	let cwd: string;
	const trash = vi.fn(async (path: string) => {
		await rename(path, join(root, "trash"));
	});
	const files = new RemoteFileManagement(trash);
	const run = (payload: Record<string, unknown>, guard: () => void = () => {}) => files.run(cwd, payload, guard);
	async function inspect(path: string) {
		const info = await stat(join(cwd, path));
		return run({
			action: "inspect",
			path,
			isDirectory: info.isDirectory(),
			size: info.isDirectory() ? 0 : info.size,
			modifiedAt: info.mtimeMs,
		});
	}
	async function select(path: string) {
		const result = await inspect(path);
		if (result.status !== "ready") throw new Error(result.status);
		return { path, version: result.version, isDirectory: (await stat(join(cwd, path))).isDirectory() };
	}
	beforeEach(async () => {
		root = await realpath(await mkdtemp(join(tmpdir(), "file-manager-")));
		cwd = join(root, "work");
		await mkdir(cwd);
		allowProjectRoot(cwd);
		trash.mockClear();
	});
	afterEach(async () => {
		await rm(root, { recursive: true, force: true });
	});

	it("creates, renames, moves, duplicates and trashes a directory with its files without overwriting", async () => {
		expect(await run({ action: "createFolder", directory: "", name: "资料" })).toEqual({
			status: "changed",
			path: "资料",
		});
		expect(await run({ action: "createFile", directory: "", name: "hello.md" })).toEqual({
			status: "changed",
			path: "hello.md",
		});
		await writeFile(join(cwd, "hello.md"), "hello");
		expect(await run({ action: "createFile", directory: "", name: "hello.md" })).toEqual({ status: "exists" });
		expect(await run({ action: "rename", ...(await select("hello.md")), name: "read me.md" })).toEqual({
			status: "changed",
			path: "read me.md",
		});
		const source = await select("read me.md");
		expect(await run({ action: "move", ...source, directory: "资料" })).toEqual({
			status: "changed",
			path: "资料/read me.md",
		});
		expect(await inspect("资料")).toMatchObject({ status: "ready", count: 2, bytes: 5 });
		const folder = await select("资料");
		expect(await run({ action: "copy", ...folder, directory: "", name: "copy" })).toEqual({
			status: "changed",
			path: "copy",
		});
		expect(await readFile(join(cwd, "copy/read me.md"), "utf8")).toBe("hello");
		expect(await run({ action: "copy", ...folder, directory: "", name: "copy" })).toEqual({ status: "exists" });
		expect(await run({ action: "rename", ...folder, name: "copy" })).toEqual({ status: "exists" });
		await expect(run({ action: "trash", ...folder, confirmed: "true" })).rejects.toMatchObject({
			code: "invalid_frame",
		});
		expect(trash).not.toHaveBeenCalled();
		expect(await run({ action: "trash", ...folder, confirmed: true })).toEqual({ status: "changed", path: "资料" });
		expect(trash).toHaveBeenCalledWith(join(cwd, "资料"));
		expect(await readdir(cwd)).toEqual(["copy"]);
		expect(await readFile(join(root, "trash/read me.md"), "utf8")).toBe("hello");
	});

	it("refuses changed listings, replaced files, changed descendants and stale requests after revocation", async () => {
		await mkdir(join(cwd, "src"));
		await writeFile(join(cwd, "src/a"), "original");
		const folder = await select("src");
		const file = await select("src/a");
		await writeFile(join(cwd, "b"), "new");
		await rename(join(cwd, "b"), join(cwd, "src/a"));
		expect(await run({ action: "inspect", path: "src/a", isDirectory: false, size: 8, modifiedAt: 1 })).toEqual({
			status: "conflict",
		});
		expect(await run({ action: "rename", ...file, name: "b" })).toEqual({ status: "conflict" });
		expect(await run({ action: "trash", ...folder, confirmed: true })).toEqual({ status: "conflict" });
		const latest = await select("src");
		const revoked = () => {
			throw new RemoteOperationError("forbidden", "Revoked");
		};
		for (const command of [
			{ action: "trash", ...latest, confirmed: true },
			{ action: "rename", ...latest, name: "other" },
			{ action: "createFile", directory: "", name: "test" },
			{ action: "copy", ...latest, directory: "", name: "new" },
		])
			await expect(run(command, revoked)).rejects.toMatchObject({ code: "forbidden" });
		expect(trash).not.toHaveBeenCalled();
		expect(await readdir(cwd)).toEqual(["src"]);
		expect(await readFile(join(cwd, "src/a"), "utf8")).toBe("new");
	});

	it("rejects parent escapes, links, nested projects, private descendants and copying into itself", async () => {
		await mkdir(join(cwd, "a"));
		await mkdir(join(cwd, "a/b"));
		const selected = await select("a");
		for (const name of ["", ".", "..", "../out", "sub/item", "file:x", ".env", "key.pem", "~user", "a.", "Thumbs.db"])
			await expect(run({ action: "createFile", directory: "", name })).rejects.toMatchObject({
				code: "invalid_frame",
			});
		for (const directory of [root, "..", "~/.ssh", "./a", ".hidden"])
			await expect(run({ action: "move", ...selected, directory })).rejects.toMatchObject({ code: "invalid_frame" });
		await expect(run({ action: "trash", ...selected, path: "", confirmed: true })).rejects.toMatchObject({
			code: "invalid_frame",
		});
		expect(await run({ action: "copy", ...selected, directory: "a/b", name: "again" })).toEqual({
			status: "unsupported",
		});
		await symlink(root, join(cwd, "out"), "dir");
		await expect(run({ action: "createFile", directory: "out", name: "escaped" })).rejects.toMatchObject({
			code: "forbidden",
		});
		await writeFile(join(cwd, "a/.env"), "secret");
		await expect(inspect("a")).rejects.toMatchObject({ code: "forbidden" });
		await writeFile(join(cwd, "only"), "one");
		await link(join(cwd, "only"), join(cwd, "also"));
		await expect(inspect("only")).rejects.toMatchObject({ code: "forbidden" });
		await mkdir(join(cwd, "nested"));
		allowProjectRoot(join(cwd, "nested"));
		await expect(inspect("nested")).rejects.toMatchObject({ code: "forbidden" });
		await expect(
			files.run(root, { action: "createFolder", directory: "", name: "unregistered" }, () => {}),
		).rejects.toMatchObject({ code: "forbidden" });
		expect(await readdir(root)).toEqual(["work"]);
	});

	it("discards staged data when permission is revoked during a copy and allows a subsequent operation", async () => {
		await writeFile(join(cwd, "source"), "data");
		const command = { action: "copy", ...(await select("source")), directory: "", name: "target" };
		const checkAccess = () => {
			if (readdirSync(cwd).some((name) => name !== "source"))
				throw new RemoteOperationError("forbidden", "Access revoked while copying");
		};
		await expect(run(command, checkAccess)).rejects.toMatchObject({ code: "forbidden" });
		expect(await readdir(cwd)).toEqual(["source"]);
		expect(await run(command)).toEqual({ status: "changed", path: "target" });
		expect(await readFile(join(cwd, "target"), "utf8")).toBe("data");
	});

	it("returns busy for an overlapping write and leaves the second path untouched", async () => {
		const first = run({ action: "createFile", directory: "", name: "first" });
		const second = run({ action: "createFolder", directory: "", name: "second" });
		expect(await Promise.all([first, second])).toEqual([{ status: "changed", path: "first" }, { status: "busy" }]);
		expect(await readdir(cwd)).toEqual(["first"]);
	});

	it("never permanently deletes when system trash fails and bounds copies before writing", async () => {
		await writeFile(join(cwd, "large"), "x");
		await truncate(join(cwd, "large"), 65 * 1024 * 1024);
		const file = await select("large");
		expect(await run({ action: "copy", ...file, name: "copy", directory: "" })).toEqual({ status: "tooLarge" });
		trash.mockRejectedValueOnce(new Error("no trash"));
		await expect(run({ action: "trash", ...file, confirmed: true })).rejects.toMatchObject({
			code: "internal_error",
		});
		expect(await readdir(cwd)).toEqual(["large"]);
	});
});

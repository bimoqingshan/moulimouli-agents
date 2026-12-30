import { execFile } from "node:child_process";
import { link, mkdir, mkdtemp, readFile, rename, rm, symlink, writeFile } from "node:fs/promises";
import { devNull, tmpdir } from "node:os";
import { join } from "node:path";
import { promisify } from "node:util";
import { afterEach, beforeEach, describe, expect, it } from "vitest";
import { readRemoteGitDiff, readRemoteGitStatus } from "./remote-git-review.js";

const execute = promisify(execFile);
const env = {
	PATH: process.env.PATH,
	SystemRoot: process.env.SystemRoot,
	GIT_CONFIG_GLOBAL: devNull,
	GIT_CONFIG_NOSYSTEM: "1",
};
let root: string;
async function git(...args: string[]) {
	return (
		await execute("git", ["-c", "user.name=Local", "-c", "user.email=local@example.invalid", ...args], {
			cwd: root,
			env,
			windowsHide: true,
		})
	).stdout;
}
const write = (path: string, text: string | Buffer) => writeFile(join(root, path), text);
async function commit(...files: string[]) {
	await git("add", "--", ...files);
	await git("commit", "-qm", "fixture");
}

describe("phone Git review", () => {
	beforeEach(async () => {
		root = await mkdtemp(join(tmpdir(), "remote-git-review-"));
		await git("init", "-q", "-b", "main");
	});
	afterEach(async () => {
		await rm(root, { recursive: true, force: true });
	});

	it("distinguishes an unborn branch from a non-repository and reviews new files without staging", async () => {
		expect(await readRemoteGitStatus(root)).toEqual({ isRepo: true, branch: "main", entries: [] });
		await write("new 中文.md", "line one\nline two\n");
		expect(await readRemoteGitStatus(root)).toMatchObject({ entries: [{ path: "new 中文.md", status: "??" }] });
		const fresh = await readRemoteGitDiff(root, "new 中文.md");
		expect(fresh.staged).toBe("");
		expect(fresh.unstaged).toContain("+line two");
		expect(await git("ls-files")).toBe("");
		await git("add", "--", "new 中文.md");
		const staged = await readRemoteGitDiff(root, "new 中文.md");
		expect(staged.staged).toContain("+line one");
		expect(staged.unstaged).toBe("");
		await rm(join(root, ".git"), { recursive: true });
		expect(await readRemoteGitStatus(root)).toEqual({ isRepo: false, entries: [] });
	});

	it("keeps index/worktree patches separate, literal, relative and read-only inside a nested session", async () => {
		const cwd = join(root, "session");
		await mkdir(cwd);
		await write("session/[ab].md", "base\n");
		await write("session/a.md", "neighbour\n");
		await write("other.md", "outside\n");
		await write("session/clean", "unchanged\n");
		await commit("session", "other.md");
		await write("session/[ab].md", "index\n");
		await git("--literal-pathspecs", "add", "--", "session/[ab].md");
		await write("session/[ab].md", "worktree\n");
		await write("session/a.md", "not part of this diff\n");
		await write("other.md", "outside change\n");
		const index = await readFile(join(root, ".git/index"));
		const status = await readRemoteGitStatus(cwd);
		expect(status.entries).toEqual([
			{ path: "[ab].md", status: "MM" },
			{ path: "a.md", status: " M" },
		]);
		const response = await readRemoteGitDiff(cwd, "[ab].md");
		expect(response).toMatchObject({ path: "[ab].md", binary: false, truncated: false });
		expect(response.staged).toContain("-base\n+index");
		expect(response.unstaged).toContain("-index\n+worktree");
		expect(response.unstaged).not.toContain("session/");
		expect(response.unstaged).not.toContain("not part");
		expect(await readFile(join(root, ".git/index"))).toEqual(index);
		await expect(readRemoteGitDiff(cwd, "clean")).rejects.toMatchObject({ code: "not_found" });
		await expect(readRemoteGitDiff(cwd, "../other.md")).rejects.toMatchObject({ code: "forbidden" });
	});

	it("uses the rename destination from porcelain and handles deletions below a missing directory", async () => {
		await mkdir(join(root, "old"));
		await write("old/gone", "deleted line\n");
		await write("from.txt", "moved\n");
		await commit("old", "from.txt");
		await git("mv", "--", "from.txt", "new name.txt");
		await write("new name.txt", "edited after move\n");
		await rm(join(root, "old"), { recursive: true });
		const status = await readRemoteGitStatus(root);
		expect(status.entries).toEqual(
			expect.arrayContaining([
				{ path: "new name.txt", status: "RM" },
				{ path: "old/gone", status: " D" },
			]),
		);
		expect(status.entries).toHaveLength(2);
		const moved = await readRemoteGitDiff(root, "new name.txt");
		expect(moved.staged).toContain("rename from from.txt");
		expect(moved.staged).toContain("rename to new name.txt");
		expect(moved.unstaged).toContain("+edited after move");
		expect((await readRemoteGitDiff(root, "old/gone")).unstaged).toContain("-deleted line");
	});

	it("omits sensitive locations, invalid paths and renames from blocked names", async () => {
		await mkdir(join(root, ".ssh"));
		await write(".ssh/synthetic", "sample");
		await write(".env.local", "sample");
		await write("second.txt", "other sample");
		await commit(".env.local", "second.txt");
		await git("mv", "--", ".env.local", "visible.txt");
		await write("visible.txt", "edited after move");
		await git("mv", "--", "second.txt", ".env.test");
		await write(".env", "sample");
		await write(".npmrc", "sample");
		await write(".gitignore", "ignored\n");
		await write("ignored", "sample");
		expect((await readRemoteGitStatus(root)).entries).toEqual([{ path: ".gitignore", status: "??" }]);
		for (const path of [
			".env",
			".git/config",
			".ssh/synthetic",
			".npmrc",
			"./.env",
			"../x",
			"/x",
			"x\\y",
			"x//y",
			"x\n",
			":(glob)*",
			"C:/x",
			"~/x",
		]) {
			await expect(readRemoteGitDiff(root, path), path).rejects.toMatchObject({ code: "forbidden" });
		}
		await expect(readRemoteGitDiff(root, "visible.txt")).rejects.toThrow();
		await expect(readRemoteGitDiff(root, "second.txt")).rejects.toThrow();
		await expect(readRemoteGitDiff(root, "ignored")).rejects.toThrow();
	});

	it("never expands a deleted filename into a directory of staged descendants", async () => {
		await write("plain", "before\n");
		await commit("plain");
		await git("rm", "--", "plain");
		await mkdir(join(root, "plain"));
		await write("plain/.env", "sample\n");
		await git("add", "--", "plain");
		await rm(join(root, "plain"), { recursive: true });
		await expect(readRemoteGitDiff(root, "plain")).rejects.toMatchObject({ code: "forbidden" });
	});

	it.skipIf(process.platform === "win32")(
		"refuses symlink files and symlink parents even for tracked deletions",
		async () => {
			await mkdir(join(root, "sub"));
			await write("sub/file", "before");
			await commit("sub");
			await rename(join(root, "sub"), join(root, ".ssh"));
			await symlink(".ssh", join(root, "sub"));
			await symlink(".ssh/file", join(root, "alias"));
			expect((await readRemoteGitStatus(root)).entries).toEqual([]);
			for (const path of ["alias", "sub/file"]) await expect(readRemoteGitDiff(root, path)).rejects.toThrow();
		},
	);

	it("rejects hard-linked aliases and never runs repository diffs or conversion filters", async () => {
		await write(".env", "synthetic");
		await link(join(root, ".env"), join(root, "alias.txt"));
		await write(".gitattributes", "file.txt diff=local filter=local\n");
		await write("file.txt", "original\n");
		await commit(".gitattributes", "file.txt");
		await git("config", "diff.external", "missing-test-tool");
		await git("config", "diff.local.textconv", "missing-test-tool");
		await git("config", "filter.local.clean", "missing-test-tool");
		await git("config", "filter.local.process", "missing-test-tool");
		await git("config", "filter.local.required", "true");
		await write("file.txt", "updated\n");
		const status = await readRemoteGitStatus(root);
		expect(status.entries).toEqual([{ path: "file.txt", status: " M" }]);
		await expect(readRemoteGitDiff(root, "alias.txt")).rejects.toThrow();
		expect((await readRemoteGitDiff(root, "file.txt")).unstaged).toContain("-original\n+updated");
	});

	it("marks a bounded first set of changes when the encoded list exceeds the channel budget", async () => {
		for (let i = 0; i < 1000; i += 20) {
			await Promise.all(
				Array.from({ length: 20 }, (_, j) => write(String(i + j).padStart(4, "0") + "x".repeat(140), "small")),
			);
		}
		const status = await readRemoteGitStatus(root);
		expect(status.truncated).toBe(true);
		expect(status.entries.length).toBeGreaterThan(0);
		expect(status.entries.length).toBeLessThan(1000);
		expect(Buffer.byteLength(JSON.stringify(status))).toBeLessThan(175 * 1024);
	}, 15_000);

	it("reports binary files and oversized objects without returning raw bytes", async () => {
		await write("binary.dat", Buffer.from("a\0b"));
		await write("huge.txt", Buffer.alloc(10 * 1024 * 1024 + 1, 97));
		await commit("huge.txt");
		await write("huge.txt", "small");
		expect(await readRemoteGitDiff(root, "binary.dat")).toMatchObject({ binary: true, staged: "", unstaged: "" });
		expect(await readRemoteGitDiff(root, "huge.txt")).toMatchObject({ truncated: true, staged: "", unstaged: "" });
	});

	it("caps each UTF-8 patch and the escaped response without splitting a character", async () => {
		await write("long", "x中".repeat(50_000));
		await git("add", "--", "long");
		await write("long", "\t".repeat(90_000));
		const result = await readRemoteGitDiff(root, "long");
		expect(result.truncated).toBe(true);
		for (const patch of [result.staged, result.unstaged]) {
			expect(patch.length).toBeGreaterThan(10_000);
			expect(Buffer.byteLength(patch)).toBeLessThanOrEqual(64 * 1024);
			expect(patch).not.toContain("�");
		}
		expect(Buffer.byteLength(JSON.stringify(result))).toBeLessThan(175 * 1024);
	});
});

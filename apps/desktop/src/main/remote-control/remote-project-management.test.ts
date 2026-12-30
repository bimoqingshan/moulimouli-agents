import { execFile } from "node:child_process";
import { lstat, mkdir, mkdtemp, readFile, realpath, rm, symlink, writeFile } from "node:fs/promises";
import { devNull, tmpdir } from "node:os";
import { join } from "node:path";
import { promisify } from "node:util";
import AdmZip from "adm-zip";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { DEFAULT_NOTIFICATION_PREFERENCES } from "../../shared/notification-preferences.js";
import type { DesktopConfig } from "../config/desktop-config-store.js";
import { ProjectService } from "../projects/project-service.js";
import { removeWorktree, resolveWorktreeSessionCwd } from "../worktrees/worktree-service.js";
import { type ProjectAccess, RemoteProjectManagement } from "./remote-project-management.js";

vi.mock("../logger.js", () => ({ getAppLogger: () => ({ info: vi.fn(), warn: vi.fn(), error: vi.fn() }) }));
vi.mock("../runtimes/manager.js", () => ({ getRuntimeManager: () => ({ shouldBlockGitCommand: () => false }) }));

let root: string;
const exec = promisify(execFile);
const git = async (cwd: string, ...args: string[]) =>
	(await exec("git", args, { cwd, windowsHide: true })).stdout.trim();

function fixture() {
	const workspacePath = join(root, "workspace");
	let config: DesktopConfig = {
		schemaVersion: 2,
		workspacePath,
		projects: [],
		archivedProjects: [],
		defaultExecutionMode: "full-access",
		notificationPreferences: DEFAULT_NOTIFICATION_PREFERENCES,
	};
	const removed = vi.fn();
	const projects = new ProjectService({
		readConfig: async () => config,
		updateConfig: async (update) => {
			config = await update(config);
			return config;
		},
		isKnownSshHost: async () => false,
		isExistingNonDirectory: async (path) => !(await lstat(path)).isDirectory(),
		createDirectory: async (path) => {
			await mkdir(path, { recursive: true });
		},
		broadcastChanged: vi.fn(),
		allowProjectRoot: vi.fn(),
		onRemoved: removed,
	});
	const confirm = vi.fn(async () => false);
	const clone = vi.fn(async ({ parentDir }: { parentDir: string }) => {
		const path = join(parentDir, "demo");
		await mkdir(path);
		return { path, name: "demo" };
	});
	const choose = vi.fn(async (): Promise<string | undefined> => undefined);
	const chooseImport = vi.fn(async (): Promise<string | undefined> => undefined);
	const chooseExport = vi.fn(async (_project: string): Promise<string | undefined> => undefined);
	const confirmPullRequest = vi.fn(async () => false);
	const prSources = {
		gh: vi.fn(async () => ({ number: 42, headRefName: "task", isCrossRepository: true })),
		api: vi.fn(async () => undefined),
	};
	const manager = new RemoteProjectManagement({
		choose,
		chooseImport,
		chooseExport,
		confirmPullRequest,
		prSources,
		projects,
		confirmClone: confirm,
		clone,
		cancelClone: vi.fn(),
		gitAvailable: () => true,
	});
	let granted = true;
	let busy = false;
	const access: ProjectAccess = {
		deviceId: "one",
		allowed: () => granted,
		busy: async () => busy,
		openSession: async (projectCwd, cwd) => ({
			id: cwd ? await resolveWorktreeSessionCwd(projectCwd, cwd) : projectCwd,
			projectCwd,
			projectName: "sample",
			title: "",
			updatedAt: 1,
			status: "idle",
			live: true,
		}),
		changed: vi.fn(),
	};
	const catalog = () => manager.catalog(access);
	const manage = async (action: string, fields: Record<string, unknown> = {}) =>
		manager.manage(access, { version: (await catalog()).version, action, ...fields });
	return {
		workspacePath,
		manager,
		projects,
		confirm,
		clone,
		choose,
		chooseImport,
		chooseExport,
		confirmPullRequest,
		prSources,
		access,
		catalog,
		manage,
		removed,
		revoke: () => {
			granted = false;
		},
		setBusy: (value: boolean) => {
			busy = value;
		},
	};
}

async function repository(initialCommit = true) {
	const fixtureState = fixture();
	const { workspacePath, manager, catalog, manage, access } = fixtureState;
	expect(await manage("create", { name: "code" })).toEqual({ status: "saved" });
	const cwd = join(workspacePath, "code");
	await git(cwd, "init", "-q", "-b", "main");
	await git(cwd, "config", "user.email", "local@example.invalid");
	await git(cwd, "config", "user.name", "Test");
	if (initialCommit) {
		await writeFile(join(cwd, "file.txt"), "original\n");
		await git(cwd, "add", "--", "file.txt");
		await git(cwd, "commit", "-qm", "original");
	}
	const projectId = (await catalog()).projects[0]!.id;
	const snapshot = async () => {
		const result = await manager.branches(access, projectId);
		if (result.status !== "ready") throw new Error(`Expected Git state: ${result.status}`);
		return result.git;
	};
	const change = async (action: string, fields: Record<string, unknown> = {}) =>
		manager.changeGit(access, { projectId, version: (await snapshot()).version, action, ...fields });
	return { ...fixtureState, cwd, projectId, snapshot, change };
}

describe("phone project management", () => {
	beforeEach(async () => {
		root = await realpath(await mkdtemp(join(tmpdir(), "remote-project-")));
		vi.stubEnv("ASTRAVIA_HOME", join(root, "app"));
		vi.stubEnv("GIT_CONFIG_GLOBAL", devNull);
		vi.stubEnv("GIT_CONFIG_NOSYSTEM", "1");
		vi.stubEnv("GIT_ALLOW_PROTOCOL", "file");
		vi.stubEnv("GIT_TERMINAL_PROMPT", "0");
	});
	afterEach(async () => {
		vi.unstubAllEnvs();
		await rm(root, { recursive: true, force: true });
	});

	it("creates, renames, archives and reopens a workspace child while preserving its files", async () => {
		const { workspacePath, projects, manage, catalog, removed, manager, access, setBusy } = fixture();
		expect(await manage("create", { name: "Demo" })).toEqual({ status: "saved" });
		const folder = join(workspacePath, "Demo");
		await writeFile(join(folder, "note.txt"), "keep");
		const first = await catalog();
		expect(first.projects).toMatchObject([{ name: "Demo", folder: "Demo", archived: false }]);
		expect(JSON.stringify(first)).not.toContain(root);
		const projectId = first.projects[0]!.id;
		expect(await manage("create", { name: "Demo" })).toEqual({ status: "exists" });
		expect(await manage("rename", { projectId, name: "New name" })).toEqual({ status: "saved" });
		expect(await manager.manage(access, { version: first.version, action: "archive", projectId })).toEqual({
			status: "conflict",
		});
		setBusy(true);
		expect(await manage("archive", { projectId })).toEqual({ status: "busy" });
		setBusy(false);
		expect(await manage("archive", { projectId })).toEqual({ status: "saved" });
		expect((await catalog()).projects).toMatchObject([{ name: "New name", archived: true }]);
		expect(await manage("chat", { projectId })).toEqual({ status: "missing" });
		expect(await manage("unarchive", { projectId })).toEqual({ status: "saved" });
		expect(await manage("chat", { projectId })).toMatchObject({ status: "session", session: { projectCwd: folder } });
		expect(await manage("remove", { projectId })).toEqual({ status: "saved" });
		expect(removed).toHaveBeenCalledWith(folder);
		expect(await readFile(join(folder, "note.txt"), "utf8")).toBe("keep");
		expect(await manage("open", { name: "Demo" })).toEqual({ status: "saved" });
		expect((await projects.list()).projects).toEqual([{ name: "Demo", path: folder }]);
	});

	it("blocks unregistered paths, hidden names, linked directories, stale permissions and sensitive clone URLs", async () => {
		const { workspacePath, catalog, manage, manager, access, confirm, revoke } = fixture();
		await mkdir(workspacePath);
		await symlink(root, join(workspacePath, "outside"), "junction");
		for (const name of ["../bad", "/tmp/name", ".ssh", "a/b", "a\\b", "C:escape", "..", ""]) {
			expect(await manage("create", { name })).toEqual({ status: "invalid" });
		}
		expect(await manage("open", { name: "outside" })).toEqual({ status: "invalid" });
		expect(await manage("open", { name: "missing" })).toEqual({ status: "missing" });
		for (const url of [
			"file:///tmp/repo",
			"git@host:name",
			"https://user@host/repo",
			"http://host/user/repo",
			"https://host/path/repo?key=bad",
			"https://host/.git",
		]) {
			expect(await manage("clone", { url })).toEqual({ status: "invalid" });
		}
		expect(confirm).not.toHaveBeenCalled();
		const version = (await catalog()).version;
		revoke();
		await expect(manager.manage(access, { version, action: "create", name: "Demo" })).rejects.toMatchObject({
			code: "forbidden",
		});
		await expect(catalog()).rejects.toMatchObject({ code: "forbidden" });
	});

	it("binds clone confirmation to the requesting phone and rechecks the grant before cloning", async () => {
		const { catalog, manager, confirm, clone, access, manage, revoke } = fixture();
		const url = "https://example.invalid/org/demo.git";
		expect(await manage("clone", { url })).toEqual({ status: "pending" });
		await vi.waitFor(async () => expect((await catalog()).job?.status).toBe("declined"));
		expect(clone).not.toHaveBeenCalled();
		expect((await manager.catalog({ ...access, deviceId: "other" })).job).toBeUndefined();
		confirm.mockResolvedValueOnce(true);
		expect(await manage("clone", { url })).toEqual({ status: "pending" });
		await vi.waitFor(async () => expect((await catalog()).job?.status).toBe("done"));
		expect((await catalog()).projects).toMatchObject([{ name: "demo" }]);
		confirm.mockImplementationOnce(async () => {
			revoke();
			return true;
		});
		expect(await manage("clone", { url: "https://example.invalid/org/second" })).toEqual({ status: "pending" });
		await vi.waitFor(() => expect(confirm).toHaveBeenCalledTimes(3));
		expect(clone).toHaveBeenCalledTimes(1);
	});

	it("cancels a pending confirmation before Git starts and never replaces a folder created during cloning", async () => {
		const { catalog, workspacePath, confirm, manage, clone, manager, access } = fixture();
		const url = "https://example.invalid/org/demo.git";
		let approve: () => void;
		confirm.mockImplementationOnce(
			() =>
				new Promise<boolean>((resolve) => {
					approve = () => resolve(true);
				}),
		);
		expect(await manage("clone", { url })).toEqual({ status: "pending" });
		const jobId = (await catalog()).job?.id;
		manager.cancel("other");
		const other = { ...access, deviceId: "other" };
		expect(await manager.manage(other, { action: "cancelClone", jobId, version: (await catalog()).version })).toEqual(
			{ status: "conflict" },
		);
		expect((await catalog()).job?.status).toBe("confirming");
		expect(await manage("cancelClone", { jobId: "old" })).toEqual({ status: "conflict" });
		expect(await manage("cancelClone", { jobId })).toEqual({ status: "saved" });
		approve!();
		expect((await catalog()).job?.status).toBe("cancelled");
		expect(clone).not.toHaveBeenCalled();
		confirm.mockResolvedValueOnce(true);
		clone.mockImplementationOnce(async ({ parentDir }) => {
			const path = join(parentDir, "demo");
			await mkdir(path);
			const target = join(workspacePath, "demo");
			await mkdir(target);
			await writeFile(join(target, "user.txt"), "keep");
			return { path, name: "demo" };
		});
		expect(await manage("clone", { url })).toEqual({ status: "pending" });
		await vi.waitFor(async () => expect((await catalog()).job?.status).toBe("failed"));
		expect(await readFile(join(workspacePath, "demo", "user.txt"), "utf8")).toBe("keep");
		expect((await catalog()).projects).toEqual([]);
	});
	it("validates every worktree change before writing the first file", async () => {
		const { change, cwd, snapshot } = await repository();
		expect(await change("worktree", { branch: "restricted" })).toEqual({ status: "saved" });
		const worktreeId = (await snapshot()).worktrees[0]!.id;
		const open = await change("chat", { worktreeId });
		if (open.status !== "session") throw new Error("Expected worktree chat");
		await writeFile(join(open.session.id, "file.txt"), "changed");
		await writeFile(join(open.session.id, "z.key"), "excluded");
		await expect(change("apply", { worktreeId })).rejects.toMatchObject({ code: "forbidden" });
		expect(await readFile(join(cwd, "file.txt"), "utf8")).toBe("original\n");
		expect(await snapshot()).toMatchObject({ dirty: false });
	});

	it("registers a desktop-selected folder and transfers an archive without sending its contents or location", async () => {
		const { manage, catalog, choose, chooseExport, chooseImport, workspacePath, manager, access } = fixture();
		const source = join(root, "picked");
		await mkdir(join(source, ".astravia", "sessions"), { recursive: true });
		await writeFile(
			join(source, ".astravia", "sessions", "chat.jsonl"),
			`${JSON.stringify({ type: "session", cwd: source })}\n`,
		);
		await writeFile(join(source, "note.txt"), "local contents");
		await writeFile(join(source, "temp.lock"), "old");
		choose.mockResolvedValueOnce(source);
		expect(await manage("choose", { path: "/ignored" })).toEqual({ status: "pending" });
		await vi.waitFor(async () => expect((await catalog()).job).toMatchObject({ kind: "choose", status: "done" }));
		const projectId = (await catalog()).projects[0]!.id;
		const zip = join(root, "project.zip");
		chooseExport.mockResolvedValueOnce(zip);
		expect(await manage("export", { projectId, path: "/ignored" })).toEqual({ status: "pending" });
		await vi.waitFor(async () => expect((await catalog()).job).toMatchObject({ kind: "export", status: "done" }));
		expect(chooseExport).toHaveBeenCalledWith(source);
		expect(new AdmZip(zip).getEntry("picked/temp.lock")).toBeNull();
		chooseImport.mockResolvedValueOnce(zip);
		await mkdir(join(workspacePath, "picked"), { recursive: true });
		expect(await manage("import")).toEqual({ status: "pending" });
		await vi.waitFor(async () => expect((await catalog()).job).toMatchObject({ kind: "import", status: "done" }));
		const result = await catalog();
		expect(result.projects.map((it) => it.name)).toEqual(["picked", "picked-2"]);
		expect(JSON.stringify(result)).not.toContain(root);
		expect(JSON.stringify(result)).not.toContain("local contents");
		const target = join(workspacePath, "picked-2");
		expect(await readFile(join(target, "note.txt"), "utf8")).toBe("local contents");
		expect(JSON.parse(await readFile(join(target, ".astravia", "sessions", "chat.jsonl"), "utf8")).cwd).toBe(target);
		expect((await manager.catalog({ ...access, deviceId: "other" })).job).toBeUndefined();
	});
	it("does not import outside the desktop workspace or open a folder after losing permission", async () => {
		const { manage, catalog, chooseImport, choose, revoke, projects } = fixture();
		const file = join(root, "fixture.zip");
		const zip = new AdmZip();
		zip.addFile(
			"_astravia-export.json",
			Buffer.from(
				JSON.stringify({
					format: "astravia-project-export",
					version: 1,
					type: "normal",
					name: "../escape",
					rootDir: "folder",
				}),
			),
		);
		zip.writeZip(file);
		chooseImport.mockResolvedValueOnce(file);
		expect(await manage("import")).toEqual({ status: "pending" });
		await vi.waitFor(async () => expect((await catalog()).job?.status).toBe("failed"));
		await expect(lstat(join(root, "escape"))).rejects.toMatchObject({ code: "ENOENT" });
		choose.mockResolvedValueOnce(undefined);
		expect(await manage("choose")).toEqual({ status: "pending" });
		await vi.waitFor(async () => expect((await catalog()).job?.status).toBe("declined"));
		choose.mockImplementationOnce(async () => {
			revoke();
			return root;
		});
		expect(await manage("choose")).toEqual({ status: "pending" });
		await vi.waitFor(() => expect(choose).toHaveBeenCalledTimes(2));
		expect((await projects.list()).projects).toEqual([]);
	});
	it("requires local consent before fetching a numbered pull request into a managed worktree", async () => {
		const { change, cwd, snapshot, confirmPullRequest, prSources } = await repository();
		const origin = join(root, "local-remote");
		await git(cwd, "clone", "--bare", cwd, origin);
		await git(origin, "update-ref", "refs/pull/42/head", "HEAD");
		const url = "https://github.com/tests/offline.git";
		await git(cwd, "config", `url.${origin}.insteadOf`, url);
		await git(cwd, "remote", "add", "origin", url);
		expect(await change("pullRequest", { number: 0 })).toEqual({ status: "invalid" });
		expect(await change("pullRequest", { number: 42 })).toEqual({ status: "pending" });
		await vi.waitFor(async () => expect((await snapshot()).job?.status).toBe("declined"));
		expect(prSources.gh).not.toHaveBeenCalled();
		confirmPullRequest.mockResolvedValueOnce(true);
		expect(await change("pullRequest", { number: 42 })).toEqual({ status: "pending" });
		await vi.waitFor(async () => expect((await snapshot()).job?.status).toBe("done"), { timeout: 5000 });
		const tree = (await snapshot()).worktrees[0]!;
		expect(tree.name).toBe("pr/42");
		expect(await change("chat", { worktreeId: tree.id })).toMatchObject({ status: "session" });
	}, 15_000);
	it("switches clean local branches, stages a literal file and commits only the reviewed index", async () => {
		const { cwd, access, manager, projectId, change, snapshot, setBusy } = await repository();
		expect(await snapshot()).toMatchObject({ current: "main", branches: ["main"], dirty: false });
		expect(await change("branch", { branch: "--help" })).toEqual({ status: "invalid" });
		expect(await change("checkout", { branch: "ghost" })).toEqual({ status: "missing" });
		expect(await change("branch", { branch: "fix/login" })).toEqual({ status: "saved" });
		expect(await git(cwd, "branch", "--show-current")).toBe("fix/login");
		const path = "[ab].md";
		await writeFile(join(cwd, path), "first");
		await writeFile(join(cwd, "a.md"), "second");
		expect(await change("checkout", { branch: "main" })).toEqual({ status: "dirty" });
		const old = await snapshot();
		expect(await change("preview", { path })).toMatchObject({
			status: "preview",
			diff: { unstaged: expect.stringContaining("+first") },
		});
		await writeFile(join(cwd, path), "updated");
		expect(await manager.changeGit(access, { projectId, version: old.version, action: "stage", path })).toEqual({
			status: "conflict",
		});
		setBusy(true);
		expect(await change("stage", { path })).toEqual({ status: "busy" });
		setBusy(false);
		expect(await change("stage", { path })).toEqual({ status: "saved" });
		expect(await git(cwd, "diff", "--cached", "--name-only")).toBe(path);
		expect(await change("unstage", { path })).toEqual({ status: "saved" });
		expect(await git(cwd, "diff", "--cached", "--name-only")).toBe("");
		expect(await change("stage", { path })).toEqual({ status: "saved" });
		expect(await change("commit", { message: "correct login" })).toEqual({ status: "saved" });
		expect(await git(cwd, "log", "-1", "--format=%s")).toBe("correct login");
		expect(await git(cwd, "status", "--porcelain")).toBe("?? a.md");
		await rm(join(cwd, "a.md"));
		expect(await change("checkout", { branch: "main" })).toEqual({ status: "saved" });
		expect(await git(cwd, "branch", "--show-current")).toBe("main");
	});
	it("supports a first commit and unstages both names of a move without moving the working file", async () => {
		const { cwd, change, snapshot } = await repository(false);
		expect(await snapshot()).toMatchObject({ hasHead: false, canCommit: false });
		const path = "new file.md";
		await writeFile(join(cwd, path), "new\n");
		expect(await change("stage", { path })).toEqual({ status: "saved" });
		expect(await change("unstage", { path })).toEqual({ status: "saved" });
		expect(await readFile(join(cwd, path), "utf8")).toBe("new\n");
		expect((await snapshot()).canCommit).toBe(false);
		expect(await change("stage", { path })).toEqual({ status: "saved" });
		expect(await change("commit", { message: "First" })).toEqual({ status: "saved" });
		expect((await snapshot()).hasHead).toBe(true);
		await git(cwd, "mv", path, "moved.md");
		expect(await change("unstage", { path: "moved.md" })).toEqual({ status: "saved" });
		expect(await git(cwd, "diff", "--cached", "--name-only")).toBe("");
		expect(await readFile(join(cwd, "moved.md"), "utf8")).toBe("new\n");
	});

	it("does not stage deletions outside the chosen file when a directory becomes a file", async () => {
		const { cwd, change } = await repository();
		await mkdir(join(cwd, "docs"));
		await writeFile(join(cwd, "docs", ".env"), "fixture");
		await git(cwd, "add", "--", "docs");
		await git(cwd, "commit", "-qm", "Nested file");
		await rm(join(cwd, "docs"), { recursive: true });
		await writeFile(join(cwd, "docs"), "replacement");
		expect(await change("stage", { path: "docs" })).toEqual({ status: "invalid" });
		expect(await git(cwd, "diff", "--cached", "--name-only")).toBe("");
	});

	it("does not resolve checkout expressions supplied as new worktree names", async () => {
		const { cwd, change, snapshot } = await repository();
		await git(cwd, "checkout", "-qb", "another");
		expect(await change("worktree", { branch: "@{-1}" })).toEqual({ status: "invalid" });
		expect((await snapshot()).worktrees).toEqual([]);
	});

	it("keeps hidden staged changes, links and foreign project ids out of phone writes", async () => {
		const { cwd, snapshot, change, manager, access, manage, projectId } = await repository();
		await writeFile(join(cwd, ".env"), "fixture");
		await git(cwd, "add", "--", ".env");
		await writeFile(join(cwd, "file.txt"), "review");
		expect(await change("stage", { path: "file.txt" })).toEqual({ status: "saved" });
		expect(await change("stage", { path: ".env" })).toEqual({ status: "invalid" });
		expect(await snapshot()).toMatchObject({ dirty: true, canCommit: false });
		expect(JSON.stringify(await snapshot())).not.toContain(".env");
		expect(await change("commit", { message: "forbidden" })).toEqual({ status: "invalid" });
		expect(await git(cwd, "rev-list", "--count", "HEAD")).toBe("1");
		await symlink(root, join(cwd, ".astravia"), "junction");
		expect(await change("worktree", { branch: "escape" })).toEqual({ status: "invalid" });
		expect(await manager.branches(access, root)).toEqual({ status: "missing" });
		expect(await manage("archive", { projectId })).toEqual({ status: "saved" });
		expect(await manager.branches(access, projectId)).toEqual({ status: "missing" });
	});

	it("creates a managed worktree, reopens its chat, applies and undoes changes, and restores a desktop snapshot", async () => {
		const { change, cwd, snapshot } = await repository();
		expect(await change("worktree", { branch: "experiment" })).toEqual({ status: "saved" });
		const first = (await snapshot()).worktrees[0]!;
		expect(first).toMatchObject({ name: "experiment", snapshot: false, undoable: false });
		expect(first.id).not.toContain(root);
		expect(await change("chat", { worktreeId: root })).toEqual({ status: "missing" });
		const open = await change("chat", { worktreeId: first.id });
		if (open.status !== "session") throw new Error("Expected worktree chat");
		const tree = open.session.id;
		expect(await git(tree, "branch", "--show-current")).toBe("experiment");
		await writeFile(join(tree, "file.txt"), "worktree\n");
		expect(await change("apply", { worktreeId: first.id })).toEqual({ status: "applied", applied: 1, unresolved: 0 });
		expect(await readFile(join(cwd, "file.txt"), "utf8")).toBe("worktree\n");
		expect((await snapshot()).worktrees[0]?.undoable).toBe(true);
		await writeFile(join(cwd, "file.txt"), "later");
		expect(await change("undo", { worktreeId: first.id })).toEqual({ status: "conflict" });
		await writeFile(join(cwd, "file.txt"), "worktree\n");
		expect(await change("undo", { worktreeId: first.id })).toEqual({ status: "saved" });
		expect(await readFile(join(cwd, "file.txt"), "utf8")).toBe("original\n");
		await writeFile(join(tree, "file.txt"), "original\n");
		await removeWorktree(tree, false, cwd, true);
		const stored = (await snapshot()).worktrees.find((row) => row.snapshot)!;
		expect(stored.name).toBe("experiment");
		expect(await change("restore", { worktreeId: stored.id })).toEqual({ status: "saved" });
		expect(await readFile(join(tree, "file.txt"), "utf8")).toBe("original\n");
		expect((await snapshot()).worktrees[0]?.snapshot).toBe(false);
	}, 20_000);
});

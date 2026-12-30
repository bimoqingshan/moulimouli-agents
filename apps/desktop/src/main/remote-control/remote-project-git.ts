import { lstat, realpath } from "node:fs/promises";
import { basename, dirname, join } from "node:path";
import type { RemoteGitWorkspace, RemoteManagedWorktree, RemoteProjectResult } from "@astravia/remote-control";
import { sha256Hex } from "@astravia/remote-control";
import { undoWorktreeApply } from "../worktrees/worktree-apply-undo.js";
import { type Checkout, git, gitOk, locate, nestedWorktreesDir, notifyChanged } from "../worktrees/worktree-git.js";
import { applyWorktreeToProject, checkoutProjectBranch, createProjectWorktree } from "../worktrees/worktree-service.js";
import { restoreWorktreeSnapshot } from "../worktrees/worktree-snapshots.js";
import {
	appliedRecordOf,
	createdWorktree,
	snapshotForSessionCwd,
	worktreeSessionCwdsOf,
} from "../worktrees/worktree-state.js";
import { RemoteOperationError } from "./remote-error-mapping.js";
import { readRemoteGitDiff, readRemoteGitSnapshot } from "./remote-git-review.js";
import type { ProjectAccess } from "./remote-project-management.js";
import { inspectRemoteProjectFile } from "./remote-project-paths.js";

const BRANCH_LIMIT = 200;
const inProgress = [
	"MERGE_HEAD",
	"CHERRY_PICK_HEAD",
	"REVERT_HEAD",
	"rebase-apply",
	"rebase-merge",
	"sequencer",
	"index.lock",
];

async function statIfPresent(path: string) {
	try {
		return await lstat(path);
	} catch (error) {
		if ((error as NodeJS.ErrnoException).code !== "ENOENT") throw error;
		return;
	}
}

export async function safeWorktreeFolder(root: string) {
	const folder = nestedWorktreesDir(root);
	for (const path of [dirname(folder), folder]) {
		const entry = await statIfPresent(path);
		if (entry && !entry.isDirectory()) return false;
	}
	return true;
}

interface Tree {
	path: string;
	revision: string;
	row: RemoteManagedWorktree;
}

async function managedTrees(checkout: Checkout) {
	const root = checkout.main;
	const trees = new Map<string, Tree>();
	if (!(await safeWorktreeFolder(root))) return trees;
	const parent = nestedWorktreesDir(root);
	for (const { path, branch, head } of checkout.entries) {
		if (
			dirname(path) !== parent ||
			createdWorktree(path)?.repo !== root ||
			!(await statIfPresent(path))?.isDirectory()
		)
			continue;
		const id = sha256Hex(path);
		const record = appliedRecordOf(path);
		trees.set(id, {
			path,
			revision: JSON.stringify([head, record?.tree, record?.at]),
			row: {
				id,
				name: branch ?? basename(path),
				snapshot: false,
				undoable: record?.projectRoot === root && Boolean(record.undo?.length),
			},
		});
	}
	for (const session of worktreeSessionCwdsOf(root)) {
		const stored = snapshotForSessionCwd(session);
		if (!stored || stored.snapshot.repo !== root || dirname(stored.worktreePath) !== parent) continue;
		const { snapshot, worktreePath: path } = stored;
		const id = sha256Hex(path);
		if (trees.has(id) || (await statIfPresent(path))) continue;
		trees.set(id, {
			path,
			revision: snapshot.commit,
			row: { id, name: snapshot.branch ?? basename(path), snapshot: true, undoable: false },
		});
	}
	return trees;
}

export async function readProjectGit(cwd: string) {
	const root = await realpath(cwd);
	if (!(await statIfPresent(join(root, ".git")))?.isDirectory()) return;
	const checkout = await locate(root, { prune: false });
	if (!checkout || checkout.main !== root || checkout.toplevel !== root || checkout.bareRepo) return;
	const [state, refs, staged, locks, trees] = await Promise.all([
		readRemoteGitSnapshot(root),
		gitOk(root, [
			"for-each-ref",
			"--sort=-committerdate",
			`--count=${BRANCH_LIMIT + 1}`,
			"--format=%(refname:strip=2)%00%(objectname)",
			"refs/heads",
		]),
		gitOk(root, [
			"diff",
			"--cached",
			"--name-only",
			"-z",
			"--no-renames",
			"--no-ext-diff",
			"--ignore-submodules=none",
		]),
		Promise.all(inProgress.map((name) => statIfPresent(join(root, ".git", name)))),
		managedTrees(checkout),
	]);
	if (!state) return;
	const head = checkout.entries[0];
	const hasHead = Boolean(head?.head && !/^0+$/.test(head.head));
	const blocked = locks.some(Boolean) || state.changes.some((item) => /U|AA|DD/.test(item.status));
	const allBranches = refs
		.split("\n")
		.filter(Boolean)
		.map((ref) => ref.split("\0")[0]);
	const branches = allBranches.slice(0, BRANCH_LIMIT);
	const included = new Set<string>();
	const changes: RemoteGitWorkspace["changes"][number][] = [];
	let bytes = 160_000 - Buffer.byteLength(JSON.stringify([branches, ...Array.from(trees.values(), (v) => v.row)]));
	for (const { path, status, before } of state.changes) {
		const canUnstage = !blocked && status[0] !== " " && status[0] !== "?";
		const item = { path, status, canStage: !blocked && status[1] !== " ", canUnstage };
		bytes -= Buffer.byteLength(JSON.stringify(item)) + 1;
		if (bytes < 0) break;
		changes.push(item);
		if (canUnstage) {
			included.add(path);
			if (before) included.add(before);
		}
	}
	const incomplete = state.truncated || changes.length !== state.changes.length;
	// Git commits the whole index, including paths excluded by the phone's file policy.
	const index = staged.split("\0").filter(Boolean);
	const canCommit = !incomplete && !blocked && index.length > 0 && index.every((name) => included.has(name));
	const version = sha256Hex(
		JSON.stringify([cwd, head, refs, staged, blocked, state.changes, state.dirty, ...trees.values()]),
	);
	const view: RemoteGitWorkspace = {
		version,
		current: head?.branch ?? null,
		branches,
		hasHead,
		canCommit,
		dirty: state.dirty || index.length > 0,
		changes,
		worktrees: Array.from(trees.values(), (tree) => tree.row),
		truncated: incomplete || allBranches.length > BRANCH_LIMIT,
	};
	if (Buffer.byteLength(JSON.stringify(view)) > 220_000)
		throw new RemoteOperationError("too_large", "Git state is too large");
	return { root, cwd, trees, view, state, blocked };
}

type Repository = NonNullable<Awaited<ReturnType<typeof readProjectGit>>>;

function checkAccess(access: ProjectAccess) {
	if (!access.allowed()) throw new RemoteOperationError("forbidden", "Project management is disabled");
}

async function editBranch(
	access: ProjectAccess,
	repo: Repository,
	action: "checkout" | "branch" | "worktree",
	value: unknown,
): Promise<RemoteProjectResult> {
	const { view, root } = repo;
	if (typeof value !== "string") return { status: "invalid" };
	const branch = value.trim();
	if (
		!branch ||
		branch.startsWith("-") ||
		branch.includes("@{") ||
		Buffer.byteLength(branch) > 240 ||
		/[\p{Cc}\p{Cs}]/u.test(branch) ||
		(await git(root, ["check-ref-format", "--branch", branch])).code !== 0
	)
		return { status: "invalid" };
	if (!view.hasHead) return { status: "unavailable" };
	if (action === "checkout" && !view.branches.includes(branch)) return { status: "missing" };
	if (action === "branch" && view.branches.includes(branch)) return { status: "exists" };
	if (action === "worktree") {
		if (!(await safeWorktreeFolder(root))) return { status: "invalid" };
		if (view.current === branch || view.worktrees.some((tree) => !tree.snapshot && tree.name === branch))
			return { status: "busy" };
		checkAccess(access);
		await createProjectWorktree({ projectCwd: root, branch });
	} else {
		if (view.dirty) return { status: "dirty" };
		checkAccess(access);
		await checkoutProjectBranch({ projectCwd: root, branch, create: action === "branch", protectIgnored: true });
	}
	return { status: "saved" };
}

async function editTree(
	access: ProjectAccess,
	repo: Repository,
	action: "chat" | "apply" | "undo" | "restore",
	id: unknown,
): Promise<RemoteProjectResult> {
	const { trees, root, cwd, view } = repo;
	const tree = typeof id === "string" ? trees.get(id) : undefined;
	if (!tree || tree.row.snapshot !== (action === "restore")) return { status: "missing" };
	const { path } = tree;
	if (!(await safeWorktreeFolder(root))) return { status: "invalid" };
	checkAccess(access);
	if (action === "restore") {
		await restoreWorktreeSnapshot(path);
		return { status: "saved" };
	}
	if (action === "chat") return { status: "session", session: await access.openSession(cwd, path) };
	if (action === "undo") {
		const record = appliedRecordOf(path);
		if (!tree.row.undoable || record?.projectRoot !== root || !record.undo) return { status: "unavailable" };
		for (const file of record.undo) await inspectRemoteProjectFile(root, file.path);
		checkAccess(access);
		const result = await undoWorktreeApply(path, false);
		return {
			status: result.status === "undone" ? "saved" : result.status === "changed" ? "conflict" : "unavailable",
		};
	}
	if (view.dirty) return { status: "dirty" };
	const result = await applyWorktreeToProject(path, async (project, worktree, paths) => {
		if (project !== root || worktree !== path) throw new RemoteOperationError("forbidden", "Unexpected worktree");
		for (const name of paths) {
			await inspectRemoteProjectFile(project, name);
			await inspectRemoteProjectFile(worktree, name);
		}
		checkAccess(access);
	});
	return {
		status: "applied",
		applied: result.applied.length,
		unresolved: result.conflicts.length + result.unmerged.length + result.skipped.length,
	};
}

export async function changeProjectGit(
	access: ProjectAccess,
	repo: Repository,
	input: Record<string, unknown>,
	pullRequest: (number: number) => Promise<RemoteProjectResult>,
): Promise<RemoteProjectResult> {
	const { view, root, cwd, state } = repo;
	const { action, version, path, message } = input;
	checkAccess(access);
	if (typeof version !== "string") return { status: "invalid" };
	if (version !== view.version) return { status: "conflict" };
	if (action === "preview") {
		if (typeof path !== "string" || !view.changes.some((item) => item.path === path)) return { status: "invalid" };
		const diff = await readRemoteGitDiff(root, path);
		checkAccess(access);
		return { status: "preview", diff };
	}
	if (action !== "chat" && (repo.blocked || (await access.busy(cwd)))) return { status: "busy" };
	checkAccess(access);
	switch (action) {
		case "pullRequest":
			if (
				typeof input.number !== "number" ||
				!Number.isSafeInteger(input.number) ||
				input.number <= 0 ||
				input.number > 2_147_483_647 ||
				!view.hasHead ||
				!(await safeWorktreeFolder(root))
			)
				return { status: "invalid" };
			return pullRequest(input.number);
		case "checkout":
		case "branch":
		case "worktree":
			return editBranch(access, repo, action, input.branch);
		case "apply":
		case "undo":
		case "chat":
		case "restore":
			return editTree(access, repo, action, input.worktreeId);
		case "stage":
		case "unstage": {
			const entry = view.changes.find((item) => item.path === path);
			if (!entry || !(action === "stage" ? entry.canStage : entry.canUnstage)) return { status: "invalid" };
			const before = state.changes.find((item) => item.path === entry.path)?.before;
			const names = action === "unstage" && before ? [before, entry.path] : [entry.path];
			for (const name of names) await inspectRemoteProjectFile(root, name);
			// Literal Git pathspecs still include descendants. File/directory replacements must be handled on desktop.
			const tracked = await gitOk(root, [
				"--literal-pathspecs",
				"ls-files",
				"--cached",
				"-z",
				...(view.hasHead ? ["--with-tree=HEAD"] : []),
				"--",
				...new Set(names.map((name) => name.split("/")[0])),
			]);
			if (
				tracked
					.split("\0")
					.some((file) => file && names.some((name) => file.startsWith(`${name}/`) || name.startsWith(`${file}/`)))
			)
				return { status: "invalid" };
			checkAccess(access);
			// reset with a literal path only changes the index, including on an unborn branch.
			await gitOk(root, [
				"--literal-pathspecs",
				...(action === "stage" ? ["add"] : ["reset", "-q"]),
				"--",
				...names,
			]);
			break;
		}
		case "commit":
			if (
				!view.canCommit ||
				typeof message !== "string" ||
				!message.trim() ||
				message.includes("\0") ||
				message.length > 2000
			)
				return { status: "invalid" };
			await gitOk(root, ["commit", "-m", message.trim()]);
			break;
		default:
			return { status: "invalid" };
	}
	notifyChanged();
	return { status: "saved" };
}

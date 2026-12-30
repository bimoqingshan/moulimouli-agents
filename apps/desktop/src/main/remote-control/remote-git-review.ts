import { execFile } from "node:child_process";
import { lstat, realpath } from "node:fs/promises";
import { devNull } from "node:os";
import * as path from "node:path";
import type { RemoteGitDiffResponse, RemoteGitStatusEntry, RemoteGitStatusResponse } from "@astravia/remote-control";
import { REMOTE_MAX_FILE_BYTES } from "@astravia/remote-control";
import { RemoteOperationError } from "./remote-error-mapping.js";
import { inspectRemoteProjectFile, isRemoteProjectPath, isRestrictedProjectPath } from "./remote-project-paths.js";

const MAX_STATUS_BYTES = 150 * 1024;
const MAX_STATUS_ENTRIES = 1500;
const MAX_PATCH_BYTES = 64 * 1024;
// Two escaped strings, the path and the envelope must still fit the data channel.
const MAX_ESCAPED_PATCH = 80 * 1024;
const gitFlags = [
	"--literal-pathspecs",
	"-c",
	"core.fsmonitor=false",
	"-c",
	"core.untrackedCache=false",
	"-c",
	"core.quotePath=false",
];
const gitEnv = {
	PATH: process.env.PATH,
	SystemRoot: process.env.SystemRoot,
	LC_ALL: "C",
	GIT_CONFIG_GLOBAL: devNull,
	GIT_CONFIG_NOSYSTEM: "1",
	GIT_ATTR_NOSYSTEM: "1",
	GIT_OPTIONAL_LOCKS: "0",
	GIT_TERMINAL_PROMPT: "0",
	GIT_NO_LAZY_FETCH: "1",
};

function forbidden(): never {
	throw new RemoteOperationError("forbidden", "Git path is not available to the phone");
}
function unavailable(): RemoteOperationError {
	return new RemoteOperationError("internal_error", "Git review unavailable", true);
}

interface CommandResult {
	bytes: Buffer;
	clipped: boolean;
}
function git(cwd: string, args: string[], maxBuffer: number, allowedExit?: number): Promise<CommandResult> {
	return new Promise((resolve, reject) => {
		execFile(
			"git",
			[...gitFlags, ...args],
			{ cwd, env: gitEnv, windowsHide: true, timeout: 5_000, maxBuffer, encoding: "buffer" },
			(error, bytes) => {
				if (!error || (allowedExit !== undefined && error.code === allowedExit)) resolve({ bytes, clipped: false });
				else if (error.code === "ERR_CHILD_PROCESS_STDIO_MAXBUFFER" && bytes.length === maxBuffer)
					resolve({ bytes, clipped: true });
				else if (error.killed) reject(new RemoteOperationError("request_timeout", "Git review timed out", true));
				else reject(unavailable());
			},
		);
	});
}

interface Change extends RemoteGitStatusEntry {
	before?: string;
	objects: string[];
	stamp?: number[];
}
interface Snapshot {
	cwd: string;
	flags: string[];
	branch?: string;
	changes: Change[];
	dirty: boolean;
	truncated: boolean;
}

/** Porcelain v2 -z paths are repo-relative. Rename records put the destination first. */
function parseChanges(output: Buffer, prefix: string) {
	const records = output.toString("utf8").split("\0");
	records.pop(); // Empty terminator, or an incomplete record if Git hit the output cap.
	const changes = new Map<string, Change>();
	let branch: string | undefined;
	for (let i = 0; i < records.length; i++) {
		if (changes.size >= MAX_STATUS_ENTRIES * 2) return { branch, changes: [...changes.values()], truncated: true };
		const record = records[i];
		if (record.startsWith("# branch.head ")) {
			const head = record.slice("# branch.head ".length);
			if (head && head.length <= 1024) branch = head === "(detached)" ? "HEAD" : head;
			continue;
		}
		const fields = record.split(" ");
		const kind = fields[0];
		const rename = kind === "2";
		const old = rename ? records[++i] : undefined;
		const start = kind === "?" ? 1 : kind === "1" ? 8 : rename ? 9 : kind === "u" ? 10 : 0;
		if (!start || fields.length <= start) continue;
		const raw = fields.slice(start).join(" ");
		if (!raw.startsWith(prefix) || (rename && !old?.startsWith(prefix))) continue;
		const name = raw.slice(prefix.length);
		const before = old?.slice(prefix.length);
		if (!isRemoteProjectPath(name) || (before !== undefined && !isRemoteProjectPath(before))) continue;
		if (kind === "?") {
			const deleted = changes.get(name);
			changes.set(name, { path: name, status: deleted ? "D?" : "??", objects: deleted?.objects ?? [] });
			continue;
		}
		const modesEnd = kind === "u" ? 7 : 6;
		// Reject symlinks and gitlinks even when they exist only in the index or HEAD.
		if (fields.slice(3, modesEnd).some((mode) => !/^100[0-7]{3}$|^000000$/.test(mode))) continue;
		const objects = fields.slice(modesEnd, rename ? 8 : start).filter((oid) => !/^(?:0+)$/.test(oid));
		if (objects.some((oid) => !/^([\da-f]{40}|[\da-f]{64})$/.test(oid))) continue;
		changes.set(name, { path: name, status: fields[1].replaceAll(".", " "), before, objects });
	}
	return { branch, changes: [...changes.values()], truncated: false };
}

// A worktree comparison can otherwise run local clean/process filters even with --no-ext-diff.
async function filterOverrides(cwd: string): Promise<string[]> {
	const { bytes, clipped } = await git(
		cwd,
		["config", "--null", "--name-only", "--get-regexp", "^filter\\..*\\.(clean|process|required)$"],
		8192,
		1,
	);
	if (clipped) throw unavailable();
	return [...new Set(bytes.toString("utf8").split("\0").filter(Boolean))].flatMap((name) => {
		if (!/^filter\.[\w.-]+\.(clean|process|required)$/.test(name)) throw unavailable();
		return ["-c", name + (name.endsWith(".required") ? "=false" : "=")];
	});
}

export async function readRemoteGitSnapshot(directory: string): Promise<Snapshot | undefined> {
	if (!path.isAbsolute(directory)) return;
	if (isRestrictedProjectPath(path.resolve(directory))) forbidden();
	const cwd = await realpath(directory).catch(() => undefined);
	if (!cwd) return;
	if (isRestrictedProjectPath(cwd) || (await lstat(directory)).isSymbolicLink()) forbidden();
	const root = await git(cwd, ["rev-parse", "--show-prefix"], 8192).catch(() => undefined);
	if (!root) return;
	if (root.clipped) throw unavailable();
	const prefix = root.bytes.toString("utf8").replace(/\n$/, "");
	const flags = await filterOverrides(cwd);
	const result = await git(
		cwd,
		[
			...flags,
			"status",
			"--porcelain=v2",
			"--branch",
			"--no-ahead-behind",
			"-z",
			"--untracked-files=all",
			"--find-renames",
			"--ignore-submodules=all",
			"--",
			".",
		],
		8 * 1024 * 1024,
	);
	const { branch, changes, truncated: partial } = parseChanges(result.bytes, prefix);
	const dirty = result.clipped || /(?:^|\0)[^#\0]/.test(result.bytes.toString("utf8"));
	const visible: Change[] = [];
	let remaining = MAX_STATUS_BYTES;
	let truncated = result.clipped || partial;
	for (let i = 0; i < changes.length; i += 16) {
		const safe = await Promise.all(
			changes.slice(i, i + 16).map(async (change) => {
				try {
					const info = await inspectRemoteProjectFile(cwd, change.path);
					if (info) change.stamp = [info.ino, info.size, info.mtimeMs, info.ctimeMs];
					if (change.before) await inspectRemoteProjectFile(cwd, change.before);
					return change;
				} catch {
					return undefined;
				}
			}),
		);
		for (const change of safe) {
			if (!change) continue;
			remaining -= Buffer.byteLength(JSON.stringify({ path: change.path, status: change.status })) + 1;
			if (remaining < 0 || visible.length === MAX_STATUS_ENTRIES) {
				truncated = true;
				return { cwd, flags, branch, changes: visible, truncated, dirty };
			}
			visible.push(change);
		}
	}
	return { cwd, flags, branch, changes: visible, truncated, dirty };
}

export async function readRemoteGitStatus(cwd: string): Promise<RemoteGitStatusResponse> {
	const state = await readRemoteGitSnapshot(cwd);
	if (!state) return { isRepo: false, entries: [] };
	return {
		isRepo: true,
		...(state.branch ? { branch: state.branch } : {}),
		entries: state.changes.map(({ path, status }) => ({ path, status })),
		...(state.truncated ? { truncated: true } : {}),
	};
}

function boundedPatch(bytes: Buffer) {
	const decode = (length: number) =>
		new TextDecoder("utf-8", { fatal: true }).decode(bytes.subarray(0, length), { stream: length < bytes.length });
	let high = Math.min(MAX_PATCH_BYTES, bytes.length);
	let low = 0;
	if (Buffer.byteLength(JSON.stringify(decode(high))) > MAX_ESCAPED_PATCH) {
		while (low < high) {
			const mid = Math.ceil((low + high) / 2);
			if (Buffer.byteLength(JSON.stringify(decode(mid))) > MAX_ESCAPED_PATCH) high = mid - 1;
			else low = mid;
		}
	}
	return { text: decode(high), truncated: high < bytes.length };
}

async function patch(state: Snapshot, change: Change, staged: boolean) {
	const fresh = !staged && change.status[1] === "?";
	const names = staged && change.before ? [change.before, change.path] : [change.path];
	const mode = fresh ? ["--no-index"] : staged ? ["--cached"] : [];
	const { bytes, clipped } = await git(
		state.cwd,
		[
			...state.flags,
			"diff",
			...mode,
			"--numstat",
			"-z",
			"--patch",
			"--relative",
			"--no-color",
			"--no-ext-diff",
			"--no-textconv",
			"--ignore-submodules=all",
			"--",
			...(fresh ? ["/dev/null"] : []),
			...names,
		],
		256 * 1024,
		fresh ? 1 : undefined,
	);
	if (!bytes.length) return { text: "", truncated: false };
	const separator = bytes.indexOf("\0\0");
	if (separator < 0) throw unavailable();
	// Even a literal pathspec can expand to descendants if a deleted file has
	// become a directory in another tree. Check every name in the same diff.
	const stats = bytes.subarray(0, separator).toString("utf8");
	for (const record of stats.split("\0")) {
		const file = record.replace(/^(?:\d+|-)\t(?:\d+|-)\t/, "");
		if (file && !(fresh && file === "/dev/null") && !names.includes(file)) forbidden();
	}
	const body = bytes.subarray(separator + 2);
	if (stats.includes("-\t-\t") || body.includes(0)) return;
	try {
		const result = boundedPatch(body);
		return { text: result.text, truncated: clipped || result.truncated };
	} catch {
		return;
	}
}

export async function readRemoteGitDiff(cwd: string, name: string): Promise<RemoteGitDiffResponse> {
	if (!isRemoteProjectPath(name)) forbidden();
	const state = await readRemoteGitSnapshot(cwd);
	const change = state?.changes.find((item) => item.path === name);
	if (!state || !change) throw new RemoteOperationError("not_found", "No visible Git change for this file");
	const empty = { path: name, staged: "", unstaged: "", binary: false, truncated: false };
	if (((await inspectRemoteProjectFile(state.cwd, name))?.size ?? 0) > REMOTE_MAX_FILE_BYTES)
		return { ...empty, truncated: true };
	for (const oid of new Set(change.objects)) {
		const size = await git(state.cwd, ["cat-file", "-s", oid], 8192);
		if (size.clipped || Number(size.bytes.toString()) > REMOTE_MAX_FILE_BYTES) return { ...empty, truncated: true };
	}
	const staged =
		change.status[0] !== " " && change.status[0] !== "?"
			? await patch(state, change, true)
			: { text: "", truncated: false };
	const unstaged = change.status[1] !== " " ? await patch(state, change, false) : { text: "", truncated: false };
	if (!staged || !unstaged) return { ...empty, binary: true };
	await inspectRemoteProjectFile(state.cwd, name);
	return {
		path: name,
		staged: staged.text,
		unstaged: unstaged.text,
		binary: false,
		truncated: staged.truncated || unstaged.truncated,
	};
}

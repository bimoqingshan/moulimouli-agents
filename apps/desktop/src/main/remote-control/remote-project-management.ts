import { lstat, mkdir, mkdtemp, realpath, rename, rm } from "node:fs/promises";
import { basename, dirname, isAbsolute, join, resolve } from "node:path";
import type {
	RemoteManagedProject,
	RemoteProjectCatalog,
	RemoteProjectChange,
	RemoteProjectResult,
	RemoteResponsePayloads,
	RemoteSessionSummary,
} from "@astravia/remote-control";
import { sha256Hex } from "@astravia/remote-control";
import { deriveRepoDirName, type ProjectCloneInput, type ProjectCloneResult } from "../projects/project-clone.js";
import { sameProjectPath } from "../projects/project-path.js";
import type { ProjectListSnapshot, ProjectService } from "../projects/project-service.js";
import { exportProject, importProject } from "../projects/project-transfer.js";
import { git, nestedWorktreesDir } from "../worktrees/worktree-git.js";
import { pickGitHubRemote } from "../worktrees/worktree-model.js";
import { createPullRequestWorktree, type PullRequestSources } from "../worktrees/worktree-service.js";
import { RemoteOperationError } from "./remote-error-mapping.js";
import { changeProjectGit, readProjectGit, safeWorktreeFolder } from "./remote-project-git.js";
import { type ProjectJobContext, RemoteProjectJobs } from "./remote-project-jobs.js";
import { isRemoteProjectPath, isRestrictedProjectPath } from "./remote-project-paths.js";

export interface ProjectAccess {
	readonly deviceId: string;
	allowed(): boolean;
	busy(projectCwd: string): Promise<boolean>;
	openSession(projectCwd: string, worktreePath?: string): Promise<RemoteSessionSummary>;
	changed(removed?: string): void;
}

interface Dependencies {
	projects: ProjectService;
	confirmClone(url: string, target: string, signal: AbortSignal): Promise<boolean>;
	clone(input: ProjectCloneInput): Promise<ProjectCloneResult>;
	cancelClone(requestId: string): void;
	gitAvailable(): boolean;
	choose(): Promise<string | undefined>;
	chooseImport(): Promise<string | undefined>;
	chooseExport(source: string): Promise<string | undefined>;
	confirmPullRequest(repo: string, number: number, cwd: string, signal: AbortSignal): Promise<boolean>;
	prSources?: PullRequestSources;
}

function permitted(access: ProjectAccess): void {
	if (!access.allowed()) throw new RemoteOperationError("forbidden", "Project management is disabled");
}

function local(path: string): boolean {
	return isAbsolute(path) && !/^[\\/]{2}/.test(path) && !isRestrictedProjectPath(resolve(path));
}

function projectRows(snapshot: ProjectListSnapshot) {
	const rows = new Map<string, { path: string; item: RemoteManagedProject }>();
	for (const archived of [false, true]) {
		for (const entry of archived ? snapshot.archivedProjects : snapshot.projects) {
			if (!local(entry.path)) continue;
			const folder = basename(entry.path);
			const id = sha256Hex(entry.path);
			rows.set(id, { path: entry.path, item: { id, name: entry.name?.trim() || folder, folder, archived } });
		}
	}
	const version = sha256Hex(JSON.stringify([snapshot.workspacePath, ...rows.values()]));
	return { rows, version };
}

function folderName(value: unknown): string | undefined {
	if (typeof value !== "string") return;
	const name = value.trim();
	if (
		!isRemoteProjectPath(name) ||
		name.startsWith(".") ||
		/[/*?"<>|]/.test(name) ||
		/[.]$/.test(name) ||
		Buffer.byteLength(name) > 200
	)
		return;
	return name;
}

function cloneName(raw: string): string | undefined {
	if (raw.length > 2048 || !/^https:\/\/[a-z\d.-]+(?::\d+)?\/[\w./-]+$/i.test(raw)) return;
	if (!URL.canParse(raw) || raw.split("/").some((part) => part === "." || part === "..")) return;
	return folderName(deriveRepoDirName(raw));
}

function parseChange(input: Record<string, unknown>): RemoteProjectChange | undefined {
	const { action, version, projectId, url } = input;
	if (typeof version !== "string" || !version) return;
	const name = folderName(input.name);
	if ((action === "open" || action === "create") && name) return { action, version, name };
	if (action === "clone" && typeof url === "string") return { action, version, url: url.trim() };
	if (action === "cancelClone" && typeof input.jobId === "string" && input.jobId)
		return { action, version, jobId: input.jobId };
	if (action === "choose" || action === "import") return { action, version };
	if (typeof projectId !== "string" || !projectId) return;
	if (action === "rename" && name) return { action, projectId, version, name };
	if (
		action === "archive" ||
		action === "unarchive" ||
		action === "remove" ||
		action === "chat" ||
		action === "export"
	)
		return { action, projectId, version };
	return;
}

async function directory(path: string): Promise<"directory" | "missing" | "invalid"> {
	try {
		const info = await lstat(path);
		if (!info.isDirectory() || isRestrictedProjectPath(await realpath(path))) return "invalid";
		return "directory";
	} catch (error) {
		if ((error as NodeJS.ErrnoException).code === "ENOENT") return "missing";
		throw error;
	}
}

export class RemoteProjectManagement {
	private readonly jobs = new RemoteProjectJobs();
	private writing = false;
	constructor(private readonly deps: Dependencies) {}

	async catalog(access: ProjectAccess): Promise<RemoteProjectCatalog> {
		permitted(access);
		const { rows, version } = projectRows(await this.deps.projects.list());
		permitted(access);
		const job = this.jobs.current(access.deviceId);
		const result = {
			version,
			projects: [...rows.values()].map((row) => row.item),
			...(job ? { job } : {}),
		};
		if (Buffer.byteLength(JSON.stringify(result)) > 220_000)
			throw new RemoteOperationError("too_large", "Project list is too large");
		return result;
	}

	private async repository(access: ProjectAccess, projectId: unknown) {
		permitted(access);
		const rows = projectRows(await this.deps.projects.list()).rows;
		const row = typeof projectId === "string" ? rows.get(projectId) : undefined;
		if (!row || row.item.archived || (await directory(row.path)) !== "directory")
			return { status: "missing" } as const;
		if (!this.deps.gitAvailable()) return { status: "unavailable" } as const;
		permitted(access);
		const repo = await readProjectGit(row.path);
		permitted(access);
		if (!repo) return { status: "notRepo" } as const;
		return { status: "ready", repo } as const;
	}

	async branches(access: ProjectAccess, projectId: unknown): Promise<RemoteResponsePayloads["project.git.branches"]> {
		try {
			const result = await this.repository(access, projectId);
			if (result.status !== "ready") return result;
			const job = this.jobs.current(access.deviceId, sha256Hex(result.repo.cwd));
			return { status: "ready", git: job?.kind === "pullRequest" ? { ...result.repo.view, job } : result.repo.view };
		} catch (error) {
			if (error instanceof RemoteOperationError) throw error;
			return { status: "failed" };
		}
	}

	async changeGit(access: ProjectAccess, input: Record<string, unknown>): Promise<RemoteProjectResult> {
		permitted(access);
		if (this.writing) return { status: "busy" };
		this.writing = true;
		try {
			const result = await this.repository(access, input.projectId);
			if (result.status !== "ready") return result;
			if (this.jobs.busy && input.action !== "preview") return { status: "busy" };
			const change = await changeProjectGit(access, result.repo, input, (number) =>
				this.startPullRequest(access, result.repo.root, result.repo.cwd, result.repo.view.version, number),
			);
			if (change.status === "saved" || change.status === "applied") access.changed();
			return change;
		} catch (error) {
			if (error instanceof RemoteOperationError) throw error;
			return { status: "failed" };
		} finally {
			this.writing = false;
		}
	}

	async manage(access: ProjectAccess, input: Record<string, unknown>): Promise<RemoteProjectResult> {
		permitted(access);
		const change = parseChange(input);
		if (!change) return { status: "invalid" };
		if (change.action === "cancelClone")
			return { status: this.jobs.cancel(access.deviceId, change.jobId) ? "saved" : "conflict" };
		if (this.jobs.busy) return { status: "busy" };
		if (this.writing) return { status: "busy" };
		this.writing = true;
		try {
			const snapshot = await this.deps.projects.list();
			const { version, rows } = projectRows(snapshot);
			permitted(access);
			if (change.version !== version) return { status: "conflict" };
			if (change.action === "choose")
				return this.jobs.start(access, "choose", undefined, async (job) => {
					const path = await this.deps.choose();
					if (!path) return;
					if (!local(path) || (await directory(path)) !== "directory") throw new Error("Unsupported folder");
					job.begin();
					const project = await this.deps.projects.open(path);
					return { name: project.name };
				});
			if (change.action === "import") {
				const parent = snapshot.workspacePath;
				if (!local(parent) || (await directory(parent)) === "invalid") return { status: "invalid" };
				return this.jobs.start(access, "import", undefined, async (job) => {
					const path = await this.deps.chooseImport();
					if (!path) return;
					job.begin();
					if ((await directory(parent)) === "invalid") throw new Error("Workspace changed");
					const result = await importProject(path, this.deps.projects, (workspace, destination) => {
						job.check();
						if (workspace !== parent || !local(destination) || !folderName(basename(destination)))
							throw new Error("Unsupported project");
					});
					return { name: result.name, missingSources: result.missingSources?.length };
				});
			}
			if (!("projectId" in change)) return await this.add(access, snapshot, change);
			const row = rows.get(change.projectId);
			if (!row) return { status: "missing" };
			const { path, item } = row;
			if (change.action === "export") {
				if (await access.busy(path)) return { status: "busy" };
				if ((await directory(path)) !== "directory") return { status: "missing" };
				return this.jobs.start(access, "export", item.name, async (job) => {
					const exported = await exportProject(path, async (source) => {
						const target = await this.deps.chooseExport(source);
						if (!target) return;
						const current = projectRows(await this.deps.projects.list()).rows.get(item.id);
						if (current?.path !== path || (await directory(path)) !== "directory" || (await access.busy(path)))
							throw new Error("Project changed");
						job.begin();
						return target;
					});
					return exported.saved ? {} : undefined;
				});
			}
			if (change.action === "chat") {
				if (item.archived || (await directory(path)) !== "directory") return { status: "missing" };
				permitted(access);
				return { status: "session", session: await access.openSession(path) };
			}
			if (change.action === "archive" || change.action === "remove") {
				if (await access.busy(path)) return { status: "busy" };
				permitted(access);
			}
			switch (change.action) {
				case "rename":
					await this.deps.projects.rename(path, change.name);
					break;
				case "archive":
					if (item.archived) return { status: "conflict" };
					await this.deps.projects.archive(path);
					break;
				case "unarchive":
					if (!item.archived) return { status: "conflict" };
					if ((await directory(path)) !== "directory") return { status: "missing" };
					permitted(access);
					await this.deps.projects.unarchive(path);
					break;
				case "remove":
					await this.deps.projects.remove(path);
					break;
			}
			access.changed(change.action === "archive" || change.action === "remove" ? path : undefined);
			return { status: "saved" };
		} catch (error) {
			if (error instanceof RemoteOperationError) throw error;
			return { status: "failed" };
		} finally {
			this.writing = false;
		}
	}

	private async add(
		access: ProjectAccess,
		snapshot: ProjectListSnapshot,
		change: Extract<RemoteProjectChange, { action: "create" | "open" | "clone" }>,
	): Promise<RemoteProjectResult> {
		const name = change.action === "clone" ? cloneName(change.url) : change.name;
		const parent = snapshot.workspacePath;
		if (!name || !local(parent)) return { status: "invalid" };
		const target = join(parent, name);
		if ([...snapshot.projects, ...snapshot.archivedProjects].some((p) => sameProjectPath(p.path, target)))
			return { status: "exists" };
		const workspace = await directory(parent);
		if (workspace === "invalid") return { status: "invalid" };
		const state = await directory(target);
		if (state === "invalid") return { status: "invalid" };
		permitted(access);
		if (change.action === "open") {
			if (state === "missing") return { status: "missing" };
			await this.deps.projects.open(target);
		} else {
			if (state !== "missing") return { status: "exists" };
			if (change.action === "clone") {
				if (!this.deps.gitAvailable()) return { status: "unavailable" };
				return this.jobs.start(access, "clone", name, (job) => this.clone(job, change.url, parent, target, name));
			}
			await this.deps.projects.create(name, target);
		}
		access.changed();
		return { status: "saved" };
	}

	private async clone(job: ProjectJobContext, url: string, parent: string, target: string, name: string) {
		if (!(await this.deps.confirmClone(url, target, job.signal))) return;
		job.check();
		if ((await this.deps.projects.list()).workspacePath !== parent || (await directory(target)) !== "missing")
			throw new Error("Destination changed");
		await mkdir(parent, { recursive: true });
		if ((await directory(parent)) !== "directory") throw new Error("Invalid workspace");
		job.begin();
		// Limit the clone service's cancellation cleanup to a folder owned by this job.
		const temp = await mkdtemp(join(parent, ".clone-"));
		try {
			job.check();
			const cancel = () => this.deps.cancelClone(job.id);
			job.signal.addEventListener("abort", cancel, { once: true });
			const result = await this.deps.clone({ requestId: job.id, url, parentDir: temp });
			job.signal.removeEventListener("abort", cancel);
			if (
				"error" in result ||
				result.path !== join(temp, name) ||
				(await directory(result.path)) !== "directory" ||
				(await this.deps.projects.list()).workspacePath !== parent ||
				(await directory(target)) !== "missing"
			)
				throw new Error("Clone unavailable");
			job.check();
			await rename(result.path, target);
		} finally {
			await rm(temp, { recursive: true, force: true });
		}
		job.check();
		await this.deps.projects.open(target, name);
		return {};
	}

	private async startPullRequest(
		access: ProjectAccess,
		root: string,
		cwd: string,
		version: string,
		number: number,
	): Promise<RemoteProjectResult> {
		const remotes = await git(root, ["config", "--get-regexp", "^remote\\..*\\.url$"]);
		const github = remotes.code === 0 ? pickGitHubRemote(remotes.stdout) : null;
		if (!github || github.remote.startsWith("-")) return { status: "unavailable" };
		const repo = `${github.owner}/${github.repo}`;
		return this.jobs.start(
			access,
			"pullRequest",
			`${repo} #${number}`,
			async (job) => {
				if (!(await this.deps.confirmPullRequest(repo, number, root, job.signal))) return;
				job.check();
				const project = await this.repository(access, sha256Hex(cwd));
				if (
					project.status !== "ready" ||
					project.repo.view.version !== version ||
					project.repo.root !== root ||
					(await access.busy(cwd))
				)
					throw new Error("Project changed");
				job.begin();
				const result = await createPullRequestWorktree(
					{ projectCwd: root, number },
					this.deps.prSources,
					async (source) => {
						job.check();
						if (
							source.remote !== github.remote ||
							source.owner !== github.owner ||
							source.repo !== github.repo ||
							!(await safeWorktreeFolder(root)) ||
							(await access.busy(cwd))
						)
							throw new Error("Worktree destination changed");
						job.check();
					},
				);
				if (
					dirname(result.worktreePath) !== nestedWorktreesDir(root) ||
					(result.reused &&
						!project.repo.view.worktrees.some((tree) => tree.id === sha256Hex(result.worktreePath)))
				) {
					throw new Error("Worktree outside the project");
				}
				return { name: result.branch };
			},
			sha256Hex(cwd),
		);
	}

	cancel(deviceId?: string): void {
		this.jobs.cancel(deviceId);
	}
}

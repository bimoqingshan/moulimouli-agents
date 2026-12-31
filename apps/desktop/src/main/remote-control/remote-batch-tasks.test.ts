import { mkdir, mkdtemp, readFile, rm, writeFile } from "node:fs/promises";
import { tmpdir } from "node:os";
import { join } from "node:path";
import type { RuntimeHost } from "@astravia/runtime-core";
import { expect, it, vi } from "vitest";
import { getBatchTaskExecutorState } from "../batch-tasks/batch-task-executor.js";
import { BatchTaskService } from "../batch-tasks/batch-task-service.js";
import { saveTaskState } from "../batch-tasks/batch-task-state.js";
import { createRemoteBatchTasks } from "./remote-batch-tasks.js";

interface BatchConfig {
	workspacePath: string;
	projects: { name: string; path: string }[];
	archivedProjects: { name: string; path: string }[];
}

let config: BatchConfig;
vi.mock("../ipc/fs.js", () => ({
	readDesktopConfig: async () => config,
	updateDesktopConfig: async (change: (current: BatchConfig) => BatchConfig) => {
		config = change(config);
		return config;
	},
}));
vi.mock("../logger.js", () => ({
	getAppLogger: () => ({ info: vi.fn(), debug: vi.fn(), warn: vi.fn(), error: vi.fn() }),
}));
vi.mock("../app-monitor/app-monitor-service.js", () => ({
	recordBatchProjectCreated: vi.fn(),
	recordBatchRunStarted: vi.fn(),
	monitorRuntimeSession: vi.fn(),
}));
vi.mock("../webhook/index.js", () => ({ getWebhookManager: vi.fn() }));
vi.mock("../sandbox/capability.js", () => ({ assertSandboxAvailableForMode: vi.fn() }));

it("creates an idle batch on disk, lists the persisted settings and surfaces a name collision without overwriting", async () => {
	const root = await mkdtemp(join(tmpdir(), "remote-batch-"));
	try {
		config = { workspacePath: root, projects: [], archivedProjects: [] };
		const folders = [join(root, "a", "src"), join(root, "b", "src")];
		for (const folder of folders) await mkdir(folder, { recursive: true });
		const batch = createRemoteBatchTasks(
			new BatchTaskService(() => {
				throw new Error("unexpected runtime access");
			}),
		);
		const input = { name: "Reviews", prompt: "Review", folders, concurrency: 2, executionMode: "sandbox" } as const;
		const projectId = join(root, "Reviews");
		expect(await batch.createProject?.(input)).toEqual({ projectId });
		expect(config.projects).toEqual([{ name: "Reviews", path: projectId }]);
		expect(await batch.createProject?.({ ...input, prompt: "Replace", executionMode: "full-access" })).toEqual({
			nameTaken: true,
		});
		const projects = await batch.listProjects();
		expect(projects).toMatchObject([
			{
				id: projectId,
				prompt: "Review",
				concurrency: 2,
				executionMode: "sandbox",
				running: 0,
				pending: 2,
				total: 2,
				tasks: [{ status: "pending" }, { status: "pending" }],
			},
		]);
		expect(new Set(projects[0]?.tasks.map((task) => task.name)).size).toBe(2);
	} finally {
		await rm(root, { recursive: true, force: true });
	}
});

it("persists selected settings, appends registered folders and protects concurrent edits and unrelated tasks", async () => {
	const root = await mkdtemp(join(tmpdir(), "batch-settings-"));
	try {
		config = { workspacePath: root, projects: [], archivedProjects: [] };
		const source = join(root, "one");
		const extra = join(root, "two");
		for (const folder of [source, extra]) await mkdir(folder);
		const service = new BatchTaskService(() => {
			throw new Error("must not execute a task");
		});
		const batch = createRemoteBatchTasks(service, {
			models: () => [
				{ key: "local/text", name: "Text", provider: "local", thinkingLevels: [], supportsImage: false },
			],
			listSkills: async () => [
				{ name: "audit", alias: "Audit", source: "market", type: "skill", description: "Check reports" },
			],
		});
		const configuration = {
			modelKey: "local/text",
			skills: ["audit"],
			timeoutMinutes: 45,
			notifyEnabled: true,
			artifactPatterns: ["*.md"],
		};
		const setup = {
			name: "Reports",
			prompt: "Write",
			folders: [source],
			concurrency: 1,
			executionMode: "sandbox",
			configuration,
		} as const;
		await expect(
			batch.createProject?.({ ...setup, configuration: { ...configuration, skills: ["absent"] } }),
		).rejects.toMatchObject({ code: "not_found" });
		const projectId = join(root, setup.name);
		await expect(batch.createProject?.(setup)).resolves.toEqual({ projectId });
		const project = await service.getProject(projectId);
		const revision = { projectId, updatedAt: project.updatedAt };
		const sources = new Set([source, extra]);
		await expect(batch.options?.(revision, sources)).resolves.toMatchObject({ configuration, sources: [source] });
		await expect(batch.options?.(revision, new Set())).resolves.toMatchObject({ sources: [] });
		const edit = {
			...revision,
			prompt: "Update",
			folders: [extra],
			executionMode: "full-access",
			concurrency: 2,
			configuration: { skills: [], timeoutMinutes: 120, notifyEnabled: false, artifactPatterns: [] },
		} as const;
		await expect(batch.updateProject?.({ ...edit, projectId: join(root, "unknown") })).rejects.toMatchObject({
			code: "not_found",
		});
		await expect(
			batch.updateProject?.({ ...edit, configuration: { ...configuration, modelKey: "missing" } }),
		).rejects.toMatchObject({ code: "not_found" });
		const writes = await Promise.allSettled([batch.updateProject?.(edit), batch.updateProject?.(edit)]);
		expect(writes.filter((write) => write.status === "fulfilled")).toHaveLength(1);
		await expect(batch.updateProject?.(edit)).rejects.toMatchObject({ code: "busy" });
		const saved = await service.getProject(projectId);
		expect(saved).toMatchObject({
			prompt: "Update",
			concurrency: 2,
			executionMode: "full-access",
			timeoutMinutes: 120,
			notifyEnabled: false,
		});
		expect(saved.modelKey).toBeUndefined();
		expect(saved.skills).toBeUndefined();
		expect(saved.artifactPatterns).toBeUndefined();
		expect(saved.tasks.map((task) => [task.sourcePath, task.status])).toEqual([
			[source, "pending"],
			[extra, "pending"],
		]);
		const updatedAt = saved.updatedAt;
		await expect(
			batch.recover?.({ projectId, updatedAt, action: "reset", taskIds: [saved.tasks[0]!.id] }),
		).rejects.toMatchObject({ code: "busy" });
		await expect(
			batch.recover?.({ projectId, updatedAt, action: "resume", taskId: "other", text: "Continue" }),
		).rejects.toMatchObject({ code: "busy" });
	} finally {
		await rm(root, { recursive: true, force: true });
	}
});

it("rejects recovery when the project or selected failures changed after the registered list was read", async () => {
	const root = await mkdtemp(join(tmpdir(), "batch-revision-"));
	vi.useFakeTimers({ toFake: ["setTimeout", "clearTimeout"] });
	try {
		config = { workspacePath: root, projects: [], archivedProjects: [] };
		const folders = ["paused", "failed", "fixed"].map((name) => join(root, name));
		for (const folder of folders) await mkdir(folder);
		const service = new BatchTaskService(() => {
			throw new Error("Stale recovery must not access the runtime");
		});
		const batch = createRemoteBatchTasks(service);
		const project = await service.createProject({
			name: "Reports",
			prompt: "Write",
			folders,
			concurrency: 1,
			executionMode: "sandbox",
		});
		const [paused, failed, fixed] = project.tasks;
		if (!paused || !failed || !fixed) throw new Error("Missing batch tasks");
		for (const task of project.tasks) {
			await saveTaskState(project.id, task.id, {
				taskId: task.id,
				status: task === paused ? "paused" : "failed",
				lastModified: 1,
			});
		}
		const output = join(failed.cwd, "draft.md");
		await writeFile(output, "Keep");
		const revision = { projectId: project.id, updatedAt: project.updatedAt };
		// Hold the registration snapshot stable while a desktop edit lands on disk.
		const snapshot = await service.listProjects();
		vi.spyOn(service, "listProjects").mockResolvedValue(snapshot);
		await saveTaskState(project.id, fixed.id, { taskId: fixed.id, status: "completed", lastModified: 2 });
		await expect(
			batch.recover?.({ ...revision, action: "reset", taskIds: [failed.id, fixed.id] }),
		).rejects.toMatchObject({ code: "busy" });
		await service.updateProject(project.id, { prompt: "Revised", executionMode: "full-access" });
		await expect(
			batch.recover?.({ ...revision, action: "resume", taskId: paused.id, text: "Continue" }),
		).rejects.toMatchObject({ code: "busy" });
		for (const action of ["reset", "retry"] as const) {
			await expect(batch.recover?.({ ...revision, action, taskIds: [failed.id] })).rejects.toMatchObject({
				code: "busy",
			});
		}
		expect(await readFile(output, "utf8")).toBe("Keep");
		expect((await service.getProject(project.id)).tasks.map((task) => task.status)).toEqual([
			"paused",
			"failed",
			"completed",
		]);
	} finally {
		await vi.runOnlyPendingTimersAsync();
		vi.useRealTimers();
		await rm(root, { recursive: true, force: true });
	}
});

it("does not enqueue a retry with execution settings changed during session cleanup", async () => {
	const root = await mkdtemp(join(tmpdir(), "batch-retry-"));
	vi.useFakeTimers({ toFake: ["setTimeout", "clearTimeout"] });
	try {
		config = { workspacePath: root, projects: [], archivedProjects: [] };
		const source = join(root, "source");
		await mkdir(source);
		const projectId = join(root, "Reports");
		const service = new BatchTaskService(() => runtime);
		const runtime: RuntimeHost = {
			deleteSession: async () => {
				await service.updateProject(projectId, { executionMode: "full-access" });
			},
		} as unknown as RuntimeHost;
		const project = await service.createProject({
			name: "Reports",
			prompt: "Write",
			folders: [source],
			concurrency: 1,
			executionMode: "sandbox",
		});
		const taskId = project.tasks[0]!.id;
		await saveTaskState(projectId, taskId, {
			taskId,
			status: "failed",
			sessionPath: join(root, "session.jsonl"),
			lastModified: 1,
		});
		const batch = createRemoteBatchTasks(service);
		await expect(
			batch.recover?.({ projectId, updatedAt: project.updatedAt, action: "retry", taskIds: [taskId] }),
		).rejects.toMatchObject({ code: "busy" });
		expect((await service.getProject(projectId)).tasks[0]?.status).toBe("pending");
		expect(getBatchTaskExecutorState().activeTasks).toEqual([]);
	} finally {
		await vi.runOnlyPendingTimersAsync();
		vi.useRealTimers();
		await rm(root, { recursive: true, force: true });
	}
});

it("resumes a paused session with the reviewed text and resets or retries only selected failed tasks", async () => {
	const root = await mkdtemp(join(tmpdir(), "batch-recovery-"));
	vi.useFakeTimers({ toFake: ["setTimeout", "clearTimeout"] });
	try {
		config = { workspacePath: root, projects: [], archivedProjects: [] };
		const folders = ["draft", "translation", "archive"].map((name) => join(root, name));
		for (const folder of folders) await mkdir(folder);
		const prompts: Array<[string, string]> = [];
		const runtime = {
			createSession: async () => ({ sessionId: "retry-session" }),
			getSessionPath: () => undefined,
			renameSessionById: async () => {},
			getMessages: () => [{ role: "assistant", stopReason: "stop" }],
			prompt: async (id: string, request: { text: string }) => {
				prompts.push([id, request.text]);
			},
		} as unknown as RuntimeHost;
		const service = new BatchTaskService(() => runtime);
		const batch = createRemoteBatchTasks(service);
		const project = await service.createProject({
			name: "Reports",
			prompt: "Write",
			folders,
			concurrency: 1,
			executionMode: "sandbox",
		});
		const [paused, retry, reset] = project.tasks;
		if (!paused || !retry || !reset) throw new Error("Missing batch tasks");
		const revision = { projectId: project.id, updatedAt: project.updatedAt };
		for (const task of project.tasks) {
			await writeFile(join(task.cwd, "draft.md"), task.name);
			await saveTaskState(project.id, task.id, {
				taskId: task.id,
				status: task === paused ? "paused" : "failed",
				sessionId: "kept",
				lastModified: 1,
			});
		}
		await expect(
			batch.recover?.({ ...revision, action: "retry", taskIds: [paused.id, retry.id] }),
		).rejects.toMatchObject({ code: "busy" });
		await expect(batch.recover?.({ ...revision, action: "reset", taskIds: [reset.id] })).resolves.toEqual({
			affectedTaskIds: [reset.id],
		});
		expect((await service.getProject(project.id)).tasks.map(({ status }) => status)).toEqual([
			"paused",
			"failed",
			"pending",
		]);
		await expect(readFile(join(reset.cwd, "draft.md"))).rejects.toMatchObject({ code: "ENOENT" });
		await expect(
			batch.recover?.({ ...revision, action: "resume", taskId: paused.id, text: "Include methods" }),
		).resolves.toEqual({ affectedTaskIds: [paused.id] });
		await expect(batch.recover?.({ ...revision, action: "retry", taskIds: [retry.id] })).resolves.toEqual({
			affectedTaskIds: [retry.id],
		});
		await vi.waitFor(async () => {
			expect((await service.getProject(project.id)).tasks.map(({ status }) => status)).toEqual([
				"completed",
				"completed",
				"pending",
			]);
			expect(getBatchTaskExecutorState().activeTasks).toEqual([]);
		});
		expect(prompts).toEqual([
			["kept", "Include methods"],
			["retry-session", "Write"],
		]);
		expect(await readFile(join(paused.cwd, "draft.md"), "utf8")).toBe(paused.name);
		await expect(readFile(join(retry.cwd, "draft.md"))).rejects.toMatchObject({ code: "ENOENT" });
	} finally {
		await vi.runOnlyPendingTimersAsync();
		vi.useRealTimers();
		await rm(root, { recursive: true, force: true });
	}
});

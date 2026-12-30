import { mkdir, mkdtemp, rm } from "node:fs/promises";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { expect, it, vi } from "vitest";
import { BatchTaskService } from "../batch-tasks/batch-task-service.js";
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
vi.mock("../logger.js", () => ({ getAppLogger: () => ({ info: vi.fn(), warn: vi.fn(), error: vi.fn() }) }));
vi.mock("../app-monitor/app-monitor-service.js", () => ({ recordBatchProjectCreated: vi.fn() }));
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

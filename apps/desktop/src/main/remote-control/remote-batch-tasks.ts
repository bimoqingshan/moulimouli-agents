import type {
	RemoteBatchConfiguration,
	RemoteBatchRevision,
	RemoteModelOption,
	RemoteSkillOption,
} from "@astravia/remote-control";
import type { BatchTaskService } from "../batch-tasks/batch-task-service.js";
import { type BatchProject, DEFAULT_BATCH_TIMEOUT_MINUTES } from "../batch-tasks/batch-task-storage.js";
import type { RemoteMirrorBatchTasks } from "./desktop-remote-mirror.js";
import { RemoteOperationError } from "./remote-error-mapping.js";
import { keyForPath } from "./remote-transcript.js";

interface BatchCatalog {
	models(): readonly RemoteModelOption[];
	listSkills(): Promise<readonly RemoteSkillOption[]>;
}

function changed(): never {
	throw new RemoteOperationError("busy", "Refresh the batch project before continuing");
}

function projectError(error: unknown): never {
	if (error && typeof error === "object" && "code" in error && error.code === "BATCH_PROJECT_CHANGED") changed();
	throw error;
}

export function createRemoteBatchTasks(
	batchTaskService: BatchTaskService,
	catalog?: BatchCatalog,
): RemoteMirrorBatchTasks {
	async function registered({ projectId, updatedAt }: RemoteBatchRevision) {
		const project = (await batchTaskService.listProjects()).find((entry) => entry.id === projectId);
		if (!project) throw new RemoteOperationError("not_found", "Batch project is unavailable");
		if (project.updatedAt !== updatedAt) changed();
		return project;
	}

	async function choices() {
		if (!catalog) throw new RemoteOperationError("not_found", "Batch configuration is unavailable");
		const models = catalog.models().map(({ key, name }) => ({ key, name }));
		const skills = (await catalog.listSkills())
			.filter((s) => s.enabled !== false)
			.map(({ name, alias }) => ({ name, alias }));
		return { models, skills };
	}

	async function resolveConfiguration(input: RemoteBatchConfiguration, original?: BatchProject) {
		const { models, skills } = await choices();
		if (
			input.modelKey &&
			input.modelKey !== original?.modelKey &&
			!models.some(({ key }) => key === input.modelKey)
		) {
			throw new RemoteOperationError("not_found", "Selected model is unavailable");
		}
		const selected = input.skills.map((name) => {
			const skill = skills.find((s) => s.name === name) ?? original?.skills?.find((s) => s.name === name);
			if (!skill) throw new RemoteOperationError("not_found", "Selected skill is unavailable");
			return { ...skill, type: "skill" as const };
		});
		return { ...input, skills: selected, artifactPatterns: [...input.artifactPatterns] };
	}

	return {
		options: async (revision, knownFolders) => {
			const current = revision ? await registered(revision) : undefined;
			return {
				...(await choices()),
				sources: current?.tasks.map((task) => task.sourcePath).filter((path) => knownFolders.has(path)) ?? [],
				configuration: {
					modelKey: current?.modelKey,
					skills: current?.skills?.map((skill) => skill.name) ?? [],
					timeoutMinutes: current?.timeoutMinutes ?? DEFAULT_BATCH_TIMEOUT_MINUTES,
					notifyEnabled: current?.notifyEnabled ?? false,
					artifactPatterns: current?.artifactPatterns ?? [],
				},
			};
		},
		updateProject: async (input) => {
			const current = await registered(input);
			if (input.folders.some((folder) => current.tasks.some((task) => task.sourcePath === folder))) changed();
			const settings = await resolveConfiguration(input.configuration, current);
			try {
				const updated = await batchTaskService.updateProject(
					input.projectId,
					{
						...settings,
						modelKey: settings.modelKey ?? null,
						newFolders: [...input.folders],
						prompt: input.prompt,
						executionMode: input.executionMode,
						concurrency: input.concurrency,
					},
					input.updatedAt,
				);
				return { projectId: updated.id, updatedAt: updated.updatedAt };
			} catch (error) {
				projectError(error);
			}
		},
		recover: async (input) => {
			const current = await registered(input);
			if (input.action === "resume") {
				if (!current.tasks.some((task) => task.id === input.taskId && task.status === "paused")) changed();
				const { affectedTaskIds } = await batchTaskService
					.resumeTask(current.id, input.taskId, input.text, input.updatedAt)
					.catch(projectError);
				return { affectedTaskIds };
			}
			const failed = new Set(current.tasks.filter((task) => task.status === "failed").map((task) => task.id));
			if (input.taskIds.some((id) => !failed.has(id))) changed();
			const { affectedTaskIds } = await batchTaskService
				.resetFailedTasks(current.id, [...input.taskIds], input.action === "retry", input.updatedAt)
				.catch(projectError);
			return { affectedTaskIds };
		},
		createProject: async ({ configuration, ...input }) => {
			const settings = configuration ? await resolveConfiguration(configuration) : {};
			try {
				const project = await batchTaskService.createProject({
					...input,
					...settings,
					folders: [...input.folders],
				});
				return { projectId: project.id };
			} catch (error) {
				if (error && typeof error === "object" && "code" in error && error.code === "BATCH_PROJECT_ALREADY_EXISTS")
					return { nameTaken: true };
				throw new RemoteOperationError("invalid_frame", "Could not create the batch project");
			}
		},
		listProjects: async () => {
			const projects = await batchTaskService.listProjects();
			return projects.map((p) => {
				let completed = 0;
				let running = 0;
				let failed = 0;
				let pending = 0;
				let paused = 0;
				for (const t of p.tasks) {
					if (t.status === "completed") completed += 1;
					else if (t.status === "running") running += 1;
					else if (t.status === "failed") failed += 1;
					else if (t.status === "paused") paused += 1;
					else pending += 1;
				}
				return {
					id: p.id,
					name: p.name,
					prompt: p.prompt,
					concurrency: p.concurrency,
					executionMode: p.executionMode,
					total: p.tasks.length,
					completed,
					running,
					failed,
					pending,
					paused,
					updatedAt: p.updatedAt,
					tasks: p.tasks.map((t) => ({
						id: t.id,
						name: t.name,
						status: t.status,
						...(t.error ? { error: t.error } : {}),
						...(t.sessionPath ? { sessionId: keyForPath(t.sessionPath) } : {}),
						updatedAt: t.updatedAt,
					})),
				};
			});
		},
		runAction: async (action, projectId, taskId) => {
			switch (action) {
				case "start_project":
					await batchTaskService.startProject(projectId);
					return;
				case "stop_project":
					await batchTaskService.stopProject(projectId);
					return;
				case "reset_project":
					await batchTaskService.resetProject(projectId);
					return;
				case "run_task":
					if (taskId) await batchTaskService.runTask(projectId, taskId);
					return;
				case "retry_task":
					if (taskId) await batchTaskService.retryTask(projectId, taskId);
					return;
				case "stop_task":
					if (taskId) await batchTaskService.stopTask(projectId, taskId);
					return;
				case "resume_task":
					if (taskId) await batchTaskService.resumeTask(projectId, taskId);
					return;
				case "delete_task":
					if (taskId) await batchTaskService.deleteTask(projectId, taskId);
					return;
				case "delete_project":
					await batchTaskService.deleteProject(projectId);
					return;
			}
		},
	};
}

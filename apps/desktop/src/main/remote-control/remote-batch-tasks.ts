import type { BatchTaskService } from "../batch-tasks/batch-task-service.js";
import type { RemoteMirrorBatchTasks } from "./desktop-remote-mirror.js";
import { RemoteOperationError } from "./remote-error-mapping.js";
import { keyForPath } from "./remote-transcript.js";

export function createRemoteBatchTasks(batchTaskService: BatchTaskService): RemoteMirrorBatchTasks {
	return {
		createProject: async (input) => {
			try {
				const project = await batchTaskService.createProject({ ...input, folders: [...input.folders] });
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

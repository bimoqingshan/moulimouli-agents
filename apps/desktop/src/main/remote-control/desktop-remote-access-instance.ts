import { realpath } from "node:fs/promises";
import { homedir } from "node:os";
import path, { basename } from "node:path";
import { getUserMemoryPath } from "@astravia/coding-agent/config";
import type { RemoteAutomationCreateRequest, RemoteAutomationTask } from "@astravia/remote-control";
import type { AutomationSchedule, ScheduledTask } from "../../shared/automation.js";
import { getAppMonitorSnapshot } from "../app-monitor/app-monitor-service.js";
import { DEFAULT_CONVERSATION_CWD, readDesktopConfig, updateDesktopConfig } from "../config/desktop-config-store.js";
import { onConversationListChanged } from "../conversations/conversation-list-events.js";
import { getDesktopConversationService } from "../conversations/desktop-conversation-service.js";
import { createDesktopSessionCommands } from "../conversations/desktop-session-commands.js";
import { listSessionArchives, onSessionArchivesChanged } from "../conversations/session-archives-store.js";
import { isConversationCwd } from "../conversations/session-paths.js";
import { listSessionPins, onSessionPinsChanged, pinSession } from "../conversations/session-pins-store.js";
import { getDesktopUserQuestionBroker } from "../conversations/user-question-broker.js";
import { getDesktopCredentialVault } from "../credentials/desktop-credential-vault.js";
import { openPreviewSource, readFilesystemDirectory } from "../filesystem/filesystem-service.js";
import { mainT } from "../i18n/index.js";
import {
	readMemoryFiles,
	resolveMemoryFilePaths,
	resolveMemoryScopePath,
	writeMemoryFile,
} from "../memory/memory-files.js";
import { forgetMessageAnnotations } from "../message-annotations/host.js";
import { notify } from "../notifications/index.js";
import { getDesktopProjectService } from "../projects/project-service-instance.js";
import { getSharedRuntime } from "../runtime.js";
import { nextFireTime } from "../scheduler/cron.js";
import type { SchedulerService } from "../scheduler/scheduler-service.js";
import { notifyAutomationSessionsDeleted } from "../scheduler/session-deletion.js";
import { getRunningTaskIds } from "../scheduler/task-executor.js";
import { getDesktopSkillService } from "../skills/skill-service.js";
import { getSpaceStore, onSpaceStoreChanged } from "../spaces/space-store-instance.js";
import { sessionWorktreeLabel } from "../worktrees/session-worktree-label.js";
import { onWorktreesChanged } from "../worktrees/worktree-git.js";
import { desktopDeviceId, desktopDisplayName, desktopHardware, formatOsLabel } from "./desktop-host-info.js";
import type { DesktopRemoteDesktopController } from "./desktop-remote-access-manager.js";
import { DesktopRemoteAccessManager } from "./desktop-remote-access-manager.js";
import { DesktopRemoteMirror } from "./desktop-remote-mirror.js";
import { readMacCursor } from "./mac-cursor.js";
import type { RemoteActionHost } from "./remote-actions.js";
import { RemoteDeviceStore } from "./remote-device-store.js";
import { RemoteOperationError } from "./remote-error-mapping.js";
import { RemoteFiles } from "./remote-files.js";
import { scaleImageForPhone } from "./remote-image-scale.js";
import type { RemotePluginViewsHost } from "./remote-plugin-views.js";
import { desktopScreenPermissions } from "./remote-screen-permissions.js";
import { toRemoteSkillOptions } from "./remote-skills.js";
import { saveRemoteUpload } from "./remote-upload-store.js";

let manager: DesktopRemoteAccessManager | undefined;

function pad2(value: number): string {
	return String(Math.max(0, Math.min(59, Math.floor(value)))).padStart(2, "0");
}

function summarizeSchedule(schedule: AutomationSchedule): string {
	switch (schedule.kind) {
		case "once":
			return new Date(schedule.at).toLocaleString();
		case "hourly":
			return `Hourly :${pad2(schedule.minute)}`;
		case "daily":
			return `Daily ${pad2(schedule.hour)}:${pad2(schedule.minute)}`;
		case "weekly":
			return `Weekly (${schedule.weekdays.join(",")}) ${pad2(schedule.hour)}:${pad2(schedule.minute)}`;
		case "monthly":
			return `Monthly (${schedule.days.join(",")}) ${pad2(schedule.hour)}:${pad2(schedule.minute)}`;
		case "interval":
			return `Every ${schedule.everyMinutes} min`;
		case "custom":
			return schedule.cron;
	}
}

function toRemoteSchedule(input: RemoteAutomationCreateRequest): AutomationSchedule {
	const hour = Math.max(0, Math.min(23, Math.floor(input.hour ?? 9)));
	const minute = Math.max(0, Math.min(59, Math.floor(input.minute ?? 0)));
	switch (input.scheduleKind) {
		case "daily":
			return { kind: "daily", hour, minute };
		case "weekly": {
			const weekdays = (input.weekdays ?? [1]).filter((d) => Number.isInteger(d) && d >= 0 && d <= 6);
			return { kind: "weekly", weekdays: weekdays.length > 0 ? weekdays : [1], hour, minute };
		}
		case "interval": {
			const everyMinutes = Math.max(1, Math.min(7 * 24 * 60, Math.floor(input.everyMinutes ?? 60)));
			return { kind: "interval", everyMinutes, startAt: Date.now() };
		}
		case "once": {
			const at = typeof input.at === "number" && input.at > Date.now() ? input.at : Date.now() + 3600_000;
			return { kind: "once", at };
		}
	}
}

function toRemoteAutomationTask(task: ScheduledTask, runningIds: ReadonlySet<string>): RemoteAutomationTask {
	const projectCwd = task.runTarget.projectCwd;
	const projectName = isConversationCwd(projectCwd)
		? mainT("remote.conversationProject")
		: basename(projectCwd) || projectCwd;
	const next = task.enabled ? nextFireTime(task.schedule, Date.now()) : null;
	return {
		id: task.id,
		name: task.name,
		prompt: task.prompt,
		enabled: task.enabled,
		scheduleKind: task.schedule.kind,
		scheduleSummary: summarizeSchedule(task.schedule),
		projectCwd,
		projectName,
		running: runningIds.has(task.id),
		...(task.lastRunAt != null ? { lastRunAt: task.lastRunAt } : {}),
		...(task.lastRunStatus != null ? { lastStatus: task.lastRunStatus } : {}),
		...(next != null ? { nextRunAt: next } : {}),
		...(task.suspendedReason ? { suspendedReason: task.suspendedReason } : {}),
	};
}

function mapSchedulerError(error: unknown): never {
	if (error instanceof RemoteOperationError) throw error;
	const message = error instanceof Error ? error.message : String(error);
	const code =
		error && typeof error === "object" && "code" in error && typeof error.code === "string" ? error.code : "";
	if (code === "SCHEDULER_TASK_NOT_FOUND") throw new RemoteOperationError("not_found", message);
	if (code === "SCHEDULER_TASK_RUNNING") throw new RemoteOperationError("busy", message, true);
	if (code.startsWith("SCHEDULER_")) throw new RemoteOperationError("invalid_frame", message);
	throw new RemoteOperationError("internal_error", message);
}

/**
 * Wires the remote access manager to the real desktop services. Constructing
 * it is cheap and side-effect free; `restore()` decides whether anything
 * actually starts based on whether phones are paired.
 */
export function getDesktopRemoteAccessManager(
	defaultRelayBaseUrl?: string,
	remoteDesktop?: DesktopRemoteDesktopController,
	actions?: RemoteActionHost,
	legacyRelayBaseUrls?: readonly string[],
	pluginViews?: RemotePluginViewsHost,
	schedulerService?: SchedulerService,
): DesktopRemoteAccessManager {
	manager ??= new DesktopRemoteAccessManager({
		store: new RemoteDeviceStore({
			readConfig: readDesktopConfig,
			updateConfig: updateDesktopConfig,
			vault: getDesktopCredentialVault(),
			defaultRelayBaseUrl,
		}),
		legacyRelayBaseUrls,
		deviceId: desktopDeviceId(),
		deviceName: desktopDisplayName(),
		osLabel: formatOsLabel(),
		remoteDesktop,
		screenPermissions: desktopScreenPermissions,
		readCursor: process.platform === "darwin" ? readMacCursor : undefined,
		runningSessionCount: () => getSharedRuntime().getRunningSessionPaths().length,
		notifications: {
			deviceConnected: ({ name }) => void notify({ type: "remote-device-connected", deviceName: name }),
			pairingRequested: ({ deviceName, code }) => void notify({ type: "remote-pairing-request", deviceName, code }),
			screenPermissionMissing: ({ deviceName, screen, input }) =>
				void notify({ type: "remote-screen-permission", deviceName, screen, input }),
		},
		createMirror: (emit, deviceStatus, emitTo) =>
			new DesktopRemoteMirror({
				runtime: getSharedRuntime(),
				conversations: getDesktopConversationService(),
				questions: getDesktopUserQuestionBroker(),
				listProjects: async () => {
					const snapshot = await getDesktopProjectService().list();
					return snapshot.projects.map((project) => ({
						cwd: project.path,
						name: project.name?.trim() || basename(project.path) || project.path,
					}));
				},
				listSkills: async (cwd) =>
					toRemoteSkillOptions(
						await getDesktopSkillService().list(cwd),
						getAppMonitorSnapshot().inputPromptRefs.byRef,
					),
				conversationCwd: DEFAULT_CONVERSATION_CWD,
				conversationLabel: mainT("remote.conversationProject"),
				isConversationCwd,
				emit,
				emitTo,
				deviceStatus,
				saveUpload: saveRemoteUpload,
				files: new RemoteFiles({
					fs: {
						readDirectory: readFilesystemDirectory,
						openSource: openPreviewSource,
						realpath: (target) => realpath(target).catch(() => target),
						scaleImage: scaleImageForPhone,
					},
					home: homedir(),
					path,
				}),
				sessionCommands: createDesktopSessionCommands({
					runtime: getSharedRuntime(),
					onSessionsDeleted: notifyAutomationSessionsDeleted,
					forgetAnnotations: forgetMessageAnnotations,
				}),
				pins: {
					list: () => listSessionPins(),
					set: (path, pinned) => void pinSession({ path, pinned }),
					onChanged: (listener) => onSessionPinsChanged(() => listener()),
				},
				archives: {
					list: () => listSessionArchives(),
					onChanged: (listener) => onSessionArchivesChanged(() => listener()),
				},
				onCatalogChanged: (listener) => onConversationListChanged(() => listener()),
				worktrees: {
					label: sessionWorktreeLabel,
					onChanged: (listener) => onWorktreesChanged(listener),
				},
				spaces: {
					read: async () => (await getSpaceStore().read()).data,
					assignConversation: async (sessionPath, spaceId) => {
						await getSpaceStore().update((data) => ({
							...data,
							conversations: { ...data.conversations, [sessionPath]: spaceId },
						}));
					},
					onChanged: onSpaceStoreChanged,
				},
				hardware: desktopHardware,
				actions,
				pluginViews,
				automations: schedulerService
					? {
							list: async () => {
								const runningIds = new Set(getRunningTaskIds());
								const tasks = await schedulerService.listTasks();
								return tasks.map((task) => toRemoteAutomationTask(task, runningIds));
							},
							toggle: async (id, enabled) => {
								try {
									const updated = await schedulerService.setEnabled(id, enabled);
									return toRemoteAutomationTask(updated, new Set(getRunningTaskIds()));
								} catch (error) {
									mapSchedulerError(error);
								}
							},
							runNow: async (id) => {
								try {
									await schedulerService.runNow(id);
								} catch (error) {
									mapSchedulerError(error);
								}
							},
							create: async (input) => {
								try {
									const projectCwd = input.projectCwd || DEFAULT_CONVERSATION_CWD;
									const created = await schedulerService.createTask({
										name: input.name,
										prompt: input.prompt,
										schedule: toRemoteSchedule(input),
										runTarget: { mode: "new-session", projectCwd },
										enabled: input.enabled ?? true,
									});
									return toRemoteAutomationTask(created, new Set(getRunningTaskIds()));
								} catch (error) {
									mapSchedulerError(error);
								}
							},
							delete: async (id) => {
								try {
									await schedulerService.deleteTask(id);
								} catch (error) {
									mapSchedulerError(error);
								}
							},
						}
					: undefined,
				memory: {
					read: async (cwd) => {
						const snapshot = readMemoryFiles(resolveMemoryFilePaths(getUserMemoryPath(), cwd ?? ""));
						return {
							user: { content: snapshot.user.content, exists: snapshot.user.exists, label: "MEMORY.md" },
							...(snapshot.project
								? {
										project: {
											content: snapshot.project.content,
											exists: snapshot.project.exists,
											label: cwd ? basename(cwd) : undefined,
										},
									}
								: {}),
						};
					},
					write: async (scope, content, cwd) => {
						const paths = resolveMemoryFilePaths(getUserMemoryPath(), scope === "project" ? (cwd ?? "") : "");
						writeMemoryFile(resolveMemoryScopePath(paths, scope), content);
					},
				},
			}),
	});
	return manager;
}

export async function shutdownDesktopRemoteAccess(): Promise<void> {
	const current = manager;
	manager = undefined;
	await current?.shutdown();
}

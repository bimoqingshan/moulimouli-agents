import { randomUUID } from "node:crypto";
import { mkdtemp, realpath, rm, writeFile } from "node:fs/promises";
import { homedir, tmpdir } from "node:os";
import path, { basename, join, relative } from "node:path";
import { parseSendTeamMessageInput } from "@astravia/agent-team";
import { getUserMemoryPath } from "@astravia/coding-agent/config";
import type { RemoteTeamMessageMention, RemoteTeamSessionSnapshot } from "@astravia/remote-control";
import * as knowledgePkg from "@astravia/runtime-knowledge";
import { dialog, shell } from "electron";
import { getOrCreateSharedModelRuntime } from "../agent-runtime/host-services.js";
import { agentTeamStore } from "../agent-teams/agent-team-store.js";
import { agentTeamSessionService } from "../agent-teams/team-session-service.js";
import { resolveTeamSessionWorkspace } from "../agent-teams/team-workspace.js";
import type { ActionApprovalBroker } from "../app-actions/approval-broker.js";
import { getAppMonitorSnapshot } from "../app-monitor/app-monitor-service.js";
import type { BatchTaskService } from "../batch-tasks/batch-task-service.js";
import {
	DEFAULT_CONVERSATION_CWD,
	KB_PROCESSING_CWD,
	readDesktopConfig,
	updateDesktopConfig,
} from "../config/desktop-config-store.js";
import { onConversationListChanged } from "../conversations/conversation-list-events.js";
import { getDesktopConversationService } from "../conversations/desktop-conversation-service.js";
import { DesktopGoalController } from "../conversations/desktop-goal-controller.js";
import { createDesktopSessionCommands } from "../conversations/desktop-session-commands.js";
import { runDesktopSessionSearch } from "../conversations/desktop-session-search.js";
import { getDesktopMcpElicitationBroker } from "../conversations/mcp-elicitation-broker.js";
import { getDesktopPlanReviewBroker } from "../conversations/plan-review-broker.js";
import { getDesktopSandboxAuthorizationBroker } from "../conversations/sandbox-authorization-broker.js";
import {
	archiveSession,
	listSessionArchives,
	onSessionArchivesChanged,
} from "../conversations/session-archives-store.js";
import { isConversationCwd } from "../conversations/session-paths.js";
import { listSessionPins, onSessionPinsChanged, pinSession } from "../conversations/session-pins-store.js";
import { getDesktopUserQuestionBroker } from "../conversations/user-question-broker.js";
import { getDesktopCredentialVault } from "../credentials/desktop-credential-vault.js";
import {
	assertFilesystemRealPathWithinProject,
	openPreviewSource,
	readFilesystemDirectory,
} from "../filesystem/filesystem-service.js";
import { mainT } from "../i18n/index.js";
import { getKnowledgeRoot } from "../knowledge/knowledge-layout.js";
import { getKnowledgeService } from "../knowledge/knowledge-service.js";
import {
	readMemoryFiles,
	resolveMemoryFilePaths,
	resolveMemoryScopePath,
	writeMemoryFile,
} from "../memory/memory-files.js";
import { forgetMessageAnnotations } from "../message-annotations/host.js";
import { probeModelProvider } from "../models/probe.js";
import { notify } from "../notifications/index.js";
import { cancelClone, cloneProject } from "../projects/project-clone.js";
import { getDesktopProjectService } from "../projects/project-service-instance.js";
import { chooseExportPath, chooseImportPath } from "../projects/project-transfer-dialogs.js";
import { getSharedRuntime } from "../runtime.js";
import { getRuntimeManager } from "../runtimes/manager.js";
import type { SchedulerService } from "../scheduler/scheduler-service.js";
import { notifyAutomationSessionsDeleted } from "../scheduler/session-deletion.js";
import { getRunningTask } from "../scheduler/task-executor.js";
import { installSkillFromMarketSlug } from "../skills/skill-market-install.js";
import { getDesktopSkillService } from "../skills/skill-service.js";
import { getSpaceStore, onSpaceStoreChanged } from "../spaces/space-store-instance.js";
import { TerminalService } from "../terminal/terminal-service.js";
import { getWebhookManager } from "../webhook/index.js";
import { sessionWorktreeLabel } from "../worktrees/session-worktree-label.js";
import { onWorktreesChanged } from "../worktrees/worktree-git.js";
import { desktopDeviceId, desktopDisplayName, desktopHardware, formatOsLabel } from "./desktop-host-info.js";
import type { DesktopRemoteDesktopController } from "./desktop-remote-access-manager.js";
import { DesktopRemoteAccessManager } from "./desktop-remote-access-manager.js";
import { DesktopRemoteMirror, type RemoteSettingsHandlers } from "./desktop-remote-mirror.js";
import { readMacCursor } from "./mac-cursor.js";
import type { RemoteActionHost } from "./remote-actions.js";
import { RemoteApprovalInbox } from "./remote-approvals.js";
import { remoteAutomationNotifications } from "./remote-automation-notifications.js";
import { createRemoteAutomations } from "./remote-automations.js";
import { createRemoteBatchTasks } from "./remote-batch-tasks.js";
import { conversationHtml } from "./remote-conversation-html.js";
import { RemoteDeviceStore } from "./remote-device-store.js";
import { RemoteOperationError } from "./remote-error-mapping.js";
import { RemoteFileEditor } from "./remote-file-editor.js";
import { RemoteFileManagement } from "./remote-file-management.js";
import { remoteFileReferences } from "./remote-file-references.js";
import { RemoteFiles, remoteMimeType } from "./remote-files.js";
import { readRemoteGitDiff, readRemoteGitStatus } from "./remote-git-review.js";
import { scaleImageForPhone } from "./remote-image-scale.js";
import { RemoteKnowledgeDirectory } from "./remote-knowledge-batch.js";
import { readKnowledgeContent } from "./remote-knowledge-read.js";
import { readProcessingRecord } from "./remote-knowledge-records.js";
import { remoteKnowledgeSettings } from "./remote-knowledge-settings.js";
import { remoteModelOptions } from "./remote-models.js";
import type { RemotePluginViewsHost } from "./remote-plugin-views.js";
import { RemoteProjectManagement } from "./remote-project-management.js";
import { desktopPush } from "./remote-push.js";
import { RemoteQueueDrafts } from "./remote-queue-drafts.js";
import { desktopScreenPermissions } from "./remote-screen-permissions.js";
import { createRemoteSessionSearch } from "./remote-session-search.js";
import { RemoteSessionTagStore } from "./remote-session-tags.js";
import { RemoteSessionTerminals } from "./remote-session-terminals.js";
import {
	confirmAutomationNotifications,
	confirmKnowledgeSettings,
	confirmSessionTerminal,
} from "./remote-settings-dialog.js";
import { toRemoteSkillOptions } from "./remote-skills.js";
import { createRemoteSsh } from "./remote-ssh-host.js";
import {
	manageRemoteTeam,
	sessionAgentCatalog,
	teamMemberCatalog,
	updateRemoteTeamMembers,
} from "./remote-team-members.js";
import { textOf } from "./remote-transcript.js";
import { saveRemoteUpload } from "./remote-upload-store.js";

let manager: DesktopRemoteAccessManager | undefined;

/**
 * Wires the remote access manager to the real desktop services. Constructing
 * it is cheap and side-effect free; `restore()` decides whether anything
 * actually starts based on whether phones are paired.
 */
export function getDesktopRemoteAccessManager(
	defaultRelayBaseUrl?: string,
	remoteDesktop?: DesktopRemoteDesktopController,
	actions?: RemoteActionHost & { approvals?: ActionApprovalBroker },
	legacyRelayBaseUrls?: readonly string[],
	pluginViews?: RemotePluginViewsHost,
	schedulerService?: SchedulerService,
	batchTaskService?: BatchTaskService,
	integrations?: RemoteSettingsHandlers["desktop.integrations"],
): DesktopRemoteAccessManager {
	if (manager) return manager;
	const approvalInbox =
		actions?.approvals &&
		new RemoteApprovalInbox(
			getDesktopSandboxAuthorizationBroker(),
			getDesktopMcpElicitationBroker(),
			actions.approvals,
		);
	const knowledgeDirectory = new RemoteKnowledgeDirectory(
		() => knowledgePkg.rawsDir(getKnowledgeRoot()),
		getKnowledgeService,
	);
	const sessionAgents = async () => sessionAgentCatalog(await agentTeamStore.read());
	const textModels = () =>
		remoteModelOptions(
			getOrCreateSharedModelRuntime()
				.getAvailable()
				.filter((model) => model.input.includes("text")),
		);
	const listSkills = async (cwd?: string) => {
		const skillService = getDesktopSkillService();
		return toRemoteSkillOptions(
			await skillService.list(cwd),
			getAppMonitorSnapshot().inputPromptRefs.byRef,
			skillService.getManifest(),
		);
	};
	const queueDrafts = new RemoteQueueDrafts();
	const projectManagement = new RemoteProjectManagement({
		projects: getDesktopProjectService(),
		gitAvailable: () => !getRuntimeManager().shouldBlockGitCommand(),
		clone: cloneProject,
		cancelClone,
		choose: async () => {
			const title = mainT("remote.openFolder");
			const pick = await dialog.showOpenDialog({ title, message: title, properties: ["openDirectory"] });
			return pick.canceled ? undefined : pick.filePaths[0];
		},
		chooseImport: () => chooseImportPath(mainT("remote.importProject")),
		chooseExport: (source) => chooseExportPath(source, mainT("remote.exportProject", { source })),
		confirmPullRequest: async (repo, number, cwd, signal) => {
			const reply = await dialog.showMessageBox({
				type: "warning",
				message: mainT("remote.prTitle", { repo, number: String(number) }),
				detail: mainT("remote.prDetail", { cwd }),
				buttons: [mainT("remote.declineClone"), mainT("remote.allowPullRequest")],
				defaultId: 0,
				cancelId: 0,
				signal,
			});
			return reply.response === 1;
		},
		confirmClone: async (url, target, signal) => {
			const result = await dialog.showMessageBox({
				type: "warning",
				message: mainT("remote.cloneTitle"),
				detail: mainT("remote.cloneDetail", { url, target }),
				buttons: [mainT("remote.declineClone"), mainT("remote.confirmClone")],
				cancelId: 0,
				defaultId: 0,
				signal,
			});
			return result.response === 1;
		},
	});
	manager = new DesktopRemoteAccessManager({
		approvalInbox,
		push: desktopPush(getSharedRuntime, getDesktopUserQuestionBroker(), getDesktopPlanReviewBroker()),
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
		createMirror: (emit, deviceStatus, emitTo, phoneName) =>
			new DesktopRemoteMirror({
				queueDrafts,
				terminals: new RemoteSessionTerminals(new TerminalService(), (id, cwd, signal) =>
					confirmSessionTerminal(phoneName(id), cwd, signal),
				),
				settings: {
					"desktop.ssh": createRemoteSsh(),
					"desktop.integrations": integrations,
					"knowledge.settings": remoteKnowledgeSettings({
						service: getKnowledgeService,
						models: textModels,
						probe: probeModelProvider,
						confirm: confirmKnowledgeSettings,
					}),
					"automation.notifications":
						schedulerService &&
						remoteAutomationNotifications({
							scheduler: schedulerService,
							endpoints: () => getWebhookManager().list(),
							confirm: confirmAutomationNotifications,
						}),
				},
				exportHtml: (history) =>
					conversationHtml(history, {
						user: mainT("remote.htmlUser"),
						assistant: mainT("remote.htmlAssistant"),
						image: mainT("remote.htmlImage"),
					}),
				projectManagement,
				runtime: getSharedRuntime(),
				conversations: getDesktopConversationService(),
				searchSessions: createRemoteSessionSearch(runDesktopSessionSearch),
				sessionTags: new RemoteSessionTagStore(),
				questions: getDesktopUserQuestionBroker(),
				listProjects: async () => {
					const snapshot = await getDesktopProjectService().list();
					return snapshot.projects.map((project) => ({
						cwd: project.path,
						name: project.name?.trim() || basename(project.path) || project.path,
					}));
				},
				listSkills,
				conversationCwd: DEFAULT_CONVERSATION_CWD,
				conversationLabel: mainT("remote.conversationProject"),
				isConversationCwd,
				emit,
				emitTo,
				deviceStatus,
				saveUpload: saveRemoteUpload,
				goals: new DesktopGoalController(getSharedRuntime()),
				fileReferences: remoteFileReferences,
				fileManagement: new RemoteFileManagement((target) => shell.trashItem(target)),
				fileEditor: new RemoteFileEditor(assertFilesystemRealPathWithinProject),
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
					set: (sessionPath, archived, title) => void archiveSession({ path: sessionPath, archived, title }),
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
					removeConversation: async (sessionPath) => {
						await getSpaceStore().update((data) => {
							const conversations = { ...data.conversations };
							delete conversations[sessionPath];
							return { ...data, conversations };
						});
					},
					create: async (name, icon) => {
						const space = {
							id: randomUUID(),
							name,
							icon: icon ?? { kind: "emoji" as const, value: "📁" },
						};
						await getSpaceStore().update((data) => ({
							...data,
							spaces: [...data.spaces, space],
						}));
						return space;
					},
					rename: async (id, name) => {
						await getSpaceStore().update((data) => ({
							...data,
							spaces: data.spaces.map((s) => (s.id === id ? { ...s, name } : s)),
						}));
					},
					delete: async (id) => {
						await getSpaceStore().update((data) => {
							const projects = Object.fromEntries(Object.entries(data.projects).filter(([, sid]) => sid !== id));
							const conversations = Object.fromEntries(
								Object.entries(data.conversations).filter(([, sid]) => sid !== id),
							);
							return {
								...data,
								spaces: data.spaces.filter((s) => s.id !== id),
								projects,
								conversations,
							};
						});
					},
					onChanged: onSpaceStoreChanged,
				},
				hardware: desktopHardware,
				actions,
				approvalInbox,
				pluginViews,
				automations: schedulerService
					? createRemoteAutomations(schedulerService, {
							agents: sessionAgents,
							models: textModels,
							getRunningTask,
							isConversationCwd,
							conversationName: () => mainT("remote.conversationProject"),
						})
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
				uninstallSkill: async (name) => {
					await getDesktopSkillService().uninstall(name);
				},
				toggleSkill: async (name) => {
					const res = getDesktopSkillService().toggle(name);
					return { enabled: res.enabled };
				},
				installSkill: async (slug) => {
					await installSkillFromMarketSlug("skill", slug);
				},
				planReviews: getDesktopPlanReviewBroker(),
				gitStatus: readRemoteGitStatus,
				gitDiff: readRemoteGitDiff,
				knowledge: {
					records: async (id) => {
						const sessions = await getDesktopConversationService().listSessions(KB_PROCESSING_CWD);
						const archives = listSessionArchives();
						return readProcessingRecord(
							sessions.filter((row) => !archives.has(row.path)),
							async (path) => (await getSharedRuntime().readSessionHistoryFromFileAsync(path)).history,
							id,
						);
					},
					list: async () => {
						const svc = getKnowledgeService();
						const bases = await svc.listBases();
						const statuses = await svc.listFileStatuses();
						return {
							processing: svc.isProcessing(),
							bases: bases.map((b) => ({
								id: b.id,
								name: b.isDefault ? mainT("knowledgeBase.defaultName") : b.name,
								isDefault: b.isDefault,
								updatedAt: b.updatedAt,
								fileCount: Object.keys(statuses).filter((key) => key.startsWith(`${b.id}/`)).length,
							})),
						};
					},
					listDir: (kbId, relPath) => knowledgeDirectory.list(kbId, relPath),
					batch: (payload) => knowledgeDirectory.batch(payload),
					scanNow: async () => await getKnowledgeService().scanNow(),
					retryFailed: async () => await getKnowledgeService().retryFailed(),
					createBase: async (name) => await getKnowledgeService().createBase(name),
					renameTarget: async (kbId, newName, relPath) => {
						const svc = getKnowledgeService();
						if (relPath) await svc.renameEntry(kbId, relPath, newName);
						else await svc.renameBase(kbId, newName);
					},
					uploadFile: async (kbId, name, bytes) => {
						const dir = await mkdtemp(join(tmpdir(), "mouli-kb-"));
						try {
							const filePath = join(dir, name);
							await writeFile(filePath, bytes);
							await getKnowledgeService().addFiles(kbId, [filePath], false);
						} finally {
							await rm(dir, { recursive: true, force: true }).catch(() => undefined);
						}
					},
					deleteTarget: async (kbId, relPath) => {
						const svc = getKnowledgeService();
						if (relPath) await svc.deleteEntry(kbId, relPath);
						else await svc.deleteBase(kbId);
					},
					readFile: async (kbId, relPath, wiki, range) => {
						const root = getKnowledgeRoot();
						const svc = getKnowledgeService();
						let targetPath: string;
						let isWiki = false;
						if (wiki) {
							const statuses = await svc.listFileStatuses();
							const wikiPath = statuses[`${kbId}/${relPath}`]?.wikiPath;
							if (!wikiPath) throw new RemoteOperationError("not_found", "Wiki page is not available");
							targetPath = wikiPath;
							isWiki = true;
						} else {
							const baseDir = join(knowledgePkg.rawsDir(root), kbId);
							targetPath = join(baseDir, relPath);
						}
						const realRoot = await realpath(root).catch(() => root);
						const realTarget = await realpath(targetPath).catch(() => {
							throw new RemoteOperationError("not_found", "Knowledge file was not found");
						});
						const rel = relative(realRoot, realTarget);
						if (rel.startsWith("..") || rel === "") {
							throw new RemoteOperationError("forbidden", "Knowledge path is outside knowledge root");
						}
						const name = basename(realTarget);
						return readKnowledgeContent(
							realTarget,
							{ name, mimeType: isWiki ? "text/markdown" : remoteMimeType(name), isWiki },
							range,
						);
					},
				},
				sessionAgents,
				teams: {
					updateMembers: (payload) => updateRemoteTeamMembers(agentTeamStore, payload),
					manage: (payload) => manageRemoteTeam(agentTeamStore, payload),
					catalog: async () => {
						const doc = await agentTeamStore.read();
						const sessions: RemoteTeamSessionSnapshot["session"][] = [];
						for (const team of doc.teams) {
							const listed = await agentTeamSessionService.listSessions(team.id);
							for (const s of listed) {
								sessions.push({
									id: s.id,
									teamId: team.id,
									teamName: team.name,
									title: s.title,
									coordinationSessionPath: s.coordinationSessionPath,
									updatedAt: s.updatedAt,
								});
							}
						}
						sessions.sort((a, b) => b.updatedAt - a.updatedAt);
						return { ...teamMemberCatalog(doc), sessions };
					},
					getSession: async (sessionId, coordinationSessionPath) => {
						const doc = await agentTeamStore.read();
						const snap = await agentTeamSessionService.readSnapshot(sessionId, coordinationSessionPath);
						const team = doc.teams.find((t) => t.id === snap.session.teamId);
						const agentsById = new Map(doc.agents.map((a) => [a.id, a]));
						const memberName = (id: string | undefined): string | undefined => {
							if (!id) return undefined;
							const m = team?.members.find((cand) => cand.id === id);
							if (!m) return id;
							const profile = agentsById.get(m.binding.agentProfileId);
							return profile?.name ?? m.handle;
						};
						return {
							session: {
								id: snap.session.id,
								teamId: snap.session.teamId,
								teamName: team?.name ?? snap.session.teamId,
								title: snap.session.title ?? team?.name ?? snap.session.id,
								coordinationSessionPath:
									snap.session.coordinationRuntime?.sessionPath ?? coordinationSessionPath ?? "",
								updatedAt: snap.session.updatedAt,
							},
							messages: snap.messages.map((msg) => {
								const senderId = msg.kind === "agent" ? msg.author.id : undefined;
								return {
									id: msg.id,
									role: msg.kind === "user" ? "user" : "assistant",
									...(senderId ? { senderId, senderName: memberName(senderId) } : {}),
									content: textOf(msg.message.content),
									...(msg.kind === "user" && msg.attachments?.length
										? { attachmentNames: msg.attachments.map((item) => basename(item.path)) }
										: {}),
									timestamp: msg.timestamp,
								};
							}),
							activities: snap.activities.map((act) => ({
								memberId: act.targetMemberId,
								memberName: memberName(act.targetMemberId) ?? act.targetMemberId,
								status: act.state,
								...(act.objective
									? { detail: `${memberName(act.sourceMemberId) ?? act.sourceMemberId} → ${act.objective}` }
									: {}),
							})),
						};
					},
					createSession: async (teamId) => {
						const doc = await agentTeamStore.read();
						const team = doc.teams.find((t) => t.id === teamId);
						if (!team) throw new RemoteOperationError("not_found", "Team not found");
						const sessionId = randomUUID();
						const workspace = await resolveTeamSessionWorkspace(teamId, sessionId);
						const created = await agentTeamSessionService.create(team, doc, workspace, { sessionId });
						return {
							session: {
								id: created.id,
								teamId: team.id,
								teamName: team.name,
								title: created.title ?? team.name,
								coordinationSessionPath: created.coordinationRuntime?.sessionPath ?? "",
								updatedAt: created.updatedAt,
							},
							messages: [],
							activities: [],
						};
					},
					sendMessage: async (sessionId, text, targetMemberIds, attachments, memberMentions) => {
						await agentTeamSessionService.send(
							sessionId,
							parseSendTeamMessageInput({
								text,
								requestId: randomUUID(),
								targetMemberIds: targetMemberIds ? [...targetMemberIds] : [],
								memberMentions: memberMentions
									? memberMentions.map((mention: RemoteTeamMessageMention) => ({ ...mention }))
									: undefined,
								attachments,
							}),
						);
					},
					abortSession: async (sessionId) => {
						await agentTeamSessionService.abort(sessionId);
					},
					renameSession: async (sessionId, title, coordinationSessionPath) => {
						await agentTeamSessionService.renameSession(
							{ id: sessionId, ...(coordinationSessionPath ? { coordinationSessionPath } : {}) },
							title,
						);
					},
					deleteSession: async (sessionId, coordinationSessionPath) => {
						await agentTeamSessionService.deleteSession({
							id: sessionId,
							...(coordinationSessionPath ? { coordinationSessionPath } : {}),
						});
					},
				},
				batchTasks: batchTaskService
					? createRemoteBatchTasks(batchTaskService, { models: textModels, listSkills })
					: undefined,
			}),
	});
	return manager;
}

export async function shutdownDesktopRemoteAccess(): Promise<void> {
	const current = manager;
	manager = undefined;
	await current?.shutdown();
}

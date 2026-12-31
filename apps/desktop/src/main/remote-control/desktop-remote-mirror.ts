import { randomUUID } from "node:crypto";
import type { Api, Message, Model, UserMessage } from "@astravia/ai";
import type {
	CodingAgentPlanReviewRequest,
	CodingAgentQuestionFunctionRequest,
} from "@astravia/coding-agent/function-extensions";
import {
	CODING_AGENT_BACKGROUND_TASK_KILL,
	CODING_AGENT_BACKGROUND_TASK_OUTPUT_READ,
	CODING_AGENT_BACKGROUND_TASKS_CLEAR_FINISHED,
	CODING_AGENT_BACKGROUND_TASKS_READ,
	CODING_AGENT_PERMISSION_MODE_SET,
	CODING_AGENT_PLAN_MODE_STATE_READ,
	CODING_AGENT_SUBAGENT_INTERRUPT,
	CODING_AGENT_SUBAGENTS_CLEAR_FINISHED,
	CODING_AGENT_SUBAGENTS_READ,
	CODING_AGENT_TODO_CLEAR,
	CODING_AGENT_TODO_READ,
	readCodingAgentGoalObservation,
} from "@astravia/coding-agent/session-extensions";
import type {
	RemoteActivityAction,
	RemoteAgentProfileSummary,
	RemoteArchivedSession,
	RemoteBatchAction,
	RemoteBatchCreateRequest,
	RemoteBatchProjectSummary,
	RemoteBatchRecovery,
	RemoteBatchRevision,
	RemoteBatchUpdateRequest,
	RemoteDeviceStatus,
	RemoteDiagnosticsSnapshot,
	RemoteEventName,
	RemoteGitDiffResponse,
	RemoteGitStatusResponse,
	RemoteKnowledgeDirResponse,
	RemoteKnowledgeListResponse,
	RemoteMemorySnapshot,
	RemoteMessageEvent,
	RemoteModelOption,
	RemotePlanReviewDecision,
	RemoteProjectSummary,
	RemoteRequest,
	RemoteResponsePayloads,
	RemoteSessionActivitySnapshot,
	RemoteSessionState,
	RemoteSessionSummary,
	RemoteSessionWorktree,
	RemoteSkillOption,
	RemoteSpace,
	RemoteTeamCatalogResponse,
	RemoteTeamMessageMention,
	RemoteTeamSessionSnapshot,
	RemoteToolEvent,
	RemoteTranscriptEntry,
	RemoteUploadKind,
	RemoteUploadProgress,
} from "@astravia/remote-control";
import type {
	HistoryEntry,
	PromptAttachmentRef,
	PromptRequest,
	RuntimeSessionAccess,
	SessionEvent,
	SessionStateSnapshot,
	SettingsPatch,
} from "@astravia/runtime-core";
import type { SessionExtensionEndpointToken } from "@astravia/runtime-core/session-extensions";
import { prepareInputPrompt } from "../../renderer/shared/lib/input-tokens/prepare.js";
import type { AutomationRunTarget } from "../../shared/automation.js";
import type { DesktopSessionHistoryInfo } from "../../shared/session-access.js";
import type { SharedSpaceData } from "../../shared/spaces-ipc.js";
import type {
	DesktopConversationService,
	DesktopConversationSession,
} from "../conversations/desktop-conversation-service.js";
import type { DesktopSessionCommands } from "../conversations/desktop-session-commands.js";
import type { DesktopUserQuestionBroker } from "../conversations/user-question-broker.js";
import { getAppLogger } from "../logger.js";
import { type RemoteActionHost, runRemoteAction } from "./remote-actions.js";
import type { RemoteApprovalInbox } from "./remote-approvals.js";
import type { AutomationBinding, RemoteMirrorAutomations } from "./remote-automations.js";
import {
	automationId,
	automationRevision,
	parseAutomationUpdate,
	parseRemoteAutomation,
	previewAutomation,
} from "./remote-automations.js";
import {
	readBatchCreate,
	readBatchRecovery,
	readBatchRevision,
	readBatchUpdate,
} from "./remote-batch-configuration.js";
import { conversationExport, conversationTimeline } from "./remote-conversation-text.js";
import { RemoteOperationError } from "./remote-error-mapping.js";
import type { RemoteFileEditor } from "./remote-file-editor.js";
import type { RemoteFileManagement } from "./remote-file-management.js";
import type { remoteFileReferences } from "./remote-file-references.js";
import type { RemoteFiles } from "./remote-files.js";
import { type KnowledgeRange, knowledgeRange } from "./remote-knowledge-read.js";
import { remoteModelOptions } from "./remote-models.js";
import type { RemotePluginViewsHost } from "./remote-plugin-views.js";
import type { ProjectAccess, RemoteProjectManagement } from "./remote-project-management.js";
import { applyGoal, goalAction, presentGoal, type RemoteGoals } from "./remote-session-goal.js";

export type { RemoteMirrorAutomations } from "./remote-automations.js";

import { emitConversationListChanged } from "../conversations/conversation-list-events.js";
import {
	editAsBranch,
	messageVersions,
	type RemoteHistoryRuntime,
	revisedPrompt,
	versionChange,
	versionPage,
} from "./remote-message-versions.js";
import { isRemoteProjectPath } from "./remote-project-paths.js";
import type { RemoteQueueDrafts } from "./remote-queue-drafts.js";
import { collectRemoteResources, readResourceListRequest } from "./remote-resources.js";
import { RemoteSearchRequests } from "./remote-search-requests.js";
import {
	mapBackgroundTasks,
	mapSubagents,
	mapTodoItems,
	mergeLiveActivitySnapshot,
	SessionActivityTracker,
} from "./remote-session-activity.js";
import { sessionDiagnostics } from "./remote-session-diagnostics.js";
import {
	applyQueueAction,
	presentRemoteQueue,
	queueAction,
	queueDraft,
	type RemoteQueueRuntime,
} from "./remote-session-queue.js";
import type { RemoteSessionSearch } from "./remote-session-search.js";
import type { RemoteSessionTagStore } from "./remote-session-tags.js";
import type { RemoteSessionTerminals } from "./remote-session-terminals.js";
import { RemoteTaskOutputs, taskOutputId } from "./remote-task-output.js";
import { RemoteTextSnapshots } from "./remote-text-snapshots.js";
import {
	describe,
	extractToolMedia,
	findToolCall,
	findToolResult,
	keyForPath,
	lastUserTimestamp,
	modelLabel,
	pageTranscript,
	preview,
	previousUserTimestamp,
	readQuestionResult,
	safeErrorMessage,
	textOf,
	toRemoteQuestion,
	toTranscript,
} from "./remote-transcript.js";
import { RemoteUploadChunks } from "./remote-upload-chunks.js";
import { historyUserPrompt, presentUserPrompt } from "./remote-user-turn.js";

export interface RemoteMirrorRuntime extends RemoteQueueRuntime, RemoteHistoryRuntime {
	resolveSessionAccess(path: string): Promise<RuntimeSessionAccess | undefined>;
	getState(sessionId: string): SessionStateSnapshot;
	getMessages(sessionId: string): Message[];
	readSessionHistoryFromFile(path: string): { history: HistoryEntry[] };
	getRunningSessionPaths(): string[];
	onRunningChanged(handler: (sessionPath: string, running: boolean, sessionId?: string) => void): () => void;
	getSessionPath(sessionId: string): string | undefined;
	abort(sessionId: string): Promise<void>;
	retry?(sessionId: string): Promise<void>;
	queueSessionContextCompaction?(sessionId: string): unknown;
	invokeSessionExtension?<Input, Output>(
		sessionId: string,
		token: SessionExtensionEndpointToken<Input, Output>,
		input: Input,
	): Promise<Output>;
	invokeSessionExtensionSync?<Input, Output>(
		sessionId: string,
		token: SessionExtensionEndpointToken<Input, Output>,
		input: Input,
	): Output;
	readSessionAvailableModels(sessionId: string): readonly Model<Api>[];
	updateSettings(sessionId: string, patch: SettingsPatch): Promise<void>;
}

/** Optional plan review broker bridge offered to paired phones (`session.plan.respond`). */
export interface RemoteMirrorPlanReviews {
	listPending(): CodingAgentPlanReviewRequest[];
	respond(requestId: string, result: unknown): void;
	onReviewAsked(listener: (request: CodingAgentPlanReviewRequest) => void): () => void;
	onReviewResolved(listener: (event: { readonly requestId: string; readonly sessionId: string }) => void): () => void;
}

/** Writes an attachment the phone uploaded and returns its absolute path. */
export type RemoteUploadWriter = (
	sessionKey: string,
	upload: { kind: RemoteUploadKind; name: string; mimeType: string; bytes: Buffer },
) => Promise<string>;

export type RemoteMirrorConversations = Pick<
	DesktopConversationService,
	"listSessions" | "openSession" | "createSession" | "promptInteractiveSession"
>;

export type RemoteMirrorQuestions = Pick<
	DesktopUserQuestionBroker,
	"listPendingQuestions" | "answer" | "onQuestionAsked" | "onQuestionResolved"
>;

/** The desktop's session pins (sidebar 置顶), shared with the phone. */
export interface RemoteMirrorPins {
	list(): ReadonlyMap<string, number>;
	set(sessionPath: string, pinned: boolean): void;
	onChanged(listener: () => void): () => void;
}

/** The desktop's session archives (sidebar 归档); archived sessions stay hidden from the default list. */
export interface RemoteMirrorArchives {
	list(): ReadonlyMap<string, { readonly archivedAt?: number; readonly title?: string } | unknown>;
	set?(sessionPath: string, archived: boolean, title?: string): void;
	onChanged(listener: () => void): () => void;
}

export interface RemoteMirrorProject {
	readonly cwd: string;
	readonly name: string;
}

/** Memory file bridge offered to paired phones (`memory.read` / `memory.write`). */
export interface RemoteMirrorMemory {
	readonly read: (cwd?: string) => Promise<RemoteMemorySnapshot>;
	readonly write: (scope: "user" | "project", content: string, cwd?: string) => Promise<void>;
}

/** Knowledge base bridge offered to paired phones (`knowledge.*`). */
export interface RemoteMirrorKnowledge {
	readonly records?: (id?: string) => Promise<RemoteResponsePayloads["knowledge.records"]>;
	readonly batch?: (payload: Record<string, unknown>) => Promise<RemoteResponsePayloads["knowledge.batch"]>;
	readonly list: () => Promise<RemoteKnowledgeListResponse>;
	readonly listDir: (kbId: string, relPath: string) => Promise<RemoteKnowledgeDirResponse>;
	readonly scanNow: () => Promise<{ skipped: boolean; reason?: string }>;
	readonly retryFailed?: () => Promise<{ skipped: boolean; reason?: string }>;
	readonly createBase: (name: string) => Promise<void>;
	readonly renameTarget?: (kbId: string, newName: string, relPath?: string) => Promise<void>;
	readonly uploadFile?: (kbId: string, name: string, bytes: Buffer) => Promise<void>;
	readonly deleteTarget: (kbId: string, relPath?: string) => Promise<void>;
	readonly readFile: (
		kbId: string,
		relPath: string,
		wiki: boolean,
		range?: KnowledgeRange,
	) => Promise<RemoteResponsePayloads["knowledge.read"]>;
}

/** Agent team bridge offered to paired phones (`team.*`). */
export interface RemoteMirrorTeams {
	readonly catalog: () => Promise<RemoteTeamCatalogResponse>;
	readonly manage?: (payload: unknown) => Promise<RemoteResponsePayloads["team.manage"]>;
	readonly updateMembers?: (payload: unknown) => Promise<RemoteResponsePayloads["team.members.update"]>;
	readonly getSession: (sessionId: string, coordinationSessionPath?: string) => Promise<RemoteTeamSessionSnapshot>;
	readonly createSession: (teamId: string) => Promise<RemoteTeamSessionSnapshot>;
	readonly sendMessage: (
		sessionId: string,
		text: string,
		targetMemberIds?: readonly string[],
		attachments?: readonly PromptAttachmentRef[],
		memberMentions?: readonly RemoteTeamMessageMention[],
	) => Promise<void>;
	readonly abortSession: (sessionId: string) => Promise<void>;
	readonly renameSession?: (sessionId: string, title: string, coordinationSessionPath?: string) => Promise<void>;
	readonly deleteSession?: (sessionId: string, coordinationSessionPath?: string) => Promise<void>;
}

/** Batch task bridge offered to paired phones (`batch.*`). */
export interface RemoteMirrorBatchTasks {
	readonly options?: (
		revision: RemoteBatchRevision | undefined,
		knownFolders: ReadonlySet<string>,
	) => Promise<RemoteResponsePayloads["batch.options"]>;
	readonly updateProject?: (input: RemoteBatchUpdateRequest) => Promise<RemoteBatchRevision>;
	readonly recover?: (input: RemoteBatchRecovery) => Promise<RemoteResponsePayloads["batch.recover"]>;
	readonly createProject?: (input: RemoteBatchCreateRequest) => Promise<RemoteResponsePayloads["batch.create"]>;
	readonly listProjects: () => Promise<readonly RemoteBatchProjectSummary[]>;
	readonly runAction: (action: RemoteBatchAction, projectId: string, taskId?: string) => Promise<void>;
}

const settingsCapabilities = {
	"desktop.integrations": "desktopIntegrations",
	"desktop.ssh": "desktopSsh",
	"automation.notifications": "automationNotifications",
	"knowledge.settings": "knowledgeSettings",
} as const;

export type RemoteSettingsHandlers = {
	readonly [K in keyof typeof settingsCapabilities]?: (
		payload: unknown,
		allowed: () => boolean,
		signal: AbortSignal,
	) => Promise<RemoteResponsePayloads[K]>;
};

export interface DesktopRemoteMirrorOptions {
	readonly settings?: RemoteSettingsHandlers;
	readonly terminals?: RemoteSessionTerminals;
	readonly exportHtml?: (history: readonly HistoryEntry[]) => string;
	readonly queueDrafts: RemoteQueueDrafts;
	readonly runtime: RemoteMirrorRuntime;
	readonly searchSessions?: RemoteSessionSearch;
	readonly sessionTags?: RemoteSessionTagStore;
	readonly conversations: RemoteMirrorConversations;
	readonly questions: RemoteMirrorQuestions;
	readonly listProjects: () => Promise<readonly RemoteMirrorProject[]>;
	/** Skills for the composer's picker; `cwd` is a known project, or undefined for global ones. */
	readonly listSkills: (cwd: string | undefined) => Promise<readonly RemoteSkillOption[]>;
	readonly conversationCwd: string;
	readonly conversationLabel: string;
	readonly isConversationCwd: (cwd: string) => boolean;
	readonly emit: (name: RemoteEventName, payload?: unknown, sessionId?: string) => Promise<void>;
	/** Sends one event to one phone; its journal records it for that phone only. */
	readonly emitTo: (
		deviceId: string,
		name: RemoteEventName,
		payload?: unknown,
		sessionId?: string,
	) => Promise<unknown>;
	readonly deviceStatus: (deviceId?: string) => RemoteDeviceStatus;
	readonly saveUpload: RemoteUploadWriter;
	/** Lists and reads files for the phone, relative to a session's working directory (ADR-0139). */
	readonly files: Pick<RemoteFiles, "list" | "stat" | "read"> & Partial<Pick<RemoteFiles, "invalidate">>;
	readonly goals?: RemoteGoals;
	readonly fileReferences?: typeof remoteFileReferences;
	readonly fileManagement?: Pick<RemoteFileManagement, "run">;
	readonly fileEditor?: Pick<RemoteFileEditor, "edit" | "save">;
	readonly projectManagement?: Pick<
		RemoteProjectManagement,
		"catalog" | "manage" | "branches" | "changeGit" | "cancel"
	>;
	readonly gitDiff?: (cwd: string, path: string) => Promise<RemoteGitDiffResponse>;
	/** Rename and delete exactly as the sidebar does, cleanup included. */
	readonly sessionCommands: Pick<DesktopSessionCommands, "rename" | "delete">;
	readonly pins: RemoteMirrorPins;
	/** Sessions were created, renamed or deleted on the desktop. */
	readonly onCatalogChanged?: (listener: () => void) => () => void;
	/** Desktop workspaces (ADR-0155); absent where the phone should see none. */
	readonly spaces?: RemoteMirrorSpaces;
	/** Desktop archived sessions; absent where there are none. */
	readonly archives?: RemoteMirrorArchives;
	/** Which sessions run in a Git worktree; absent where there are none. */
	readonly worktrees?: RemoteMirrorWorktrees;
	readonly hardware?: () => { cpu?: string; ram?: string };
	/** Plugin actions offered to phones (`action.run`); absent where the App Action system is not up. */
	readonly actions?: RemoteActionHost;
	readonly approvalInbox?: RemoteApprovalInbox;
	/** Plugin tool-call views for phones (ADR-0173); absent where the plugin runtime is not up. */
	readonly pluginViews?: Pick<RemotePluginViewsHost, "snapshot" | "asset" | "call" | "onChanged">;
	/** Desktop scheduled tasks (automations); absent where the scheduler is not up. */
	readonly automations?: RemoteMirrorAutomations;
	/** Desktop memory files (MEMORY.md); absent where memory access is not wired. */
	readonly memory?: RemoteMirrorMemory;
	/** Desktop knowledge base service (`knowledge.*`). */
	readonly knowledge?: RemoteMirrorKnowledge;
	/** Shared library only. Listing experts must not enumerate the teams' conversations. */
	readonly sessionAgents?: () => Promise<readonly RemoteAgentProfileSummary[]>;
	/** Desktop agent teams service (`team.*`). */
	readonly teams?: RemoteMirrorTeams;
	/** Desktop batch task service (`batch.*`). */
	readonly batchTasks?: RemoteMirrorBatchTasks;
	/** Uninstalls a user/market skill on the desktop (`skill.uninstall`). */
	readonly uninstallSkill?: (name: string) => Promise<void>;
	/** Toggles a user/market skill on the desktop (`skill.toggle`). */
	readonly toggleSkill?: (name: string) => Promise<{ enabled: boolean }>;
	/** Installs a marketplace skill by slug onto the desktop (`skill.install`). */
	readonly installSkill?: (slug: string) => Promise<void>;
	/** Optional plan review broker (`session.plan.respond`). */
	readonly planReviews?: RemoteMirrorPlanReviews;
	/** Optional git status reader for a session/project directory (`project.git.status`). */
	readonly gitStatus?: (cwd: string) => Promise<RemoteGitStatusResponse>;
	/** Streamed text is batched at this interval so a long answer costs tens of frames, not thousands. */
	readonly coalesceMs?: number;
	readonly listRefreshMs?: number;
	readonly now?: () => number;
}

export interface RemoteMirrorWorktrees {
	/** Undefined for a session that runs in its project directory. */
	readonly label: (sessionCwd: string) => RemoteSessionWorktree | undefined;
	/** A worktree was created, removed or had its branch renamed. */
	readonly onChanged?: (listener: () => void) => () => void;
}

export interface RemoteMirrorSpaces {
	readonly read: () => Promise<SharedSpaceData>;
	/** Files a new conversation session under a custom workspace, as the desktop sidebar does. */
	readonly assignConversation: (sessionPath: string, spaceId: string) => Promise<void>;
	readonly removeConversation?: (sessionPath: string) => Promise<void>;
	readonly create?: (
		name: string,
		icon?: { readonly kind: "solar" | "emoji"; readonly value: string },
	) => Promise<RemoteSpace>;
	readonly rename?: (id: string, name: string) => Promise<void>;
	readonly delete?: (id: string) => Promise<void>;
	readonly onChanged?: (listener: () => void) => () => void;
}

/** Custom workspaces as phones see them, with memberships keyed the way the desktop stores them. */
interface SpaceCatalog {
	readonly spaces: readonly RemoteSpace[];
	readonly projects: Readonly<Record<string, string>>;
	readonly conversations: Readonly<Record<string, string>>;
}

const NO_SPACES: SpaceCatalog = { spaces: [], projects: {}, conversations: {} };

interface SessionHandle {
	readonly key: string;
	path: string;
	cwd: string;
	projectCwd: string;
	projectName: string;
	sessionId?: string;
}

interface TrackedSession {
	readonly handle: SessionHandle;
	sessionId: string;
	unsubscribe: () => void;
	assistantBuffer: string;
	thinkingBuffer: string;
	pendingToolUpdates: Map<string, RemoteToolEvent>;
	flushTimer?: ReturnType<typeof setTimeout>;
	/** Text already delivered for the current turn; the assistant `done` event only sends the remainder. */
	observedText: string;
	/** Prompt text this mirror sent itself, so `agent_start` does not echo it a second time. */
	pendingUserText?: string;
	lastUserTimestamp: number;
	replayedUser?: { readonly at: number; readonly text: string };
	readonly committedUsers: Set<string>;
	/** Keep tracking after the turn ends because a phone explicitly opened it. */
	pinned: boolean;
}

interface PendingUpload {
	readonly sessionKey: string;
	readonly ref: PromptAttachmentRef;
	readonly at: number;
}

const log = getAppLogger("remote-mirror");
const MAX_LIST = 80;
function pageSessions(all: readonly RemoteSessionSummary[], payload: Record<string, unknown> = {}) {
	const { projectCwd, before, limit } = payload;
	if (before !== undefined && (typeof before !== "string" || !before)) {
		throw new RemoteOperationError("invalid_frame", "Invalid session cursor");
	}
	const count =
		typeof limit === "number" && Number.isFinite(limit)
			? Math.max(1, Math.min(MAX_LIST, Math.floor(limit)))
			: MAX_LIST;
	const rows = typeof projectCwd === "string" && projectCwd ? all.filter((s) => s.projectCwd === projectCwd) : all;
	const start = before ? rows.findIndex((s) => s.id === before) + 1 : 0;
	if (before && start === 0) return { sessions: [], hasMore: false };
	return { sessions: rows.slice(start, start + count), hasMore: start + count < rows.length };
}

const MAIN_SPACE = "main";
/** An upload the phone never referenced in a prompt is forgotten after this long. */
const UPLOAD_TTL_MS = 30 * 60 * 1000;
const MAX_PENDING_UPLOADS = 32;
const MAX_TITLE_LENGTH = 200;

/**
 * Presents the desktop's conversations to paired phones as a live mirror:
 * the same runtime sessions the desktop window shows, every project's
 * history, turns started from either side, and questions either side may
 * answer. It exists only while at least one phone is online; `stop()`
 * unhooks everything so an idle desktop pays nothing for it.
 */
export class DesktopRemoteMirror {
	private readonly changingGoals = new Set<string>();
	private readonly changingHistory = new Set<string>();
	private readonly handles = new Map<string, SessionHandle>();
	private readonly handlesByPath = new Map<string, SessionHandle>();
	private readonly tracked = new Map<string, TrackedSession>();
	private readonly taskOutputs = new RemoteTaskOutputs();
	private readonly exports = new RemoteTextSnapshots();
	private readonly pendingSettings = new Map<
		string,
		{ method: keyof RemoteSettingsHandlers; controller: AbortController }
	>();
	private readonly chunks = new RemoteUploadChunks();
	private readonly searches = new RemoteSearchRequests();
	private readonly uploads = new Map<string, PendingUpload>();
	private readonly unsubscribes: Array<() => void> = [];
	/** Phones that asked for `plugin.views`; released apps never do and do not know the event. */
	private readonly pluginViewDevices = new Set<string>();
	private readonly automationDevices = new Set<string>();
	private automationTimer: ReturnType<typeof setTimeout> | undefined;
	private readonly activity = new SessionActivityTracker();
	private listTimer: ReturnType<typeof setTimeout> | undefined;
	private summariesCache: { at: number; sessions: RemoteSessionSummary[] } | undefined;
	private readonly coalesceMs: number;
	private readonly listRefreshMs: number;
	private readonly now: () => number;
	private started = false;

	constructor(private readonly options: DesktopRemoteMirrorOptions) {
		this.coalesceMs = options.coalesceMs ?? 80;
		this.listRefreshMs = options.listRefreshMs ?? 750;
		this.now = options.now ?? Date.now;
	}

	async start(): Promise<void> {
		if (this.started) return;
		this.started = true;
		this.unsubscribes.push(
			this.options.runtime.onRunningChanged((sessionPath, running, sessionId) => {
				void this.handleRunningChanged(sessionPath, running, sessionId);
			}),
			this.options.questions.onQuestionAsked((request) => void this.handleQuestionAsked(request)),
			this.options.questions.onQuestionResolved(({ requestId, sessionId }) => {
				void this.handleQuestionResolved(requestId, sessionId);
			}),
			// Pins, archives, renames and deletes made on the desktop reach the phone's list too.
			this.options.pins.onChanged(() => this.scheduleListRefresh()),
			this.options.archives?.onChanged(() => this.scheduleListRefresh()) ?? (() => undefined),
			this.options.onCatalogChanged?.(() => this.scheduleListRefresh()) ?? (() => undefined),
			this.options.spaces?.onChanged?.(() => this.scheduleListRefresh()) ?? (() => undefined),
			this.options.worktrees?.onChanged?.(() => this.scheduleListRefresh()) ?? (() => undefined),
			this.options.pluginViews?.onChanged(() => void this.emitPluginViews()) ?? (() => undefined),
			this.options.automations?.onChanged(() => this.scheduleAutomationChange()) ?? (() => undefined),
			this.options.planReviews?.onReviewAsked((request) => void this.handlePlanReviewChanged(request.sessionId)) ??
				(() => undefined),
			this.options.planReviews?.onReviewResolved(({ sessionId }) => void this.handlePlanReviewChanged(sessionId)) ??
				(() => undefined),
		);
		// Turns already in flight when the first phone arrives must be visible
		// too: open them (the runtime dedupes by path) and subscribe.
		for (const path of this.options.runtime.getRunningSessionPaths()) {
			try {
				const handle = await this.handleForPath(path);
				if (handle) await this.ensureOpen(handle, false);
			} catch (error) {
				log.debug("remote mirror could not attach to a running session", { error: describe(error) });
			}
		}
	}

	stop(): void {
		if (!this.started) return;
		this.started = false;
		for (const unsubscribe of this.unsubscribes.splice(0)) unsubscribe();
		for (const tracked of this.tracked.values()) this.untrack(tracked, false);
		this.tracked.clear();
		if (this.listTimer) clearTimeout(this.listTimer);
		this.listTimer = undefined;
		this.summariesCache = undefined;
		this.options.projectManagement?.cancel();
		this.pluginViewDevices.clear();
		this.automationDevices.clear();
		if (this.automationTimer) clearTimeout(this.automationTimer);
		this.automationTimer = undefined;
		this.chunks.clear();
		this.taskOutputs.clear();
		this.exports.clear();
		this.options.terminals?.stop();
		for (const pending of this.pendingSettings.values()) pending.controller.abort();
		this.pendingSettings.clear();
		this.searches.clear();
	}

	/** A phone that reconnects opts in again to the events it understands. */
	forgetDevice(deviceId: string): void {
		this.cancelProjectJob(deviceId);
		this.pluginViewDevices.delete(deviceId);
		this.automationDevices.delete(deviceId);
		this.chunks.clear(deviceId);
		this.taskOutputs.clear(deviceId);
		this.exports.clear(deviceId);
		this.cancelInteractiveRequests(deviceId);
		this.searches.clear(deviceId);
	}

	/** The hub may keep ordinary session state warm across a short network handoff. */
	cancelInteractiveRequests(deviceId: string): void {
		this.closeTerminal(deviceId);
		this.pendingSettings.get(deviceId)?.controller.abort();
		this.pendingSettings.delete(deviceId);
	}

	closeTerminal(deviceId: string): void {
		this.options.terminals?.forgetDevice(deviceId);
	}

	cancelProjectJob(deviceId: string): void {
		const pending = this.pendingSettings.get(deviceId);
		if (pending?.method === "desktop.ssh") {
			pending.controller.abort();
			this.pendingSettings.delete(deviceId);
		}
		this.options.projectManagement?.cancel(deviceId);
	}

	private async projectBusy(cwd: string): Promise<boolean> {
		const active = new Set([
			...this.options.runtime.getRunningSessionPaths(),
			...this.pendingQuestionPaths(),
			...this.pendingReviewPaths(),
		]);
		for (const handle of this.handles.values()) {
			if (handle.projectCwd !== cwd) continue;
			if (
				this.changingGoals.has(handle.key) ||
				active.has(handle.path) ||
				this.changingHistory.has(handle.key) ||
				(handle.sessionId &&
					(this.options.runtime.getState(handle.sessionId).isStreaming ||
						this.pendingQuestion(handle) ||
						this.pendingReview(handle)))
			)
				return true;
		}
		// A phone can manage projects before the first session page, or while a session is archived.
		if (![...active].some((path) => !this.handlesByPath.has(path))) return false;
		const sessions = await this.options.conversations.listSessions(cwd);
		return sessions.some((session) => active.has(session.path));
	}

	private projectAccess(deviceId: string): ProjectAccess {
		return {
			deviceId,
			allowed: () => this.started && this.options.deviceStatus(deviceId).projectManagement === true,
			openSession: (cwd, worktreePath) => this.createSession({ projectCwd: cwd, worktreePath }),
			busy: (cwd) => this.projectBusy(cwd),
			changed: (removed) => {
				if (removed)
					for (const handle of this.handles.values()) if (handle.projectCwd === removed) this.forget(handle);
				this.summariesCache = undefined;
				this.scheduleListRefresh();
			},
		};
	}

	private async settingsRequest(method: keyof RemoteSettingsHandlers, payload: unknown, deviceId?: string) {
		const handle = this.options.settings?.[method];
		const permitted = () =>
			this.started && this.options.deviceStatus(deviceId)[settingsCapabilities[method]] === true;
		if (!deviceId || !handle || !permitted()) throw new RemoteOperationError("forbidden", "Settings unavailable");
		if (this.pendingSettings.has(deviceId))
			throw new RemoteOperationError("busy", "Finish the current settings request", true);
		// A decision from a previous link must not carry over to the next one, even for the same phone.
		const pending = new AbortController();
		this.pendingSettings.set(deviceId, { method, controller: pending });
		const timer = setTimeout(() => pending.abort(), 115_000);
		try {
			return await handle(payload, () => !pending.signal.aborted && permitted(), pending.signal);
		} finally {
			clearTimeout(timer);
			if (this.pendingSettings.get(deviceId)?.controller === pending) this.pendingSettings.delete(deviceId);
		}
	}

	async handleRequest(request: RemoteRequest, deviceId?: string): Promise<unknown> {
		switch (request.method) {
			case "knowledge.settings":
			case "automation.notifications":
			case "desktop.ssh":
			case "desktop.integrations":
				return this.settingsRequest(request.method, request.payload, deviceId);
			case "project.catalog":
			case "project.manage":
			case "project.git.branches":
			case "project.git.change": {
				const service = this.options.projectManagement;
				if (!service || !deviceId || this.options.deviceStatus(deviceId).projectManagement !== true) {
					throw new RemoteOperationError("forbidden", "Project management unavailable");
				}
				const access = this.projectAccess(deviceId);
				const payload = asRecord(request.payload);
				if (request.method === "project.catalog") return service.catalog(access);
				if (request.method === "project.git.branches") return service.branches(access, payload.projectId);
				if (request.method === "project.manage") return service.manage(access, payload);
				return service.changeGit(access, payload);
			}
			case "project.list":
				return await this.listProjects();
			case "session.list": {
				const payload = asRecord(request.payload);
				return pageSessions(await this.listSessions(), payload);
			}
			case "approval.list":
			case "approval.respond": {
				const inbox = this.options.approvalInbox;
				if (!inbox || !deviceId || !this.options.deviceStatus(deviceId).approvals) {
					throw new RemoteOperationError("forbidden", "Approvals unavailable");
				}
				this.summariesCache = undefined;
				const visible = new Map((await this.listSessions()).map((session) => [session.id, session.title]));
				if (request.method === "approval.respond" && request.sessionId) {
					const handle = this.requireHandle(request.sessionId);
					const access = await this.options.runtime.resolveSessionAccess(handle.path);
					if (!access?.readHistory || !access.resume)
						throw new RemoteOperationError("forbidden", "Read-only session");
				}
				if (!this.options.deviceStatus(deviceId).approvals)
					throw new RemoteOperationError("forbidden", "Permission revoked");
				const lookup = (id: string) => {
					const path = this.options.runtime.getSessionPath(id);
					if (!path) return undefined;
					const sessionId = keyForPath(path);
					const sessionTitle = visible.get(sessionId);
					return sessionTitle === undefined ? undefined : { sessionId, sessionTitle };
				};
				const payload = asRecord(request.payload);
				return request.method === "approval.list"
					? inbox.list(lookup, payload.offset)
					: inbox.respond(lookup, request.sessionId, payload);
			}
			case "session.tags": {
				const tags = this.options.sessionTags;
				if (!tags) throw new RemoteOperationError("not_found", "Tags unavailable");
				let path: string | undefined;
				if (request.sessionId !== undefined) {
					const { sessions } = await this.refreshSessionSummaries();
					if (!sessions.some((entry) => entry.id === request.sessionId))
						throw new RemoteOperationError("not_found", "Session not visible");
					path = this.requireHandle(request.sessionId).path;
					// Tags are user metadata, including for read-only histories.
					if (
						!(await this.options.runtime.resolveSessionAccess(path))?.readHistory ||
						this.options.archives?.list().has(path)
					)
						throw new RemoteOperationError("forbidden", "Session not readable");
				}
				return tags.request(asRecord(request.payload), path);
			}
			case "session.search":
				return this.searches.run(
					deviceId ?? "",
					asRecord(request.payload),
					this.options.searchSessions,
					async () => {
						const paths = new Map<string, RemoteSessionSummary>();
						for (const summary of await this.listSessions()) {
							const handle = this.handles.get(summary.id);
							if (handle) paths.set(handle.path, summary);
						}
						return paths;
					},
					this.options.sessionTags,
				);
			case "session.versions":
			case "session.versions.change": {
				const handle = this.requireHandle(request.sessionId);
				const access = await this.options.runtime.resolveSessionAccess(handle.path);
				if (!access?.readHistory || !access.resume)
					throw new RemoteOperationError("forbidden", "Read-only session");
				const payload = asRecord(request.payload);
				if (request.method === "session.versions.change" && payload.action === "delete" && !access.delete)
					throw new RemoteOperationError("forbidden", "Deletion unavailable");
				const tracked = await this.ensureOpen(handle, true);
				if (request.method === "session.versions") {
					if (this.changingHistory.has(handle.key))
						throw new RemoteOperationError("busy", "Changing history", true);
					return versionPage(messageVersions(this.options.runtime.getFullHistory(tracked.sessionId)), payload);
				}
				return this.changeHistory(tracked, payload);
			}
			case "session.goal": {
				const goals = this.options.goals;
				const handle = this.requireHandle(request.sessionId);
				const access = await this.options.runtime.resolveSessionAccess(handle.path);
				if (!goals || !access?.readHistory || !access.resume)
					throw new RemoteOperationError("forbidden", "Goal unavailable");
				const action = goalAction(asRecord(request.payload));
				if (this.changingHistory.has(handle.key) || this.changingGoals.has(handle.key)) return { status: "busy" };
				if (action.action !== "read") this.changingGoals.add(handle.key);
				try {
					const { sessionId } = await this.ensureOpen(handle, true);
					return await applyGoal(
						goals,
						sessionId,
						action,
						() => {
							const queue = this.options.runtime.getQueueState(sessionId);
							return (
								this.isRunning(handle) ||
								!!this.pendingQuestion(handle) ||
								!!this.pendingReview(handle) ||
								queue.paused ||
								queue.entries.length > 0
							);
						},
						() => log.warn("remote goal turn failed"),
					);
				} finally {
					if (action.action !== "read") this.changingGoals.delete(handle.key);
				}
			}
			case "session.queue.draft":
			case "session.queue": {
				const payload = asRecord(request.payload);
				const handle = this.requireHandle(request.sessionId);
				const access = await this.options.runtime.resolveSessionAccess(handle.path);
				if (!access?.readHistory || !access.resume)
					throw new RemoteOperationError("forbidden", "Read-only session");
				const tracked = await this.ensureOpen(handle, true);
				const scope = deviceId ? { store: this.options.queueDrafts, deviceId, sessionKey: handle.key } : undefined;
				if (request.method === "session.queue.draft") {
					this.assertQueueAvailable(handle);
					return queueDraft(
						this.options.runtime,
						tracked.sessionId,
						payload.itemId,
						payload.includeAttachments === true ? scope : undefined,
					);
				}
				const action = queueAction(payload);
				if (action.action !== "list") this.assertQueueAvailable(handle);
				return applyQueueAction(this.options.runtime, tracked.sessionId, action, scope);
			}
			case "session.agents":
			case "session.agent.create": {
				if (!deviceId || !this.options.sessionAgents)
					throw new RemoteOperationError("forbidden", "Session agents are unavailable");
				if (request.method === "session.agents") return { agents: await this.options.sessionAgents() };
				const { agentProfileId, projectCwd, spaceId } = asRecord(request.payload);
				if (
					typeof agentProfileId !== "string" ||
					!agentProfileId.trim() ||
					(projectCwd !== undefined && (typeof projectCwd !== "string" || !projectCwd.trim())) ||
					(spaceId !== undefined && (typeof spaceId !== "string" || !spaceId.trim()))
				)
					throw new RemoteOperationError("invalid_frame", "Invalid agent session target");
				const library = await this.options.sessionAgents();
				if (!library.some((agent) => agent.id === agentProfileId))
					throw new RemoteOperationError("not_found", "The selected agent is no longer available");
				const session = await this.createSession({ projectCwd, spaceId, agentProfileId });
				return { session, agentProfileId };
			}
			case "session.create": {
				const payload = asRecord(request.payload);
				const projectCwd =
					typeof payload.projectCwd === "string" && payload.projectCwd ? payload.projectCwd : undefined;
				const spaceId = typeof payload.spaceId === "string" ? payload.spaceId : undefined;
				return { session: await this.createSession({ projectCwd, spaceId }) };
			}
			case "session.open": {
				const handle = this.requireHandle(request.sessionId);
				await this.ensureOpen(handle, true);
				return { session: await this.summaryFor(handle), state: this.stateFor(handle) };
			}
			case "session.timeline":
			case "session.export": {
				const handle = this.requireHandle(request.sessionId);
				const runtime = this.options.runtime;
				const access = await runtime.resolveSessionAccess(handle.path);
				if (!access?.readHistory || this.handles.get(handle.key) !== handle)
					throw new RemoteOperationError("forbidden", "Session unavailable");
				const payload = asRecord(request.payload);
				if (request.method === "session.timeline")
					return conversationTimeline(toTranscript(this.readHistory(handle), "text"), payload);
				if (!deviceId) throw new RemoteOperationError("forbidden", "A paired phone is required");
				if (request.payload !== undefined && payload !== request.payload)
					throw new RemoteOperationError("invalid_frame", "Invalid export cursor");
				if (payload.format !== undefined && payload.format !== "html")
					throw new RemoteOperationError("invalid_frame", "Invalid export format");
				const html = payload.format === "html" ? this.options.exportHtml : undefined;
				if (payload.format === "html" && (!html || !this.options.deviceStatus(deviceId).sessionExportHtml))
					throw new RemoteOperationError("forbidden", "HTML export unavailable");
				const scope = JSON.stringify([handle.key, payload.format ?? "markdown"]);
				return this.exports.read(deviceId, scope, payload, () => {
					// A failed active read must never silently export an older file.
					const history = handle.sessionId
						? runtime.getFullHistory(handle.sessionId)
						: runtime.readSessionHistoryFromFile(handle.path).history;
					return html ? html(history) : conversationExport(toTranscript(history, "text"));
				});
			}
			case "session.history": {
				const handle = this.requireHandle(request.sessionId);
				const page = pageTranscript(this.historyFor(handle), asRecord(request.payload));
				return { entries: page.entries, hasMore: page.hasMore, state: this.stateFor(handle) };
			}
			case "session.prompt.recalled":
			case "session.prompt": {
				const handle = this.requireHandle(request.sessionId);
				if (this.changingHistory.has(handle.key)) throw new RemoteOperationError("busy", "Changing history", true);
				const payload = asRecord(request.payload);
				const text = typeof payload.text === "string" ? payload.text : "";
				if (!text.trim()) throw new RemoteOperationError("invalid_frame", "prompt text is required");
				const behavior = payload.streamingBehavior;
				if (behavior !== undefined && behavior !== "followUp" && behavior !== "steer") {
					throw new RemoteOperationError("invalid_frame", "Invalid streaming behavior");
				}
				const submit = (prepared: PromptRequest) =>
					this.prompt(handle, text, prepared, payload.attachments, behavior, payload.references);
				if (request.method === "session.prompt.recalled") {
					if (!deviceId || typeof payload.draftId !== "string" || !payload.draftId)
						throw new RemoteOperationError("invalid_frame", "A recalled draft is required");
					const access = await this.options.runtime.resolveSessionAccess(handle.path);
					if (!access?.readHistory || !access.resume)
						throw new RemoteOperationError("forbidden", "Read-only session");
					this.assertQueueAvailable(handle);
					return this.options.queueDrafts.send(
						{ deviceId, sessionKey: handle.key },
						payload.draftId,
						text,
						submit,
					);
				}
				if (payload.draftId !== undefined)
					throw new RemoteOperationError("invalid_frame", "Use the recalled prompt method");
				return submit(prepareRemotePrompt(text));
			}
			case "session.upload": {
				const handle = this.requireHandle(request.sessionId);
				return await this.upload(handle.key, asRecord(request.payload), deviceId);
			}
			case "model.list": {
				const handle = this.requireHandle(request.sessionId);
				const tracked = await this.ensureOpen(handle, false);
				return { models: this.modelOptions(tracked.sessionId) };
			}
			case "skill.list":
				return { skills: await this.options.listSkills(await this.skillScope(request.payload)) };
			case "session.configure": {
				const handle = this.requireHandle(request.sessionId);
				const tracked = await this.ensureOpen(handle, true);
				await this.configure(tracked.sessionId, asRecord(request.payload));
				const state = this.stateFor(handle);
				await this.emitState(handle.key, state);
				return { state };
			}
			case "session.rename": {
				const handle = this.requireHandle(request.sessionId);
				const payload = asRecord(request.payload);
				const title = typeof payload.title === "string" ? payload.title.trim().slice(0, MAX_TITLE_LENGTH) : "";
				if (!title) throw new RemoteOperationError("invalid_frame", "title is required");
				await this.options.sessionCommands.rename(handle.path, title);
				return { session: await this.summaryFor(handle) };
			}
			case "session.pin": {
				const handle = this.requireHandle(request.sessionId);
				this.options.pins.set(handle.path, asRecord(request.payload).pinned === true);
				return { session: await this.summaryFor(handle) };
			}
			case "session.delete": {
				const handle = this.requireHandle(request.sessionId);
				if (this.isRunning(handle)) {
					throw new RemoteOperationError("busy", "Finish or stop the current turn before deleting", true);
				}
				await this.options.sessionCommands.delete(handle.path);
				this.forget(handle);
				this.scheduleListRefresh();
				return { deleted: true };
			}
			case "session.respond": {
				const handle = this.requireHandle(request.sessionId);
				const payload = asRecord(request.payload);
				const requestId = typeof payload.requestId === "string" ? payload.requestId : "";
				if (!requestId) throw new RemoteOperationError("invalid_frame", "question requestId is required");
				if (!this.pendingQuestion(handle, requestId)) {
					throw new RemoteOperationError("not_found", "Question is no longer pending in this session");
				}
				const result = readQuestionResult(payload);
				if (!this.options.questions.answer(requestId, result)) {
					throw new RemoteOperationError("not_found", "Question request is no longer pending");
				}
				return { responded: true };
			}
			case "session.abort": {
				const handle = this.requireHandle(request.sessionId);
				if (handle.sessionId) await this.options.runtime.abort(handle.sessionId);
				return { aborted: true };
			}
			case "session.resume":
				return { resumed: true };
			case "diagnostics.snapshot":
				return this.diagnostics();
			case "file.manage": {
				const service = this.options.fileManagement;
				const handle = this.requireHandle(request.sessionId);
				const cwd = await this.sessionFileDirectory(handle);
				const checkPermission = () => {
					if (
						!deviceId ||
						this.options.deviceStatus(deviceId).fileManagement !== true ||
						handle.cwd !== cwd ||
						this.handles.get(handle.key) !== handle
					)
						throw new RemoteOperationError("forbidden", "File management unavailable");
				};
				if (!service) throw new RemoteOperationError("not_found", "File management unavailable");
				checkPermission();
				const result = await service.run(cwd, asRecord(request.payload), checkPermission);
				if (result.status === "changed") this.options.files.invalidate?.();
				return result;
			}
			case "file.references": {
				const service = this.options.fileReferences;
				if (!service) throw new RemoteOperationError("not_found", "File references unavailable");
				const { projectCwd, query } = asRecord(request.payload);
				if (request.sessionId !== undefined) {
					if (projectCwd !== undefined)
						throw new RemoteOperationError("invalid_frame", "Choose one reference scope");
					const handle = this.requireHandle(request.sessionId);
					const cwd = await this.sessionFileDirectory(handle);
					return service.search(cwd, query);
				}
				if (typeof projectCwd !== "string" || !projectCwd || this.options.isConversationCwd(projectCwd))
					throw new RemoteOperationError("invalid_frame", "Select a project");
				await this.requireKnownProject(projectCwd);
				return service.search(projectCwd, query);
			}
			case "file.edit":
			case "file.save":
			case "project.git.diff": {
				const handle = this.requireHandle(request.sessionId);
				const cwd = handle.cwd;
				const access = await this.options.runtime.resolveSessionAccess(handle.path);
				if (!access?.readHistory || handle.cwd !== cwd || this.handles.get(handle.key) !== handle)
					throw new RemoteOperationError("forbidden", "Session is not readable");
				const { path, text, version } = asRecord(request.payload);
				if (typeof path !== "string" || !isRemoteProjectPath(path))
					throw new RemoteOperationError("invalid_frame", "Expected a relative project path");
				if (request.method === "project.git.diff") {
					if (!this.options.gitDiff) throw new RemoteOperationError("not_found", "Git review unavailable");
					return await this.options.gitDiff(handle.cwd, path);
				}
				const editor = this.options.fileEditor;
				if (!editor || !access.resume) throw new RemoteOperationError("forbidden", "File editing unavailable");
				const checkPermission = () => {
					if (
						handle.cwd !== cwd ||
						!this.options.deviceStatus(deviceId).fileWrite ||
						this.handles.get(handle.key) !== handle
					) {
						throw new RemoteOperationError("forbidden", "File editing unavailable");
					}
				};
				checkPermission();
				if (request.method === "file.edit") return await editor.edit(handle.cwd, { path });
				const saved = await editor.save(handle.cwd, { path, text, version }, checkPermission);
				this.options.files.invalidate?.();
				return saved;
			}
			case "file.list":
				return await this.options.files.list(this.requireHandle(request.sessionId).cwd, request.payload);
			case "file.stat":
				return await this.options.files.stat(this.requireHandle(request.sessionId).cwd, request.payload);
			case "file.read":
				return await this.options.files.read(this.requireHandle(request.sessionId).cwd, request.payload);
			case "tool.result": {
				const handle = this.requireHandle(request.sessionId);
				const toolCallId = asRecord(request.payload).toolCallId;
				if (typeof toolCallId !== "string" || !toolCallId) {
					throw new RemoteOperationError("invalid_frame", "toolCallId is required");
				}
				return findToolResult(this.readHistory(handle), toolCallId);
			}
			case "action.run":
				if (!this.options.actions) throw new RemoteOperationError("not_found", "Action is not offered to phones");
				return runRemoteAction(this.options.actions, request.payload);
			case "plugin.views": {
				const snapshot = await this.requirePluginViews().snapshot();
				if (deviceId) this.pluginViewDevices.add(deviceId);
				return snapshot;
			}
			case "plugin.asset":
				return await this.requirePluginViews().asset(request.payload);
			case "plugin.call":
				return await this.requirePluginViews().call(request.payload);
			case "tool.call": {
				const handle = this.requireHandle(request.sessionId);
				const toolCallId = asRecord(request.payload).toolCallId;
				if (typeof toolCallId !== "string" || !toolCallId) {
					throw new RemoteOperationError("invalid_frame", "toolCallId is required");
				}
				return findToolCall(this.readHistory(handle), toolCallId);
			}
			case "automation.preview":
				this.requireAutomations();
				return previewAutomation(request.payload);
			case "automation.models":
				return { models: this.requireAutomations().models() };
			case "automation.list": {
				const automations = this.requireAutomations();
				const { watch } = asRecord(request.payload);
				if (watch !== undefined) {
					if (!deviceId) throw new RemoteOperationError("forbidden", "A paired phone is required");
					if (typeof watch !== "boolean") throw new RemoteOperationError("invalid_frame", "Invalid watch flag");
					// Subscribe before reading so a change during the fetch cannot be lost.
					if (watch) this.automationDevices.add(deviceId);
					else this.automationDevices.delete(deviceId);
				}
				return { tasks: await automations.list() };
			}
			case "automation.latest": {
				if (!deviceId) throw new RemoteOperationError("forbidden", "A paired phone is required");
				const id = automationId(asRecord(request.payload));
				return { session: await this.latestAutomationSession(id) };
			}
			case "automation.toggle": {
				const payload = asRecord(request.payload);
				const id = automationId(payload);
				if (typeof payload.enabled !== "boolean") {
					throw new RemoteOperationError("invalid_frame", "enabled must be a boolean");
				}
				return { task: await this.requireAutomations().toggle(id, payload.enabled) };
			}
			case "automation.run": {
				const payload = asRecord(request.payload);
				const id = automationId(payload);
				const revision = payload.updatedAt === undefined ? undefined : automationRevision(payload.updatedAt);
				await this.requireAutomations().runNow(id, revision);
				return { accepted: true };
			}
			case "automation.abort": {
				const payload = asRecord(request.payload);
				const { runId } = payload;
				if (typeof runId !== "string" || !runId.trim())
					throw new RemoteOperationError("invalid_frame", "An automation run is required");
				return { accepted: await this.requireAutomations().abort(automationId(payload), runId) };
			}
			case "automation.bind": {
				if (!deviceId) throw new RemoteOperationError("forbidden", "A paired phone is required");
				const automations = this.requireAutomations();
				const payload = asRecord(request.payload);
				const input = parseRemoteAutomation(payload);
				if (input.agentProfileId !== undefined)
					throw new RemoteOperationError("invalid_frame", "An existing conversation keeps its expert");
				if (!input.projectCwd || payload.sessionPath !== undefined)
					throw new RemoteOperationError("invalid_frame", "An explicit project and session ID are required");
				const binding = await this.automationBinding(this.requireHandle(request.sessionId), input.projectCwd);
				return { task: await automations.create(input, binding) };
			}
			case "automation.dedicate":
			case "automation.create": {
				const automations = this.requireAutomations();
				const payload = asRecord(request.payload);
				const dedicated = request.method === "automation.dedicate";
				if (!deviceId && (dedicated || payload.agentProfileId !== undefined))
					throw new RemoteOperationError("forbidden", "A paired phone is required");
				if (
					dedicated &&
					(request.sessionId !== undefined ||
						payload.sessionId !== undefined ||
						payload.sessionPath !== undefined ||
						payload.boundSessionId !== undefined ||
						payload.runTarget !== undefined)
				)
					throw new RemoteOperationError("invalid_frame", "A dedicated task must start without a conversation");
				const input = parseRemoteAutomation(payload);
				await this.requireKnownProject(input.projectCwd);
				const binding = dedicated ? { projectCwd: input.projectCwd, sessionPath: null } : undefined;
				return { task: await automations.create(input, binding) };
			}
			case "automation.retarget":
			case "automation.update": {
				const automations = this.requireAutomations();
				const payload = asRecord(request.payload);
				const retarget = request.method === "automation.retarget";
				if (!deviceId && (retarget || payload.agentProfileId !== undefined))
					throw new RemoteOperationError("forbidden", "A paired phone is required");
				const input = parseAutomationUpdate(payload);
				let target: AutomationRunTarget | undefined;
				if (retarget) {
					target = await this.automationTarget(payload, request.sessionId, input.projectCwd);
				} else {
					await this.requireKnownProject(input.projectCwd ?? undefined);
				}
				const task = await automations.update(input, target);
				return task ? { task } : { conflict: true };
			}
			case "automation.project.history":
			case "automation.history": {
				const payload = asRecord(request.payload);
				const { before } = payload;
				if (before !== undefined && (typeof before !== "string" || !before.trim()))
					throw new RemoteOperationError("invalid_frame", "Invalid history cursor");
				if (request.method === "automation.project.history") {
					if (!deviceId) throw new RemoteOperationError("forbidden", "A paired phone is required");
					const { projectCwd } = payload;
					if (
						typeof projectCwd !== "string" ||
						!projectCwd.trim() ||
						"id" in payload ||
						request.sessionId !== undefined
					) {
						throw new RemoteOperationError("invalid_frame", "Expected a single project for automation history");
					}
					await this.requireKnownProject(projectCwd);
					return this.requireAutomations().projectHistory(projectCwd, before);
				}
				return this.requireAutomations().history(automationId(payload), before);
			}
			case "automation.delete": {
				const payload = asRecord(request.payload);
				const id = automationId(payload);
				await this.requireAutomations().delete(id);
				return { deleted: true };
			}
			case "memory.read": {
				const cwd = await this.skillScope(request.payload);
				return await this.requireMemory().read(cwd);
			}
			case "memory.write": {
				const payload = asRecord(request.payload);
				const scope = payload.scope;
				if (scope !== "user" && scope !== "project") {
					throw new RemoteOperationError("invalid_frame", "scope must be user or project");
				}
				if (typeof payload.content !== "string") {
					throw new RemoteOperationError("invalid_frame", "content must be a string");
				}
				const cwd = scope === "project" ? await this.skillScope(payload) : undefined;
				if (scope === "project" && !cwd) {
					throw new RemoteOperationError("invalid_frame", "valid project cwd is required");
				}
				await this.requireMemory().write(scope, payload.content, cwd);
				return { saved: true };
			}
			case "resource.list":
				return await this.listResources(request.payload);
			case "session.terminal": {
				const { terminals, runtime } = this.options;
				if (!terminals || !deviceId || !this.started || !this.options.deviceStatus(deviceId).sessionTerminal)
					throw new RemoteOperationError("forbidden", "Terminal unavailable");
				const handle = this.requireHandle(request.sessionId);
				const { key, cwd, path } = handle;
				return terminals.handle(request.payload, {
					deviceId,
					sessionKey: key,
					cwd,
					available: () =>
						this.started &&
						this.options.deviceStatus(deviceId).sessionTerminal === true &&
						this.handles.get(key) === handle &&
						handle.path === path &&
						handle.cwd === cwd,
					access: async () => {
						const access = await runtime.resolveSessionAccess(path);
						return access?.readHistory === true && access.resume;
					},
				});
			}
			case "session.diagnostics": {
				if (!deviceId || !this.started || !this.options.deviceStatus(deviceId).sessionDiagnostics)
					throw new RemoteOperationError("forbidden", "Diagnostics unavailable");
				const options = asRecord(request.payload);
				if (request.payload !== options || Object.keys(options).length)
					throw new RemoteOperationError("invalid_frame", "Unexpected diagnostics options");
				const handle = this.requireHandle(request.sessionId);
				const { runtime } = this.options;
				const access = await runtime.resolveSessionAccess(handle.path);
				if (!access?.readHistory || this.handles.get(handle.key) !== handle)
					throw new RemoteOperationError("forbidden", "Session unavailable");
				const id = handle.sessionId;
				const agents =
					id && runtime.invokeSessionExtension && runtime.getSessionPath(id) === handle.path
						? await runtime
								.invokeSessionExtension(id, CODING_AGENT_SUBAGENTS_READ, undefined)
								.catch(() => undefined)
						: undefined;
				if (!this.started || this.handles.get(handle.key) !== handle || id !== handle.sessionId)
					throw new RemoteOperationError("not_found", "Session changed");
				return sessionDiagnostics(
					id ? runtime.getFullHistory(id) : runtime.readSessionHistoryFromFile(handle.path).history,
					agents,
				);
			}
			case "session.activity": {
				const handle = this.requireHandle(request.sessionId);
				return await this.readSessionActivity(handle);
			}
			case "session.task.output": {
				if (!deviceId) throw new RemoteOperationError("forbidden", "A paired phone is required");
				const handle = this.requireHandle(request.sessionId);
				const runtime = this.options.runtime;
				const access = await runtime.resolveSessionAccess(handle.path);
				if (!access?.readHistory) throw new RemoteOperationError("forbidden", "Session unavailable");
				const payload = asRecord(request.payload);
				const taskId = taskOutputId(payload.taskId);
				const sessionId = this.pendingReview(handle)?.sessionId ?? handle.sessionId;
				const missing = new RemoteOperationError("not_found", "Command no longer available");
				if (!sessionId || !runtime.invokeSessionExtension || runtime.getSessionPath(sessionId) !== handle.path)
					throw missing;
				const tasks = await runtime.invokeSessionExtension(
					sessionId,
					CODING_AGENT_BACKGROUND_TASKS_READ,
					undefined,
				);
				const task = tasks.find((item) => item.id === taskId);
				if (!task) throw missing;
				return this.taskOutputs.read(deviceId, sessionId, task, payload, () =>
					runtime.invokeSessionExtension!(sessionId, CODING_AGENT_BACKGROUND_TASK_OUTPUT_READ, { taskId }),
				);
			}
			case "session.activity.action": {
				const handle = this.requireHandle(request.sessionId);
				const tracked = await this.ensureOpen(handle, true);
				return await this.runActivityAction(tracked.sessionId, asRecord(request.payload));
			}
			case "session.plan.respond": {
				const handle = this.requireHandle(request.sessionId);
				if (!this.options.planReviews) {
					throw new RemoteOperationError("not_found", "Plan review is not available on this desktop");
				}
				const payload = asRecord(request.payload);
				const requestId = typeof payload.requestId === "string" ? payload.requestId.trim() : "";
				const decision = payload.decision as RemotePlanReviewDecision;
				if (!requestId || (decision !== "approve" && decision !== "revise" && decision !== "cancelled")) {
					throw new RemoteOperationError("invalid_frame", "requestId and valid decision are required");
				}
				if (this.pendingReview(handle)?.requestId !== requestId) {
					throw new RemoteOperationError("not_found", "Plan is no longer pending in this session");
				}
				const feedback = typeof payload.feedback === "string" ? payload.feedback : undefined;
				const plan = typeof payload.plan === "string" ? payload.plan : undefined;
				this.options.planReviews.respond(requestId, {
					decision,
					...(feedback !== undefined ? { feedback } : {}),
					...(plan !== undefined ? { plan } : {}),
				});
				return { responded: true };
			}
			case "session.retry": {
				const handle = this.requireHandle(request.sessionId);
				if (!this.options.runtime.retry) {
					throw new RemoteOperationError("not_found", "Session retry is not available on this desktop");
				}
				const tracked = await this.ensureOpen(handle, true);
				await this.options.runtime.retry(tracked.sessionId);
				return { accepted: true };
			}
			case "session.compact": {
				const handle = this.requireHandle(request.sessionId);
				if (!this.options.runtime.queueSessionContextCompaction) {
					throw new RemoteOperationError("not_found", "Context compaction is not available on this desktop");
				}
				const tracked = await this.ensureOpen(handle, true);
				const result = await this.options.runtime.queueSessionContextCompaction(tracked.sessionId);
				const queued =
					typeof result === "boolean"
						? result
						: typeof result === "object" && result !== null && "status" in result
							? (result as { status?: unknown }).status === "queued"
							: true;
				return { queued };
			}
			case "knowledge.records": {
				const kb = this.requireKnowledge();
				if (!kb.records) throw new RemoteOperationError("not_found", "Processing records are unavailable");
				const payload = request.payload;
				if (payload !== undefined && (typeof payload !== "object" || payload === null || Array.isArray(payload)))
					throw new RemoteOperationError("invalid_frame", "Invalid processing request");
				const id = payload && "id" in payload ? payload.id : undefined;
				if (id !== undefined && (typeof id !== "string" || !/^[a-f0-9]{24}$/.test(id)))
					throw new RemoteOperationError("invalid_frame", "Invalid processing record");
				return kb.records(id);
			}
			case "knowledge.list":
				return await this.requireKnowledge().list();
			case "knowledge.dir": {
				const payload = asRecord(request.payload);
				const kbId = typeof payload.kbId === "string" ? payload.kbId.trim() : "";
				if (!kbId) throw new RemoteOperationError("invalid_frame", "kbId is required");
				const relPath = typeof payload.relPath === "string" ? payload.relPath : "";
				return await this.requireKnowledge().listDir(kbId, relPath);
			}
			case "knowledge.scan":
				return await this.requireKnowledge().scanNow();
			case "knowledge.retry": {
				const kb = this.requireKnowledge();
				if (!kb.retryFailed) {
					throw new RemoteOperationError("not_found", "Knowledge retry is not available on this desktop");
				}
				return await kb.retryFailed();
			}
			case "knowledge.create": {
				const name =
					typeof asRecord(request.payload).name === "string"
						? (asRecord(request.payload).name as string).trim()
						: "";
				if (!name) throw new RemoteOperationError("invalid_frame", "knowledge base name is required");
				await this.requireKnowledge().createBase(name);
				return { created: true };
			}
			case "knowledge.rename": {
				const kb = this.requireKnowledge();
				if (!kb.renameTarget) {
					throw new RemoteOperationError("not_found", "Knowledge rename is not available on this desktop");
				}
				const payload = asRecord(request.payload);
				const kbId = typeof payload.kbId === "string" ? payload.kbId.trim() : "";
				const newName = typeof payload.newName === "string" ? payload.newName.trim() : "";
				if (!kbId || !newName || newName.includes("/") || newName.includes("\\")) {
					throw new RemoteOperationError("invalid_frame", "valid kbId and newName are required");
				}
				const relPath =
					typeof payload.relPath === "string" && payload.relPath.trim() ? payload.relPath.trim() : undefined;
				await kb.renameTarget(kbId, newName, relPath);
				return { renamed: true };
			}
			case "knowledge.upload": {
				const kb = this.requireKnowledge();
				if (!kb.uploadFile) {
					throw new RemoteOperationError("not_found", "Knowledge upload is not available on this desktop");
				}
				const payload = asRecord(request.payload);
				const kbId = typeof payload.kbId === "string" ? payload.kbId.trim() : "";
				const rawName = typeof payload.name === "string" ? payload.name.trim() : "";
				const name = rawName.split(/[\\/]/).pop()?.trim() ?? "";
				if (!kbId || !name || name === "." || name === "..") {
					throw new RemoteOperationError("invalid_frame", "kbId, safe filename, and data are required");
				}
				const bytes = this.chunks.accept(payload, deviceId, ["knowledge", kbId, name]);
				if (!Buffer.isBuffer(bytes)) return bytes;
				await kb.uploadFile(kbId, name, bytes);
				return { uploaded: true };
			}
			case "knowledge.batch": {
				const kb = this.requireKnowledge();
				if (!kb.batch) throw new RemoteOperationError("not_found", "Knowledge batch actions unavailable");
				return kb.batch(asRecord(request.payload));
			}
			case "knowledge.delete": {
				const payload = asRecord(request.payload);
				const kbId = typeof payload.kbId === "string" ? payload.kbId.trim() : "";
				if (!kbId) throw new RemoteOperationError("invalid_frame", "kbId is required");
				const relPath =
					typeof payload.relPath === "string" && payload.relPath.trim() ? payload.relPath.trim() : undefined;
				await this.requireKnowledge().deleteTarget(kbId, relPath);
				return { deleted: true };
			}
			case "knowledge.read": {
				const payload = asRecord(request.payload);
				const kbId = typeof payload.kbId === "string" ? payload.kbId.trim() : "";
				const relPath = typeof payload.relPath === "string" ? payload.relPath.trim() : "";
				if (!kbId || !relPath) throw new RemoteOperationError("invalid_frame", "kbId and relPath are required");
				return await this.requireKnowledge().readFile(
					kbId,
					relPath,
					payload.wiki === true,
					knowledgeRange(payload),
				);
			}
			case "team.catalog":
				return await this.requireTeams().catalog();
			case "team.manage": {
				const teams = this.requireTeams();
				if (!teams.manage) throw new RemoteOperationError("not_found", "Team management is unavailable");
				return teams.manage(request.payload);
			}
			case "team.session.upload": {
				const sessionId = request.sessionId?.trim();
				if (!sessionId || !deviceId) throw new RemoteOperationError("invalid_frame", "Team session is required");
				const payload = asRecord(request.payload);
				// Check the session on the first chunk, not on every frame of a large file.
				if (asRecord(payload.chunk).transferId === undefined) await this.requireTeams().getSession(sessionId);
				return this.upload(JSON.stringify(["team", deviceId, sessionId]), payload, deviceId);
			}
			case "team.members.update": {
				const teams = this.requireTeams();
				if (!teams.updateMembers) throw new RemoteOperationError("not_found", "Team editing is unavailable");
				return teams.updateMembers(request.payload);
			}
			case "team.session.get": {
				const payload = asRecord(request.payload);
				const sessionId = typeof payload.sessionId === "string" ? payload.sessionId.trim() : "";
				if (!sessionId) throw new RemoteOperationError("invalid_frame", "sessionId is required");
				const coord =
					typeof payload.coordinationSessionPath === "string" && payload.coordinationSessionPath.trim()
						? payload.coordinationSessionPath.trim()
						: undefined;
				return await this.requireTeams().getSession(sessionId, coord);
			}
			case "team.session.create": {
				const teamId =
					typeof asRecord(request.payload).teamId === "string"
						? (asRecord(request.payload).teamId as string).trim()
						: "";
				if (!teamId) throw new RemoteOperationError("invalid_frame", "teamId is required");
				return await this.requireTeams().createSession(teamId);
			}
			case "team.session.send": {
				const payload = asRecord(request.payload);
				const sessionId = typeof payload.sessionId === "string" ? payload.sessionId.trim() : "";
				const text = typeof payload.text === "string" ? payload.text.trim() : "";
				if (
					!sessionId ||
					typeof payload.text !== "string" ||
					(!text && !(Array.isArray(payload.attachments) && payload.attachments.length > 0))
				)
					throw new RemoteOperationError("invalid_frame", "Team session and message are required");
				if (
					payload.attachments !== undefined &&
					(!deviceId ||
						!Array.isArray(payload.attachments) ||
						new Set(payload.attachments).size !== payload.attachments.length)
				)
					throw new RemoteOperationError("invalid_frame", "Invalid team attachments");
				const targetMemberIds = Array.isArray(payload.targetMemberIds)
					? payload.targetMemberIds.filter((id): id is string => typeof id === "string" && id.trim().length > 0)
					: undefined;
				const memberMentions = readRemoteTeamMessageMentions(payload.memberMentions);
				const attachments = this.takeUploads(JSON.stringify(["team", deviceId, sessionId]), payload.attachments);
				if (memberMentions?.length) {
					await this.requireTeams().sendMessage(sessionId, text, targetMemberIds, attachments, memberMentions);
				} else {
					await this.requireTeams().sendMessage(sessionId, text, targetMemberIds, attachments);
				}
				return { accepted: true };
			}
			case "team.session.abort": {
				const sessionId =
					typeof asRecord(request.payload).sessionId === "string"
						? (asRecord(request.payload).sessionId as string).trim()
						: "";
				if (!sessionId) throw new RemoteOperationError("invalid_frame", "sessionId is required");
				await this.requireTeams().abortSession(sessionId);
				return { aborted: true };
			}
			case "team.session.rename": {
				const teams = this.requireTeams();
				if (!teams.renameSession) {
					throw new RemoteOperationError("not_found", "Team session rename is not available on this desktop");
				}
				const payload = asRecord(request.payload);
				const sessionId = typeof payload.sessionId === "string" ? payload.sessionId.trim() : "";
				const title = typeof payload.title === "string" ? payload.title.trim().slice(0, MAX_TITLE_LENGTH) : "";
				if (!sessionId || !title) {
					throw new RemoteOperationError("invalid_frame", "sessionId and title are required");
				}
				const coord =
					typeof payload.coordinationSessionPath === "string" && payload.coordinationSessionPath.trim()
						? payload.coordinationSessionPath.trim()
						: undefined;
				await teams.renameSession(sessionId, title, coord);
				return { renamed: true };
			}
			case "team.session.delete": {
				const teams = this.requireTeams();
				if (!teams.deleteSession) {
					throw new RemoteOperationError("not_found", "Team session delete is not available on this desktop");
				}
				const payload = asRecord(request.payload);
				const sessionId = typeof payload.sessionId === "string" ? payload.sessionId.trim() : "";
				if (!sessionId) throw new RemoteOperationError("invalid_frame", "sessionId is required");
				const coord =
					typeof payload.coordinationSessionPath === "string" && payload.coordinationSessionPath.trim()
						? payload.coordinationSessionPath.trim()
						: undefined;
				await teams.deleteSession(sessionId, coord);
				return { deleted: true };
			}
			case "batch.create": {
				if (!deviceId && asRecord(request.payload).configuration !== undefined)
					throw new RemoteOperationError("forbidden", "A paired phone is required");
				const batch = this.requireBatchTasks();
				if (!batch.createProject) throw new RemoteOperationError("not_found", "Batch creation is unavailable");
				const input = readBatchCreate(asRecord(request.payload), await this.batchSources());
				return batch.createProject(input);
			}
			case "batch.options": {
				if (!deviceId) throw new RemoteOperationError("forbidden", "A paired phone is required");
				const batch = this.requireBatchTasks();
				if (!batch.options) throw new RemoteOperationError("not_found", "Batch options are unavailable");
				const payload = asRecord(request.payload);
				return batch.options(
					Object.keys(payload).length ? readBatchRevision(payload) : undefined,
					await this.batchSources(),
				);
			}
			case "batch.update": {
				if (!deviceId) throw new RemoteOperationError("forbidden", "A paired phone is required");
				const batch = this.requireBatchTasks();
				if (!batch.updateProject) throw new RemoteOperationError("not_found", "Batch editing is unavailable");
				return batch.updateProject(readBatchUpdate(asRecord(request.payload), await this.batchSources()));
			}
			case "batch.recover": {
				if (!deviceId) throw new RemoteOperationError("forbidden", "A paired phone is required");
				const batch = this.requireBatchTasks();
				if (!batch.recover) throw new RemoteOperationError("not_found", "Batch recovery is unavailable");
				return batch.recover(readBatchRecovery(asRecord(request.payload)));
			}
			case "batch.list":
				return { projects: await this.requireBatchTasks().listProjects() };
			case "batch.action": {
				const payload = asRecord(request.payload);
				const action = payload.action;
				const projectId = typeof payload.projectId === "string" ? payload.projectId.trim() : "";
				const allowed: readonly RemoteBatchAction[] = [
					"start_project",
					"stop_project",
					"reset_project",
					"run_task",
					"retry_task",
					"stop_task",
					"resume_task",
					"delete_task",
					"delete_project",
				];
				if (typeof action !== "string" || !allowed.includes(action as RemoteBatchAction) || !projectId) {
					throw new RemoteOperationError("invalid_frame", "valid action and projectId are required");
				}
				const taskId =
					typeof payload.taskId === "string" && payload.taskId.trim() ? payload.taskId.trim() : undefined;
				if (
					(action === "run_task" ||
						action === "retry_task" ||
						action === "stop_task" ||
						action === "resume_task" ||
						action === "delete_task") &&
					!taskId
				) {
					throw new RemoteOperationError("invalid_frame", "taskId is required for task actions");
				}
				await this.requireBatchTasks().runAction(action as RemoteBatchAction, projectId, taskId);
				return { ok: true };
			}
			case "session.archive": {
				const payload = asRecord(request.payload);
				const archived = payload.archived === true;
				const archives = this.options.archives;
				if (!archives?.set) throw new RemoteOperationError("not_found", "Session archiving is not available");
				const rawPath = typeof payload.path === "string" && payload.path.trim() ? payload.path.trim() : undefined;
				if (!archived && rawPath) {
					archives.set(rawPath, false);
					this.summariesCache = undefined;
					this.scheduleListRefresh();
					return { archived: false };
				}
				const handle = this.requireHandle(request.sessionId);
				const title = (await this.summaryFor(handle)).title || undefined;
				archives.set(handle.path, archived, title);
				this.summariesCache = undefined;
				this.scheduleListRefresh();
				return { archived };
			}
			case "session.archived.list": {
				const archives = this.options.archives;
				if (!archives) return { sessions: [] };
				const projects = await this.options.listProjects().catch(() => []);
				const rows: RemoteArchivedSession[] = [];
				for (const [sessionPath, entry] of archives.list()) {
					const rec = asRecord(entry);
					const matchedProject = projects.find((p) => sessionPath.startsWith(p.cwd));
					const isConv = sessionPath.startsWith(this.options.conversationCwd);
					rows.push({
						id: keyForPath(sessionPath),
						path: sessionPath,
						title:
							typeof rec.title === "string" && rec.title.trim()
								? rec.title.trim()
								: (sessionPath.split(/[\\/]/).pop() ?? sessionPath),
						projectCwd: matchedProject?.cwd ?? (isConv ? this.options.conversationCwd : ""),
						projectName: matchedProject?.name ?? (isConv ? this.options.conversationLabel : ""),
						archivedAt: typeof rec.archivedAt === "number" ? rec.archivedAt : 0,
					});
				}
				rows.sort((a, b) => b.archivedAt - a.archivedAt);
				return { sessions: rows };
			}
			case "session.space": {
				const handle = this.requireHandle(request.sessionId);
				if (!this.options.spaces) throw new RemoteOperationError("not_found", "Workspaces are not available");
				const rawSpace = asRecord(request.payload).spaceId;
				const spaceId =
					typeof rawSpace === "string" && rawSpace.trim() && rawSpace !== MAIN_SPACE ? rawSpace.trim() : null;
				if (spaceId) {
					const catalog = await this.loadSpaces();
					if (!this.spaceIdOf(catalog, spaceId)) {
						throw new RemoteOperationError("not_found", "Workspace was not found");
					}
					await this.options.spaces.assignConversation(handle.path, spaceId);
				} else if (this.options.spaces.removeConversation) {
					await this.options.spaces.removeConversation(handle.path);
				}
				this.summariesCache = undefined;
				this.scheduleListRefresh();
				return { spaceId };
			}
			case "space.create": {
				if (!this.options.spaces?.create) {
					throw new RemoteOperationError("not_found", "Workspace creation is not available");
				}
				const payload = asRecord(request.payload);
				const name = typeof payload.name === "string" ? payload.name.trim().slice(0, MAX_TITLE_LENGTH) : "";
				if (!name) throw new RemoteOperationError("invalid_frame", "space name is required");
				const rawIcon = asRecord(payload.icon);
				const icon: { readonly kind: "solar" | "emoji"; readonly value: string } | undefined =
					(rawIcon.kind === "solar" || rawIcon.kind === "emoji") &&
					typeof rawIcon.value === "string" &&
					rawIcon.value
						? { kind: rawIcon.kind, value: rawIcon.value }
						: undefined;
				const space = await this.options.spaces.create(name, icon);
				this.summariesCache = undefined;
				this.scheduleListRefresh();
				return { space };
			}
			case "space.rename": {
				if (!this.options.spaces?.rename) {
					throw new RemoteOperationError("not_found", "Workspace rename is not available");
				}
				const payload = asRecord(request.payload);
				const id = typeof payload.id === "string" ? payload.id.trim() : "";
				const name = typeof payload.name === "string" ? payload.name.trim().slice(0, MAX_TITLE_LENGTH) : "";
				if (!id || id === MAIN_SPACE || !name) {
					throw new RemoteOperationError("invalid_frame", "valid space id and name are required");
				}
				await this.options.spaces.rename(id, name);
				this.summariesCache = undefined;
				this.scheduleListRefresh();
				return { renamed: true };
			}
			case "space.delete": {
				if (!this.options.spaces?.delete) {
					throw new RemoteOperationError("not_found", "Workspace deletion is not available");
				}
				const id =
					typeof asRecord(request.payload).id === "string" ? (asRecord(request.payload).id as string).trim() : "";
				if (!id || id === MAIN_SPACE) {
					throw new RemoteOperationError("invalid_frame", "valid space id is required");
				}
				await this.options.spaces.delete(id);
				this.summariesCache = undefined;
				this.scheduleListRefresh();
				return { deleted: true };
			}
			case "skill.uninstall": {
				const name =
					typeof asRecord(request.payload).name === "string"
						? (asRecord(request.payload).name as string).trim()
						: "";
				if (!name) throw new RemoteOperationError("invalid_frame", "skill name is required");
				if (!this.options.uninstallSkill) {
					throw new RemoteOperationError("not_found", "Skill uninstall is not available on this desktop");
				}
				await this.options.uninstallSkill(name);
				return { uninstalled: true };
			}
			case "skill.toggle": {
				const name =
					typeof asRecord(request.payload).name === "string"
						? (asRecord(request.payload).name as string).trim()
						: "";
				if (!name) throw new RemoteOperationError("invalid_frame", "skill name is required");
				if (!this.options.toggleSkill) {
					throw new RemoteOperationError("not_found", "Skill toggle is not available on this desktop");
				}
				return await this.options.toggleSkill(name);
			}
			case "skill.install": {
				const slug =
					typeof asRecord(request.payload).slug === "string"
						? (asRecord(request.payload).slug as string).trim()
						: "";
				if (!slug) throw new RemoteOperationError("invalid_frame", "skill slug is required");
				if (!this.options.installSkill) {
					throw new RemoteOperationError("not_found", "Skill install is not available on this desktop");
				}
				await this.options.installSkill(slug);
				return { installed: true };
			}
			case "project.git.status": {
				if (!this.options.gitStatus) {
					throw new RemoteOperationError("not_found", "Git status is not available on this desktop");
				}
				const cwd = request.sessionId
					? this.requireHandle(request.sessionId).cwd
					: await this.skillScope(request.payload);
				if (!cwd) {
					return { isRepo: false, entries: [] };
				}
				return await this.options.gitStatus(cwd);
			}
		}
	}

	private requireKnowledge(): RemoteMirrorKnowledge {
		if (!this.options.knowledge) {
			throw new RemoteOperationError("not_found", "Knowledge base is not available on this desktop");
		}
		return this.options.knowledge;
	}

	private requireTeams(): RemoteMirrorTeams {
		if (!this.options.teams) {
			throw new RemoteOperationError("not_found", "Agent teams are not available on this desktop");
		}
		return this.options.teams;
	}

	private async batchSources(): Promise<ReadonlySet<string>> {
		const projects = await this.options.listProjects();
		return new Set(projects.map(({ cwd }) => cwd).filter((cwd) => !this.options.isConversationCwd(cwd)));
	}

	private requireBatchTasks(): RemoteMirrorBatchTasks {
		if (!this.options.batchTasks) {
			throw new RemoteOperationError("not_found", "Batch tasks are not available on this desktop");
		}
		return this.options.batchTasks;
	}

	private async listResources(
		payload: unknown,
	): Promise<{ items: Awaited<ReturnType<typeof collectRemoteResources>> }> {
		const request = readResourceListRequest(payload);
		const sessions = await this.listSessions();
		// Resource discovery scans only the most recent conversations, regardless of pins or pending reviews.
		const refs = [...sessions]
			.sort((a, b) => b.updatedAt - a.updatedAt)
			.flatMap((summary) => {
				const handle = this.handles.get(summary.id);
				return handle ? [{ summary, cwd: handle.cwd }] : [];
			});
		const items = await collectRemoteResources(
			refs,
			(ref) => {
				const handle = this.handles.get(ref.summary.id);
				return handle ? this.readHistory(handle) : [];
			},
			async (cwd, path) => {
				const { file } = await this.options.files.stat(cwd, { path });
				return file;
			},
			{ request },
		);
		return { items };
	}

	private requirePluginViews(): NonNullable<DesktopRemoteMirrorOptions["pluginViews"]> {
		if (!this.options.pluginViews) throw new RemoteOperationError("not_found", "Plugin views are not available");
		return this.options.pluginViews;
	}

	private requireAutomations(): RemoteMirrorAutomations {
		if (!this.options.automations) {
			throw new RemoteOperationError("not_found", "Automations are not available on this desktop");
		}
		return this.options.automations;
	}

	private requireMemory(): RemoteMirrorMemory {
		if (!this.options.memory) {
			throw new RemoteOperationError("not_found", "Memory is not available on this desktop");
		}
		return this.options.memory;
	}

	/** A completed run emits both record.updated and tasks.changed. Never send their contents. */
	private scheduleAutomationChange(): void {
		if (!this.automationDevices.size || this.automationTimer) return;
		this.automationTimer = setTimeout(() => {
			this.automationTimer = undefined;
			for (const id of this.automationDevices) {
				void this.options.emitTo(id, "automation.changed").catch((error: unknown) => {
					log.debug("remote automation change delivery failed", { error: describe(error) });
				});
			}
		}, this.coalesceMs);
	}

	private async emitPluginViews(): Promise<void> {
		if (this.pluginViewDevices.size === 0) return;
		try {
			const snapshot = await this.requirePluginViews().snapshot();
			for (const deviceId of [...this.pluginViewDevices]) {
				await this.options.emitTo(deviceId, "plugin.views", snapshot);
			}
		} catch (error) {
			log.debug("remote plugin views push failed", { error: describe(error) });
		}
	}

	diagnostics(): RemoteDiagnosticsSnapshot {
		return {
			...this.options.deviceStatus(),
			liveSessionCount: this.tracked.size,
			...(this.options.hardware?.() ?? {}),
		};
	}

	// ---- catalog ----

	/**
	 * The phone names a project by its cwd. Only the desktop's own projects may
	 * scope the lookup, so a phone cannot make the desktop scan arbitrary paths;
	 * anything else, the conversation root included, gets global skills.
	 */
	private async skillScope(payload: unknown): Promise<string | undefined> {
		const cwd = asRecord(payload).cwd;
		if (typeof cwd !== "string" || !cwd.trim()) return undefined;
		const projects = await this.options.listProjects();
		return projects.some((project) => project.cwd === cwd) ? cwd : undefined;
	}

	/** Never throws: a broken workspace file must not take the project list down with it. */
	private async loadSpaces(): Promise<SpaceCatalog> {
		if (!this.options.spaces) return NO_SPACES;
		try {
			const data = await this.options.spaces.read();
			const spaces = data.spaces.flatMap((space): RemoteSpace[] =>
				(space.icon.kind === "solar" || space.icon.kind === "emoji") && space.id !== MAIN_SPACE
					? [{ id: space.id, name: space.name, icon: { kind: space.icon.kind, value: space.icon.value } }]
					: [],
			);
			return spaces.length === 0
				? NO_SPACES
				: { spaces, projects: data.projects, conversations: data.conversations };
		} catch (error) {
			log.debug("remote mirror could not read workspaces", { error: describe(error) });
			return NO_SPACES;
		}
	}

	/** The custom workspace a membership names, or undefined for main and for ids that no longer exist. */
	private spaceIdOf(catalog: SpaceCatalog, membership: string | undefined): string | undefined {
		return membership !== undefined && catalog.spaces.some((space) => space.id === membership)
			? membership
			: undefined;
	}

	/** A conversation's own membership, or its project's. */
	private spaceIdFor(catalog: SpaceCatalog, handle: SessionHandle): string | undefined {
		const membership =
			handle.projectCwd === this.options.conversationCwd
				? catalog.conversations[handle.path]
				: catalog.projects[handle.projectCwd];
		return this.spaceIdOf(catalog, membership);
	}

	private async latestAutomationSession(id: string): Promise<RemoteSessionSummary | null> {
		const candidates = await this.requireAutomations().sessionCandidates(id);
		if (!candidates.length) return null;
		// A previously loaded handle may now point to an archived chat or a removed worktree.
		const { sessions, complete } = await this.refreshSessionSummaries();
		const visible = new Map(sessions.map((row) => [row.id, row]));
		for (const key of candidates) {
			const row = visible.get(key);
			if (!row?.canBindAutomation) continue;
			const handle = this.handles.get(key);
			if (!handle) continue;
			const access = await this.options.runtime.resolveSessionAccess(handle.path);
			if (access?.readHistory && access.resume && this.handles.get(key) === handle) return row;
		}
		if (!complete)
			throw new RemoteOperationError("internal_error", "Could not check all scheduled conversations", true);
		return null;
	}

	private async automationTarget(
		payload: Record<string, unknown>,
		sessionId: string | undefined,
		projectCwd: string | null | undefined,
	): Promise<AutomationRunTarget> {
		if (
			!projectCwd ||
			payload.sessionId !== undefined ||
			payload.sessionPath !== undefined ||
			payload.boundSessionId !== undefined ||
			payload.runTarget !== undefined
		)
			throw new RemoteOperationError("invalid_frame", "An explicit project and a valid target are required");
		if (payload.target === "existing") {
			if (!sessionId || payload.agentProfileId !== undefined)
				throw new RemoteOperationError(
					"invalid_frame",
					"Choose an existing conversation without overriding its expert",
				);
			const binding = await this.automationBinding(this.requireHandle(sessionId), projectCwd);
			return { mode: "same-session", ...binding };
		}
		if (sessionId !== undefined || (payload.target !== "fresh" && payload.target !== "dedicated"))
			throw new RemoteOperationError("invalid_frame", "Invalid automation target");
		await this.requireKnownProject(projectCwd);
		return payload.target === "fresh"
			? { mode: "new-session", projectCwd }
			: { mode: "same-session", projectCwd, sessionPath: null };
	}

	private async automationBinding(handle: SessionHandle, projectCwd: string): Promise<AutomationBinding> {
		const denied = new RemoteOperationError("forbidden", "This session cannot be used for scheduled tasks");
		if (projectCwd !== handle.projectCwd) throw denied;
		await this.requireKnownProject(projectCwd);
		// Do not trust the phone's potentially stale list, or a handle retained after removal.
		const { path } = handle;
		const entries = await this.options.conversations.listSessions(projectCwd);
		const entry = entries.find((item) => item.path === path);
		if (!entry) throw new RemoteOperationError("not_found", "Desktop session was not found");
		const access = await this.options.runtime.resolveSessionAccess(path);
		if (
			this.handles.get(handle.key) !== handle ||
			handle.path !== path ||
			handle.projectCwd !== projectCwd ||
			!entry.access.readHistory ||
			!entry.access.resume ||
			!access?.readHistory ||
			!access.resume ||
			this.options.archives?.list().has(path) ||
			this.options.worktrees?.label(entry.cwd)?.removed
		)
			throw denied;
		return { projectCwd, sessionPath: path };
	}

	private async requireKnownProject(cwd: string | undefined): Promise<void> {
		if (cwd === undefined || cwd === this.options.conversationCwd) return;
		if (!(await this.options.listProjects()).some((item) => item.cwd === cwd)) {
			throw new RemoteOperationError("not_found", "The selected project is no longer available");
		}
	}

	private async listProjects(): Promise<{ projects: RemoteProjectSummary[]; spaces?: RemoteSpace[] }> {
		const projects = await this.options.listProjects();
		const sessions = await this.listSessions();
		const catalog = await this.loadSpaces();
		const count = (cwd: string): number => sessions.filter((session) => session.projectCwd === cwd).length;
		const rows: RemoteProjectSummary[] = [
			{
				cwd: this.options.conversationCwd,
				name: this.options.conversationLabel,
				kind: "conversation",
				sessionCount: count(this.options.conversationCwd),
			},
			...projects.map((project) => {
				const spaceId = this.spaceIdOf(catalog, catalog.projects[project.cwd]);
				return {
					cwd: project.cwd,
					name: project.name,
					kind: "project" as const,
					sessionCount: count(project.cwd),
					...(spaceId ? { spaceId } : {}),
				};
			}),
		];
		return catalog.spaces.length > 0 ? { projects: rows, spaces: [...catalog.spaces] } : { projects: rows };
	}

	private async listSessions(): Promise<RemoteSessionSummary[]> {
		const cached = this.summariesCache;
		if (cached && this.now() - cached.at < 1_500) return cached.sessions;
		return (await this.refreshSessionSummaries()).sessions;
	}

	private async refreshSessionSummaries(): Promise<{ sessions: RemoteSessionSummary[]; complete: boolean }> {
		let complete = true;
		const projects = await this.options.listProjects();
		const roots: RemoteMirrorProject[] = [
			{ cwd: this.options.conversationCwd, name: this.options.conversationLabel },
			...projects,
		];
		const running = new Set(this.options.runtime.getRunningSessionPaths());
		const waiting = this.pendingQuestionPaths();
		const reviews = this.pendingReviewPaths();
		const pins = this.options.pins.list();
		const archives = this.options.archives?.list();
		const catalog = await this.loadSpaces();
		const summaries: RemoteSessionSummary[] = [];
		for (const root of roots) {
			let entries: DesktopSessionHistoryInfo[];
			try {
				entries = await this.options.conversations.listSessions(root.cwd);
			} catch (error) {
				log.debug("remote mirror could not list a project", { error: describe(error) });
				complete = false;
				continue;
			}
			for (const entry of entries) {
				if (!entry.access.readHistory) continue;
				if (archives?.has(entry.path)) continue;
				const handle = this.registerHandle(entry.path, entry.cwd, root);
				summaries.push(
					this.summarize(
						handle,
						entry,
						running,
						waiting,
						reviews.has(entry.path),
						pins.get(entry.path),
						this.spaceIdFor(catalog, handle),
					),
				);
			}
		}
		// Pending decisions must be reachable even on clients that only read the first page.
		summaries.sort(
			(a, b) =>
				Number(b.status === "waiting_input") - Number(a.status === "waiting_input") ||
				(b.pinnedAt ?? 0) - (a.pinnedAt ?? 0) ||
				b.updatedAt - a.updatedAt ||
				a.id.localeCompare(b.id),
		);
		this.summariesCache = { at: this.now(), sessions: summaries };
		return { sessions: summaries, complete };
	}

	private summarize(
		handle: SessionHandle,
		entry: DesktopSessionHistoryInfo,
		running: Set<string>,
		waiting: Set<string>,
		pendingPlanReview: boolean,
		pinnedAt: number | undefined,
		spaceId: string | undefined,
	): RemoteSessionSummary {
		const tracked = handle.sessionId ? this.tracked.get(handle.sessionId) : undefined;
		const worktree = this.options.worktrees?.label(handle.cwd);
		return {
			id: handle.key,
			projectCwd: handle.projectCwd,
			projectName: handle.projectName,
			title: (entry.name ?? entry.firstMessage ?? "").trim(),
			...(this.options.automations && entry.access.resume && !worktree?.removed ? { canBindAutomation: true } : {}),
			preview: entry.lastMessagePreview,
			updatedAt: entry.modifiedAt,
			...(pendingPlanReview ? { pendingPlanReview: true } : {}),
			status:
				pendingPlanReview || waiting.has(handle.path)
					? "waiting_input"
					: running.has(handle.path)
						? "running"
						: "idle",
			live: tracked !== undefined || running.has(handle.path),
			...(pinnedAt === undefined ? {} : { pinnedAt }),
			...(spaceId ? { spaceId } : {}),
			...(worktree ? { worktree } : {}),
		};
	}

	private async summaryFor(handle: SessionHandle): Promise<RemoteSessionSummary> {
		this.summariesCache = undefined;
		const sessions = await this.listSessions();
		const found = sessions.find((session) => session.id === handle.key);
		if (found) return found;
		const state = this.stateFor(handle);
		const spaceId = this.spaceIdFor(await this.loadSpaces(), handle);
		const worktree = this.options.worktrees?.label(handle.cwd);
		return {
			id: handle.key,
			projectCwd: handle.projectCwd,
			projectName: handle.projectName,
			title: "",
			updatedAt: this.now(),
			status: state.status,
			...(state.pendingPlanReview ? { pendingPlanReview: true } : {}),
			live: handle.sessionId !== undefined,
			...(spaceId ? { spaceId } : {}),
			...(worktree ? { worktree } : {}),
		};
	}

	private registerHandle(path: string, cwd: string, root: RemoteMirrorProject): SessionHandle {
		const existing = this.handlesByPath.get(path);
		if (existing) {
			existing.cwd = cwd;
			existing.projectCwd = root.cwd;
			existing.projectName = root.name;
			return existing;
		}
		const handle: SessionHandle = {
			key: keyForPath(path),
			path,
			cwd,
			projectCwd: root.cwd,
			projectName: root.name,
		};
		this.handles.set(handle.key, handle);
		this.handlesByPath.set(path, handle);
		return handle;
	}

	private async handleForPath(path: string): Promise<SessionHandle | undefined> {
		const known = this.handlesByPath.get(path);
		if (known) return known;
		this.summariesCache = undefined;
		await this.listSessions();
		return this.handlesByPath.get(path);
	}

	private isRunning(handle: SessionHandle): boolean {
		if (this.options.runtime.getRunningSessionPaths().includes(handle.path)) return true;
		return handle.sessionId !== undefined && this.options.runtime.getState(handle.sessionId).isStreaming;
	}

	/** Drops everything the mirror kept for a session that no longer exists. */
	private forget(handle: SessionHandle): void {
		const tracked = handle.sessionId ? this.tracked.get(handle.sessionId) : undefined;
		if (tracked) this.untrack(tracked, true);
		this.handles.delete(handle.key);
		this.handlesByPath.delete(handle.path);
		this.options.terminals?.forgetSession(handle.key);
		this.activity.forget(handle.key);
		this.options.queueDrafts.forgetSession(handle.key);
		for (const [id, upload] of this.uploads) if (upload.sessionKey === handle.key) this.uploads.delete(id);
		this.summariesCache = undefined;
	}

	private requireHandle(key: string | undefined): SessionHandle {
		const handle = key ? this.handles.get(key) : undefined;
		if (!handle) throw new RemoteOperationError("not_found", "Desktop session was not found");
		return handle;
	}

	// ---- live sessions ----

	private async changeHistory(
		{ handle, sessionId }: TrackedSession,
		payload: Record<string, unknown>,
	): Promise<RemoteResponsePayloads["session.versions.change"]> {
		const { runtime, conversations } = this.options;
		const change = versionChange(payload);
		if (
			this.changingGoals.has(handle.key) ||
			this.changingHistory.has(handle.key) ||
			this.isRunning(handle) ||
			this.pendingQuestion(handle) ||
			this.pendingReview(handle) ||
			runtime.getQueueState(sessionId).entries.length
		)
			return { status: "busy" };
		const { version, entries, leaf } = messageVersions(runtime.getFullHistory(sessionId));
		const target = entries.find((entry) => entry.message.entryId === change.entryId);
		if (!target || !leaf || version !== change.version) return { status: "conflict" };
		this.changingHistory.add(handle.key);
		try {
			if (change.action === "fork") {
				const { path } = await runtime.forkSession(sessionId, change.entryId);
				if (this.options.isConversationCwd(handle.cwd)) {
					await this.assignToSpace(path, this.spaceIdFor(await this.loadSpaces(), handle));
				}
				const fork = this.registerHandle(path, handle.cwd, { cwd: handle.projectCwd, name: handle.projectName });
				emitConversationListChanged({ cwd: handle.projectCwd, sessionPath: path });
				this.scheduleListRefresh();
				return { status: "forked", session: await this.summaryFor(fork) };
			}
			if ((change.action === "delete" || change.action === "edit") && !target.message.canEdit)
				throw new RemoteOperationError("forbidden", "Manage this message on the desktop");
			if (change.action === "delete") {
				await runtime.deleteMessage(sessionId, change.entryId);
			} else if (change.action === "edit" || change.action === "editWithMaterials") {
				const prompt =
					change.action === "edit"
						? prepareRemotePrompt(change.text)
						: revisedPrompt(target, change, (ids) => this.takeUploads(handle.key, ids));
				const sent = await editAsBranch(
					runtime,
					sessionId,
					target,
					leaf,
					prompt,
					(prompt) => conversations.promptInteractiveSession(sessionId, prompt, handle.cwd),
					(error) => {
						log.warn("remote edited prompt failed", { error: describe(error) });
						void this.emitState(handle.key, {
							status: "error",
							error: { code: "turn_failed", message: safeErrorMessage(error) },
						});
					},
				);
				if (!sent) return { status: "failed" };
			} else {
				const sibling = target.siblings[target.message.index + (change.action === "previous" ? -1 : 1)];
				if (!sibling) return { status: "conflict" };
				await runtime.switchBranch(sessionId, sibling);
			}
			emitConversationListChanged({ cwd: handle.projectCwd, sessionPath: handle.path, historyChanged: true });
			await this.emitState(handle.key, { ...this.stateFor(handle), historyChanged: true });
			this.scheduleListRefresh();
			return { status: "changed" };
		} finally {
			this.changingHistory.delete(handle.key);
		}
	}

	private async createSession({
		projectCwd,
		spaceId,
		worktreePath,
		agentProfileId,
	}: {
		projectCwd?: string;
		spaceId?: string;
		worktreePath?: string;
		agentProfileId?: string;
	}): Promise<RemoteSessionSummary> {
		const cwd = projectCwd ?? this.options.conversationCwd;
		const projects = await this.options.listProjects();
		const root =
			cwd === this.options.conversationCwd || this.options.isConversationCwd(cwd)
				? { cwd: this.options.conversationCwd, name: this.options.conversationLabel }
				: projects.find((project) => project.cwd === cwd);
		if (!root) throw new RemoteOperationError("not_found", "Project is not open on the desktop");
		const session = await this.options.conversations.createSession(
			{ cwd, ...(worktreePath ? { worktreePath } : {}), ...(agentProfileId ? { agentProfileId } : {}) },
			root.cwd === this.options.conversationCwd ? "conversation" : "other",
			"interactive",
		);
		if (agentProfileId && session.agentProfileId !== agentProfileId)
			throw new RemoteOperationError("not_found", "The selected agent could not be bound");
		if (root.cwd === this.options.conversationCwd) await this.assignToSpace(session.sessionPath, spaceId);
		const handle = this.registerHandle(session.sessionPath, session.cwd, root);
		this.adopt(handle, session, true);
		this.scheduleListRefresh();
		return await this.summaryFor(handle);
	}

	/** Files a phone-created conversation under the workspace the phone chose; unknown ids and main are ignored. */
	private async assignToSpace(sessionPath: string, spaceId: string | undefined): Promise<void> {
		if (!spaceId || spaceId === MAIN_SPACE || !this.options.spaces) return;
		const catalog = await this.loadSpaces();
		if (!this.spaceIdOf(catalog, spaceId)) return;
		try {
			await this.options.spaces.assignConversation(sessionPath, spaceId);
		} catch (error) {
			log.warn("remote mirror could not file a new conversation under its workspace", { error: describe(error) });
		}
	}

	private async ensureOpen(handle: SessionHandle, pinned: boolean): Promise<TrackedSession> {
		const current = handle.sessionId ? this.tracked.get(handle.sessionId) : undefined;
		if (current) {
			if (pinned) current.pinned = true;
			return current;
		}
		const session = await this.options.conversations.openSession(handle.path, undefined, "interactive");
		return this.adopt(handle, session, pinned);
	}

	private adopt(handle: SessionHandle, session: DesktopConversationSession, pinned: boolean): TrackedSession {
		handle.sessionId = session.sessionId;
		const existing = this.tracked.get(session.sessionId);
		if (existing) {
			if (pinned) existing.pinned = true;
			return existing;
		}
		const tracked: TrackedSession = {
			handle,
			sessionId: session.sessionId,
			unsubscribe: () => undefined,
			assistantBuffer: "",
			thinkingBuffer: "",
			pendingToolUpdates: new Map(),
			observedText: "",
			committedUsers: new Set(),
			lastUserTimestamp: lastUserTimestamp(this.options.runtime.getMessages(session.sessionId)),
			pinned,
		};
		tracked.unsubscribe = this.options.runtime.subscribe(session.sessionId, (event) =>
			this.handleRuntimeEvent(tracked, event),
		);
		this.tracked.set(session.sessionId, tracked);
		return tracked;
	}

	private untrack(tracked: TrackedSession, forget: boolean): void {
		if (tracked.flushTimer) clearTimeout(tracked.flushTimer);
		tracked.flushTimer = undefined;
		tracked.pendingToolUpdates.clear();
		tracked.unsubscribe();
		if (forget) this.tracked.delete(tracked.sessionId);
	}

	// ---- uploads & settings ----

	private async upload(
		sessionKey: string,
		payload: Record<string, unknown>,
		deviceId?: string,
	): Promise<{ uploadId: string } | RemoteUploadProgress> {
		const kind = payload.kind === "image" || payload.kind === "file" ? payload.kind : undefined;
		const name = typeof payload.name === "string" ? payload.name : "";
		const mimeType = typeof payload.mimeType === "string" ? payload.mimeType : "application/octet-stream";
		if (!kind) throw new RemoteOperationError("invalid_frame", "upload kind is required");
		const bytes = this.chunks.accept(payload, deviceId, ["session", sessionKey, kind, name, mimeType]);
		if (!Buffer.isBuffer(bytes)) return bytes;
		const path = await this.options.saveUpload(sessionKey, { kind, name, mimeType, bytes });
		this.dropStaleUploads();
		const uploadId = randomUUID();
		this.uploads.set(uploadId, { sessionKey, ref: { kind, path }, at: this.now() });
		return { uploadId };
	}

	private async sessionFileDirectory(handle: SessionHandle): Promise<string> {
		const cwd = handle.cwd;
		const access = await this.options.runtime.resolveSessionAccess(handle.path);
		if (
			!access?.readHistory ||
			!access.resume ||
			handle.cwd !== cwd ||
			this.handles.get(handle.key) !== handle ||
			cwd === this.options.conversationCwd
		)
			throw new RemoteOperationError("forbidden", "Session directory unavailable");
		return cwd;
	}

	/** Resolves a prompt's upload ids; each id is used once and only for the session it was uploaded to. */
	private takeUploads(sessionKey: string, value: unknown): PromptAttachmentRef[] {
		if (value === undefined) return [];
		if (!Array.isArray(value)) throw new RemoteOperationError("invalid_frame", "attachments must be upload ids");
		const refs: PromptAttachmentRef[] = [];
		for (const id of value) {
			const upload = typeof id === "string" ? this.uploads.get(id) : undefined;
			if (!upload || upload.sessionKey !== sessionKey || upload.at < this.now() - UPLOAD_TTL_MS) {
				throw new RemoteOperationError("not_found", "Attachment upload is unknown or expired");
			}
			refs.push(upload.ref);
		}
		for (const id of value) this.uploads.delete(id as string);
		return refs;
	}

	private dropStaleUploads(): void {
		const cutoff = this.now() - UPLOAD_TTL_MS;
		for (const [id, upload] of this.uploads) {
			if (upload.at < cutoff || this.uploads.size >= MAX_PENDING_UPLOADS) this.uploads.delete(id);
		}
	}

	private modelOptions(sessionId: string): RemoteModelOption[] {
		return remoteModelOptions(this.options.runtime.readSessionAvailableModels(sessionId));
	}

	private async configure(sessionId: string, payload: Record<string, unknown>): Promise<void> {
		const patch: SettingsPatch = {};
		if (typeof payload.modelKey === "string" && payload.modelKey) {
			const known = this.modelOptions(sessionId).some((model) => model.key === payload.modelKey);
			if (!known) throw new RemoteOperationError("not_found", "Model is not available on the desktop");
			patch.modelKey = payload.modelKey;
		}
		if (typeof payload.thinkingLevel === "string" && payload.thinkingLevel) {
			patch.thinkingLevel = payload.thinkingLevel;
		}
		if (!patch.modelKey && !patch.thinkingLevel) {
			throw new RemoteOperationError("invalid_frame", "modelKey or thinkingLevel is required");
		}
		if (this.options.runtime.getState(sessionId).isStreaming) {
			throw new RemoteOperationError("busy", "Finish or stop the current turn before switching", true);
		}
		await this.options.runtime.updateSettings(sessionId, patch);
	}

	/**
	 * `text` is what the phone typed and is echoed as is; the runtime gets `prepared`.
	 */
	private async prompt(
		handle: SessionHandle,
		text: string,
		prepared: PromptRequest,
		uploadIds: unknown,
		behavior?: PromptRequest["streamingBehavior"],
		references?: unknown,
	): Promise<RemoteResponsePayloads["session.prompt"]> {
		const tracked = await this.ensureOpen(handle, true);
		const runtime = this.options.runtime;
		let selected: PromptAttachmentRef[] = [];
		if (references !== undefined) {
			const service = this.options.fileReferences;
			if (!service) throw new RemoteOperationError("not_found", "File references unavailable");
			const cwd = await this.sessionFileDirectory(handle);
			selected = await service.resolve(cwd, references);
			if (this.handles.get(handle.key) !== handle || handle.cwd !== cwd || this.changingHistory.has(handle.key))
				throw new RemoteOperationError("file_changed", "Session changed");
		}
		if (this.changingGoals.has(handle.key)) throw new RemoteOperationError("busy", "Changing goal", true);
		if (behavior) {
			this.assertQueueAvailable(handle);
			if (runtime.getQueueState(tracked.sessionId).paused) {
				throw new RemoteOperationError("busy", "Resume the paused queue before adding a follow-up", true);
			}
		}
		if (!behavior && runtime.getState(tracked.sessionId).isStreaming) {
			throw new RemoteOperationError("busy", "Desktop session is already processing a turn", true);
		}
		// Only now: a prompt refused above must leave its uploads for the retry.
		const attachments = [...(prepared.attachments ?? []), ...this.takeUploads(handle.key, uploadIds), ...selected];
		const prompt = attachments.length > 0 ? { ...prepared, attachments } : prepared;
		if (behavior) {
			// The turn may have ended while attachments were uploading. The kernel
			// decides atomically whether to enqueue; idle falls through to normal admission.
			const result = await runtime.queuePromptIfRunning(tracked.sessionId, {
				...prompt,
				streamingBehavior: behavior,
			});
			if (result.status === "queued") {
				return { accepted: true, queued: true, ...this.queueFor(tracked.sessionId) };
			}
		}
		tracked.pendingUserText = prepared.text;
		const at = this.now();
		await this.emitMessage(handle.key, { kind: "user", ...presentUserPrompt({ ...prompt, text }).display, at });
		await this.emitState(handle.key, { status: "running" });
		void this.options.conversations
			.promptInteractiveSession(tracked.sessionId, prompt, handle.cwd)
			.catch(async (error: unknown) => {
				log.warn("remote prompt failed", { error: describe(error) });
				await this.emitState(handle.key, {
					status: "error",
					error: { code: "turn_failed", message: safeErrorMessage(error) },
				});
			});
		return { accepted: true, ...(behavior ? { queued: false } : {}) };
	}

	private async handleRunningChanged(sessionPath: string, running: boolean, sessionId?: string): Promise<void> {
		if (!this.started) return;
		this.scheduleListRefresh();
		if (!running) {
			const tracked = sessionId ? this.tracked.get(sessionId) : undefined;
			if (tracked && !tracked.pinned) this.untrack(tracked, true);
			return;
		}
		try {
			const handle = await this.handleForPath(sessionPath);
			if (!handle) return;
			if (sessionId && !this.tracked.has(sessionId)) {
				handle.sessionId = sessionId;
				const tracked = this.adopt(
					handle,
					{ sessionId, sessionPath, cwd: handle.cwd, listCwd: handle.projectCwd, source: "interactive" },
					false,
				);
				// "Running" is reported once the turn has begun, so the user's message
				// is already in history and `agent_start` may have fired before we
				// subscribed. Announce the turn now instead of waiting for it.
				tracked.lastUserTimestamp = previousUserTimestamp(this.options.runtime.getMessages(sessionId));
				this.emitDesktopUserMessage(tracked);
				void this.emitState(handle.key, { status: "running", ...this.modelFor(sessionId) });
			} else if (!sessionId) {
				await this.ensureOpen(handle, false);
			}
		} catch (error) {
			log.debug("remote mirror could not follow a running session", { error: describe(error) });
		}
	}

	private handleRuntimeEvent(tracked: TrackedSession, event: SessionEvent): void {
		const key = tracked.handle.key;
		this.activity.observe(key, event);
		if (event.channel === "assistant") {
			if (event.type === "text_delta") {
				this.bufferDelta(tracked, "assistant", event.delta);
				return;
			}
			if (event.type === "thinking_delta") {
				this.bufferDelta(tracked, "thinking", event.delta);
				return;
			}
			if (event.type === "toolcall_start" || event.type === "toolcall_delta" || event.type === "toolcall_end") {
				const call = event.partial.content[event.contentIndex];
				if (call?.type !== "toolCall") return;
				const toolEvent: RemoteToolEvent = {
					toolCallId: call.id,
					toolName: call.name,
					phase: "generating",
					...(event.type === "toolcall_start" ? {} : { args: preview(call.arguments) }),
				};
				if (event.type === "toolcall_delta") {
					this.bufferToolUpdate(tracked, toolEvent);
					return;
				}
				if (event.type === "toolcall_end") {
					tracked.pendingToolUpdates.delete(toolUpdateKey(call.id, "generating"));
				}
				this.flush(tracked);
				void this.emitTool(key, toolEvent);
				return;
			}
			if (event.type === "done" || event.type === "error") {
				const message = event.type === "done" ? event.message : event.error;
				const text = textOf(message.content);
				const missing =
					tracked.observedText && text.startsWith(tracked.observedText)
						? text.slice(tracked.observedText.length)
						: text;
				if (missing) this.bufferDelta(tracked, "assistant", missing);
				this.flush(tracked);
			}
			return;
		}
		switch (event.type) {
			case "session.extension": {
				const goal = readCodingAgentGoalObservation(event);
				if (goal !== undefined)
					void this.emitState(key, { ...this.stateFor(tracked.handle), goal: presentGoal(goal) });
				return;
			}
			case "queue.changed":
				void this.emitState(key, { ...this.stateFor(tracked.handle), queue: presentRemoteQueue(event) });
				return;
			case "conversation.message.appended": {
				const message = event.message;
				if (message.role !== "user" || tracked.committedUsers.has(event.messageId)) return;
				tracked.committedUsers.add(event.messageId);
				if (tracked.committedUsers.size > 128) {
					const oldest = tracked.committedUsers.values().next().value;
					if (oldest !== undefined) tracked.committedUsers.delete(oldest);
				}
				const text = textOf(message.content);
				const replayed = tracked.replayedUser?.at === message.timestamp && tracked.replayedUser.text === text;
				tracked.replayedUser = undefined;
				if (replayed) return;
				tracked.lastUserTimestamp = Math.max(tracked.lastUserTimestamp, message.timestamp);
				this.flush(tracked);
				this.emitUserOnce(tracked, message, text, event.entryId);
				return;
			}
			case "tool.start":
				this.flush(tracked);
				void this.emitTool(key, {
					toolCallId: event.toolCallId,
					toolName: event.toolName,
					phase: "started",
					args: preview(event.args),
				});
				return;
			case "tool.update":
				this.bufferToolUpdate(tracked, {
					toolCallId: event.toolCallId,
					toolName: event.toolName,
					phase: "updated",
					result: preview(event.partialResult),
				});
				return;
			case "tool.phase":
				this.flush(tracked);
				void this.emitTool(key, {
					toolCallId: event.toolCallId,
					toolName: event.toolName,
					phase: "phase",
					label: event.label,
				});
				return;
			case "tool.end": {
				tracked.pendingToolUpdates.delete(toolUpdateKey(event.toolCallId, "updated"));
				this.flush(tracked);
				const media = extractToolMedia(event.result);
				void this.emitTool(key, {
					toolCallId: event.toolCallId,
					toolName: event.toolName,
					phase: event.isError ? "failed" : "completed",
					result: preview(event.result),
					durationMs: event.durationMs,
					...(media.length > 0 ? { media } : {}),
				});
				return;
			}
			case "retry.start":
				void this.emitState(key, {
					status: "running",
					detail: event.maxAttempts < 0 ? `retry ${event.attempt}` : `retry ${event.attempt}/${event.maxAttempts}`,
				});
				return;
			case "retry.end":
			case "compaction.end":
				void this.emitState(key, { status: "running" });
				return;
			case "compaction.start":
				this.flush(tracked);
				void this.emitState(key, { status: "running", detail: "compacting" });
				return;
			case "usage.update":
				if (typeof event.contextPercent === "number") {
					void this.emitState(key, { status: "running", contextPercent: event.contextPercent });
				}
				return;
			case "error":
				this.flush(tracked);
				void this.emitState(key, {
					status: "error",
					error: { code: String(event.error.code ?? "turn_failed"), message: safeErrorMessage(event.error) },
				});
				return;
			case "session.lifecycle":
				this.handleLifecycle(tracked, event.phase);
				return;
			case "session.path_changed":
				if (event.path && event.path !== tracked.handle.path) {
					this.handlesByPath.delete(tracked.handle.path);
					tracked.handle.path = event.path;
					this.handlesByPath.set(event.path, tracked.handle);
				}
				return;
			default:
				return;
		}
	}

	private handleLifecycle(tracked: TrackedSession, phase: string): void {
		const key = tracked.handle.key;
		switch (phase) {
			case "agent_start": {
				tracked.observedText = "";
				this.emitDesktopUserMessage(tracked);
				void this.emitState(key, { status: "running", ...this.modelFor(tracked.sessionId) });
				return;
			}
			case "turn_start":
				tracked.observedText = "";
				return;
			case "turn_end":
				this.flush(tracked);
				return;
			case "agent_end": {
				this.flush(tracked);
				void this.emitMessage(key, { kind: "turn_end", at: this.now() });
				void this.emitState(key, { status: "completed" });
				this.scheduleListRefresh();
				return;
			}
			case "aborted":
				this.flush(tracked);
				void this.emitMessage(key, { kind: "turn_end", at: this.now() });
				void this.emitState(key, { status: "aborted" });
				return;
			default:
				return;
		}
	}

	/** A turn started on the desktop carries a user message the phone never saw; replay it from history. */
	private emitDesktopUserMessage(tracked: TrackedSession): void {
		const messages = this.options.runtime.getMessages(tracked.sessionId);
		for (let index = messages.length - 1; index >= 0; index -= 1) {
			const message = messages[index];
			if (message?.role !== "user") continue;
			if (message.timestamp <= tracked.lastUserTimestamp) return;
			tracked.lastUserTimestamp = message.timestamp;
			const text = textOf(message.content);
			tracked.replayedUser = { at: message.timestamp, text };
			this.emitUserOnce(tracked, message, text);
			return;
		}
	}

	private emitUserOnce(tracked: TrackedSession, message: UserMessage, text: string, entryId?: string): void {
		const echoed = tracked.pendingUserText === text;
		tracked.pendingUserText = undefined;
		if (echoed) return;
		// Hidden attachment records do not generate events. Read the current turn from
		// the already-open session, without rehashing the transcript or opening files.
		const history = this.options.runtime.getFullHistory(tracked.sessionId);
		let position = history.length - 1;
		for (; position >= 0; position--) {
			const entry = history[position]!;
			if (entry.type !== "message" || entry.message.role !== "user") continue;
			if (
				entryId
					? entry.entryId === entryId
					: entry.message.timestamp === message.timestamp && textOf(entry.message.content) === text
			)
				break;
		}
		const prompt = historyUserPrompt(history, position, message, text);
		void this.emitMessage(tracked.handle.key, {
			kind: "user",
			...presentUserPrompt(prompt).display,
			at: message.timestamp,
		});
	}

	private bufferDelta(tracked: TrackedSession, channel: "assistant" | "thinking", delta: string): void {
		if (!delta) return;
		if (channel === "assistant") {
			tracked.assistantBuffer += delta;
			tracked.observedText += delta;
		} else tracked.thinkingBuffer += delta;
		if (tracked.flushTimer) return;
		// The first delta after a quiet spell goes out at once so the phone shows the reply
		// starting without delay; the rest of the window is batched.
		this.flush(tracked);
		this.holdFlushWindow(tracked);
	}

	private bufferToolUpdate(tracked: TrackedSession, event: RemoteToolEvent): void {
		tracked.pendingToolUpdates.set(toolUpdateKey(event.toolCallId, event.phase), event);
		if (tracked.flushTimer) return;
		this.flush(tracked);
		this.holdFlushWindow(tracked);
	}

	private holdFlushWindow(tracked: TrackedSession): void {
		tracked.flushTimer = setTimeout(() => {
			tracked.flushTimer = undefined;
			if (!tracked.assistantBuffer && !tracked.thinkingBuffer && tracked.pendingToolUpdates.size === 0) return;
			this.flush(tracked);
			this.holdFlushWindow(tracked);
		}, this.coalesceMs);
	}

	private flush(tracked: TrackedSession): void {
		if (tracked.flushTimer) {
			clearTimeout(tracked.flushTimer);
			tracked.flushTimer = undefined;
		}
		const key = tracked.handle.key;
		if (tracked.thinkingBuffer) {
			const text = tracked.thinkingBuffer;
			tracked.thinkingBuffer = "";
			void this.emitMessage(key, { kind: "thinking_delta", text });
		}
		if (tracked.assistantBuffer) {
			const text = tracked.assistantBuffer;
			tracked.assistantBuffer = "";
			void this.emitMessage(key, { kind: "assistant_delta", text });
		}
		if (tracked.pendingToolUpdates.size > 0) {
			const updates = [...tracked.pendingToolUpdates.values()];
			tracked.pendingToolUpdates.clear();
			for (const update of updates) {
				void this.emitTool(key, update);
			}
		}
	}

	private scheduleListRefresh(): void {
		this.summariesCache = undefined;
		if (!this.started || this.listTimer) return;
		this.listTimer = setTimeout(() => {
			this.listTimer = undefined;
			this.summariesCache = undefined;
			void this.listSessions()
				.then((sessions) => this.options.emit("session.list", pageSessions(sessions)))
				.catch((error: unknown) => log.debug("remote list refresh failed", { error: describe(error) }));
		}, this.listRefreshMs);
		this.listTimer.unref?.();
	}

	// ---- questions ----

	private async handlePlanReviewChanged(sessionId: string): Promise<void> {
		this.scheduleListRefresh();
		const handle = await this.handleForSessionId(sessionId);
		if (!handle) return;
		const state = this.stateFor(handle);
		await this.emitState(handle.key, state);
	}

	private async readSessionActivity(handle: SessionHandle): Promise<RemoteSessionActivitySnapshot> {
		const base = this.activity.snapshot(handle.key, this.readHistory(handle));
		const sessionId = this.pendingReview(handle)?.sessionId ?? handle.sessionId;
		if (!sessionId) return base;
		let permissionMode: string | undefined;
		let plan = base.plan;
		let todos: ReturnType<typeof mapTodoItems> | undefined;
		let bashTasks: ReturnType<typeof mapBackgroundTasks> | undefined;
		let subagents: ReturnType<typeof mapSubagents> | undefined;

		if (this.options.runtime.invokeSessionExtensionSync) {
			try {
				const planState = this.options.runtime.invokeSessionExtensionSync(
					sessionId,
					CODING_AGENT_PLAN_MODE_STATE_READ,
					undefined,
				);
				if (planState) {
					permissionMode = planState.permissionMode;
					if (planState.plan) {
						plan = {
							content: planState.plan.content,
							status: planState.plan.status,
							permissionMode: planState.permissionMode,
						};
					}
				}
			} catch {
				// Extension may be unavailable for closed/legacy runtimes.
			}
		}

		if (this.options.runtime.invokeSessionExtension) {
			const [todoRaw, bgRaw, subRaw] = await Promise.all([
				this.options.runtime
					.invokeSessionExtension(sessionId, CODING_AGENT_TODO_READ, undefined)
					.catch(() => undefined),
				this.options.runtime
					.invokeSessionExtension(sessionId, CODING_AGENT_BACKGROUND_TASKS_READ, undefined)
					.catch(() => undefined),
				this.options.runtime
					.invokeSessionExtension(sessionId, CODING_AGENT_SUBAGENTS_READ, undefined)
					.catch(() => undefined),
			]);
			if (Array.isArray(todoRaw)) todos = mapTodoItems(todoRaw);
			if (Array.isArray(bgRaw)) bashTasks = mapBackgroundTasks(bgRaw);
			if (Array.isArray(subRaw)) subagents = mapSubagents(subRaw);
		}

		const pendingPlan = this.pendingReview(handle);
		return mergeLiveActivitySnapshot(base, {
			plan: pendingPlan ? { content: pendingPlan.plan, status: "pending-review" } : plan,
			permissionMode,
			todos,
			bashTasks,
			subagents,
			pendingPlanRequestId: pendingPlan?.requestId,
		});
	}

	private async runActivityAction(
		sessionId: string,
		payload: Record<string, unknown>,
	): Promise<{ ok: true; count?: number }> {
		const action = payload.action as RemoteActivityAction;
		switch (action) {
			case "kill_task": {
				const taskId = typeof payload.taskId === "string" ? payload.taskId.trim() : "";
				if (!taskId) throw new RemoteOperationError("invalid_frame", "taskId is required");
				if (!this.options.runtime.invokeSessionExtension) {
					throw new RemoteOperationError("not_found", "Background task control is unavailable");
				}
				await this.options.runtime.invokeSessionExtension(sessionId, CODING_AGENT_BACKGROUND_TASK_KILL, { taskId });
				return { ok: true };
			}
			case "interrupt_subagent": {
				const taskId = typeof payload.taskId === "string" ? payload.taskId.trim() : "";
				if (!taskId) throw new RemoteOperationError("invalid_frame", "taskId is required");
				if (!this.options.runtime.invokeSessionExtension) {
					throw new RemoteOperationError("not_found", "Subagent control is unavailable");
				}
				await this.options.runtime.invokeSessionExtension(sessionId, CODING_AGENT_SUBAGENT_INTERRUPT, {
					target: taskId,
				});
				return { ok: true };
			}
			case "clear_finished": {
				if (!this.options.runtime.invokeSessionExtension) {
					throw new RemoteOperationError("not_found", "Task cleanup is unavailable");
				}
				const [t, s] = await Promise.all([
					this.options.runtime
						.invokeSessionExtension(sessionId, CODING_AGENT_BACKGROUND_TASKS_CLEAR_FINISHED, undefined)
						.catch(() => 0),
					this.options.runtime
						.invokeSessionExtension(sessionId, CODING_AGENT_SUBAGENTS_CLEAR_FINISHED, undefined)
						.catch(() => 0),
				]);
				return { ok: true, count: Number(t ?? 0) + Number(s ?? 0) };
			}
			case "clear_todos": {
				if (!this.options.runtime.invokeSessionExtension) {
					throw new RemoteOperationError("not_found", "Todo clear is unavailable");
				}
				await this.options.runtime.invokeSessionExtension(sessionId, CODING_AGENT_TODO_CLEAR, undefined);
				return { ok: true };
			}
			case "set_permission_mode": {
				const permissionMode = payload.permissionMode;
				if (permissionMode !== "default" && permissionMode !== "plan") {
					throw new RemoteOperationError("invalid_frame", "permissionMode must be default or plan");
				}
				if (!this.options.runtime.invokeSessionExtensionSync) {
					throw new RemoteOperationError("not_found", "Permission mode control is unavailable");
				}
				this.options.runtime.invokeSessionExtensionSync(sessionId, CODING_AGENT_PERMISSION_MODE_SET, {
					permissionMode,
				});
				return { ok: true };
			}
			default:
				throw new RemoteOperationError("invalid_frame", "unsupported activity action");
		}
	}

	private async handleQuestionAsked(request: CodingAgentQuestionFunctionRequest): Promise<void> {
		const handle = await this.handleForSessionId(request.sessionId);
		if (!handle) return;
		const question = toRemoteQuestion(request);
		await this.options.emit("session.input", { kind: "question", request: question }, handle.key);
		await this.emitState(handle.key, { status: "waiting_input", pendingQuestion: question });
	}

	private async handleQuestionResolved(requestId: string, sessionId: string): Promise<void> {
		const handle = await this.handleForSessionId(sessionId);
		if (!handle) return;
		await this.options.emit("session.input", { kind: "resolved", requestId }, handle.key);
		const streaming = handle.sessionId ? this.options.runtime.getState(handle.sessionId).isStreaming : false;
		await this.emitState(handle.key, { status: streaming ? "running" : "idle" });
	}

	private async handleForSessionId(sessionId: string): Promise<SessionHandle | undefined> {
		const tracked = this.tracked.get(sessionId);
		if (tracked) return tracked.handle;
		const path = this.options.runtime.getSessionPath(sessionId);
		if (!path) return undefined;
		const handle = await this.handleForPath(path);
		if (handle) handle.sessionId = sessionId;
		return handle;
	}

	private pendingReviewPaths(): Set<string> {
		const reviews = new Set<string>();
		for (const pending of this.options.planReviews?.listPending() ?? []) {
			const path = this.options.runtime.getSessionPath(pending.sessionId);
			if (path) reviews.add(path);
		}
		return reviews;
	}

	private pendingQuestionPaths(): Set<string> {
		const paths = new Set<string>();
		for (const request of this.options.questions.listPendingQuestions()) {
			const path = this.options.runtime.getSessionPath(request.sessionId);
			if (path) paths.add(path);
		}
		return paths;
	}

	// ---- state & history ----

	private pendingReview(handle: SessionHandle): CodingAgentPlanReviewRequest | undefined {
		return this.options.planReviews
			?.listPending()
			.find(
				(review) =>
					review.sessionId === handle.sessionId ||
					this.options.runtime.getSessionPath(review.sessionId) === handle.path,
			);
	}

	private queueFor(sessionId: string | undefined): Pick<RemoteSessionState, "queue"> {
		if (!sessionId) return {};
		try {
			return { queue: presentRemoteQueue(this.options.runtime.getQueueState(sessionId)) };
		} catch {
			// A closed session can still be read from history.
			return {};
		}
	}

	private pendingQuestion(handle: SessionHandle, requestId?: string) {
		return this.options.questions
			.listPendingQuestions()
			.find(
				(request) =>
					(!requestId || request.requestId === requestId) &&
					(request.sessionId === handle.sessionId ||
						this.options.runtime.getSessionPath(request.sessionId) === handle.path),
			);
	}

	private assertQueueAvailable(handle: SessionHandle): void {
		if (this.changingGoals.has(handle.key)) throw new RemoteOperationError("busy", "Changing goal", true);
		if (this.pendingReview(handle) || this.pendingQuestion(handle)) {
			throw new RemoteOperationError("busy", "Resolve the pending request before changing the queue", true);
		}
	}

	private stateFor(handle: SessionHandle): RemoteSessionState {
		const review = this.pendingReview(handle);
		const pending = this.pendingQuestion(handle);
		if (pending || review)
			return {
				status: "waiting_input",
				...(review ? { pendingPlanReview: true } : {}),
				...this.queueFor(handle.sessionId),
				...(pending ? { pendingQuestion: toRemoteQuestion(pending) } : {}),
				...this.modelFor(handle.sessionId),
			};
		if (!handle.sessionId) {
			return { status: this.options.runtime.getRunningSessionPaths().includes(handle.path) ? "running" : "idle" };
		}
		let snapshot: SessionStateSnapshot | undefined;
		try {
			snapshot = this.options.runtime.getState(handle.sessionId);
		} catch {
			snapshot = undefined;
		}
		return {
			status: snapshot?.isStreaming ? "running" : "idle",
			...this.queueFor(handle.sessionId),
			...modelState(snapshot),
			contextPercent: snapshot?.contextPercent ?? undefined,
		};
	}

	private modelFor(sessionId: string | undefined): Pick<RemoteSessionState, "model" | "modelKey" | "thinkingLevel"> {
		if (!sessionId) return {};
		try {
			return modelState(this.options.runtime.getState(sessionId));
		} catch {
			return {};
		}
	}

	private historyFor(handle: SessionHandle): RemoteTranscriptEntry[] {
		return toTranscript(this.readHistory(handle));
	}

	private readHistory(handle: SessionHandle): HistoryEntry[] {
		try {
			return handle.sessionId
				? this.options.runtime.getFullHistory(handle.sessionId)
				: this.options.runtime.readSessionHistoryFromFile(handle.path).history;
		} catch (error) {
			log.debug("remote history read failed", { error: describe(error) });
			return this.options.runtime.readSessionHistoryFromFile(handle.path).history;
		}
	}

	private async emitMessage(key: string, payload: RemoteMessageEvent): Promise<void> {
		await this.options.emit("session.message", payload, key);
	}

	private async emitTool(key: string, payload: RemoteToolEvent): Promise<void> {
		await this.options.emit("session.tool", payload, key);
	}

	private async emitState(key: string, payload: RemoteSessionState): Promise<void> {
		const state = this.withPendingQuestion(key, payload);
		const handle = this.handles.get(key);
		const review = handle && this.pendingReview(handle);
		await this.options.emit(
			"session.state",
			review ? { ...state, status: "waiting_input", pendingPlanReview: true } : state,
			key,
		);
	}

	/**
	 * The turn keeps producing events (usage, retries) while it waits on an
	 * AskUserQuestion; a plain "running" would tell the phone the question is
	 * gone. As long as it is pending, the session is waiting on the user.
	 */
	private withPendingQuestion(key: string, payload: RemoteSessionState): RemoteSessionState {
		if (payload.status !== "running" && payload.status !== "thinking") return payload;
		const handle = this.handles.get(key);
		const pending = handle && this.pendingQuestion(handle);
		return pending ? { ...payload, status: "waiting_input", pendingQuestion: toRemoteQuestion(pending) } : payload;
	}
}

function modelState(
	snapshot: SessionStateSnapshot | undefined,
): Pick<RemoteSessionState, "model" | "modelKey" | "thinkingLevel"> {
	if (!snapshot) return {};
	const model = snapshot.model;
	return {
		model: modelLabel(model),
		modelKey: model?.provider && model.id ? `${model.provider}/${model.id}` : undefined,
		thinkingLevel: snapshot.thinkingLevel,
	};
}

/** Skills stay as `@skill:` text. */
function prepareRemotePrompt(text: string): PromptRequest {
	return { text: prepareInputPrompt(text).text };
}

function asRecord(value: unknown): Record<string, unknown> {
	return typeof value === "object" && value !== null && !Array.isArray(value)
		? (value as Record<string, unknown>)
		: {};
}

function readRemoteTeamMessageMentions(value: unknown): RemoteTeamMessageMention[] | undefined {
	if (value === undefined) return undefined;
	if (!Array.isArray(value)) throw new RemoteOperationError("invalid_frame", "Invalid team mentions");
	return value.map((item) => {
		const record = asRecord(item);
		const participantId = record.participantId;
		const handle = record.handle;
		const start = record.start;
		const end = record.end;
		if (
			typeof participantId !== "string" ||
			!participantId.trim() ||
			typeof handle !== "string" ||
			!handle.trim() ||
			!Number.isInteger(start) ||
			!Number.isInteger(end) ||
			(start as number) < 0 ||
			(end as number) <= (start as number)
		)
			throw new RemoteOperationError("invalid_frame", "Invalid team mention");
		return { participantId, handle, start: start as number, end: end as number };
	});
}

function toolUpdateKey(toolCallId: string, phase: RemoteToolEvent["phase"]): string {
	return `${toolCallId}\0${phase}`;
}

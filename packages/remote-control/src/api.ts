/**
 * Payload contracts carried inside protocol v2 requests, responses and events.
 *
 * The desktop is the producer and the phone the consumer of almost all of
 * these. Session ids are opaque keys the desktop derives from the session
 * file; they never expose a filesystem path and stay stable across runtime
 * restarts, unlike the runtime's live session ids.
 */

import type {
	RemoteAutomationNotificationsRequest,
	RemoteAutomationNotificationsResult,
	RemoteIntegrationRequest,
	RemoteIntegrationResult,
	RemoteKnowledgeSettingsRequest,
	RemoteKnowledgeSettingsResult,
} from "./desktop-settings.js";
import type { RemoteSshRequest, RemoteSshResult } from "./desktop-ssh.js";
import type { RemoteSessionDiagnostics, RemoteTerminalRequest, RemoteTerminalResult } from "./session-development.js";

export type RemoteSessionStatus = "idle" | "running" | "thinking" | "waiting_input" | "completed" | "error" | "aborted";

/** Only these two icon kinds cross the wire; the desktop drops anything else. */
export interface RemoteSpaceIcon {
	readonly kind: "solar" | "emoji";
	readonly value: string;
}

/** A custom desktop workspace. The main workspace (id `"main"`) is never listed. */
export interface RemoteSpace {
	readonly id: string;
	readonly name: string;
	readonly icon: RemoteSpaceIcon;
}

export interface RemoteProjectSummary {
	readonly cwd: string;
	readonly name: string;
	readonly kind: "conversation" | "project";
	readonly sessionCount: number;
	/** Workspace of a project row. Missing means the main workspace, or a desktop without workspaces. */
	readonly spaceId?: string;
}

/** Only local projects are manageable. An opaque id is resolved again on the desktop for every write. */
export interface RemoteManagedProject {
	readonly id: string;
	readonly name: string;
	readonly folder: string;
	readonly archived: boolean;
}

export interface RemoteProjectJob {
	readonly id: string;
	readonly kind: "clone" | "choose" | "import" | "export" | "pullRequest";
	readonly name?: string;
	readonly missingSources?: number;
	readonly status: "confirming" | "running" | "done" | "declined" | "failed" | "cancelled";
}

export interface RemoteProjectCatalog {
	readonly version: string;
	readonly projects: readonly RemoteManagedProject[];
	readonly job?: RemoteProjectJob;
}

export type RemoteProjectChange = { readonly version: string } & (
	| { readonly action: "create" | "open"; readonly name: string }
	| { readonly action: "clone"; readonly url: string }
	| { readonly action: "cancelClone"; readonly jobId: string }
	| { readonly action: "choose" }
	| { readonly action: "import" }
	| { readonly action: "rename"; readonly projectId: string; readonly name: string }
	| { readonly action: "archive" | "unarchive" | "remove" | "chat" | "export"; readonly projectId: string }
);

export interface RemoteManagedWorktree {
	readonly id: string;
	readonly name: string;
	readonly snapshot: boolean;
	readonly undoable: boolean;
}

export interface RemoteGitWorkspace {
	readonly job?: RemoteProjectJob;
	readonly version: string;
	readonly current: string | null;
	readonly branches: readonly string[];
	readonly dirty: boolean;
	readonly hasHead: boolean;
	readonly canCommit: boolean;
	readonly truncated: boolean;
	readonly changes: readonly (RemoteGitStatusEntry & { readonly canStage: boolean; readonly canUnstage: boolean })[];
	readonly worktrees: readonly RemoteManagedWorktree[];
}

export type RemoteGitChange = { readonly projectId: string; readonly version: string } & (
	| { readonly action: "checkout" | "branch" | "worktree"; readonly branch: string }
	| { readonly action: "stage" | "unstage" | "preview"; readonly path: string }
	| { readonly action: "commit"; readonly message: string }
	| { readonly action: "pullRequest"; readonly number: number }
	| { readonly action: "chat" | "apply" | "undo" | "restore"; readonly worktreeId: string }
);

export type RemoteProjectResult =
	| {
			readonly status:
				| "saved"
				| "pending"
				| "busy"
				| "conflict"
				| "dirty"
				| "exists"
				| "missing"
				| "invalid"
				| "notRepo"
				| "unavailable"
				| "failed";
	  }
	| { readonly status: "session"; readonly session: RemoteSessionSummary }
	| { readonly status: "applied"; readonly applied: number; readonly unresolved: number }
	| { readonly status: "preview"; readonly diff: RemoteGitDiffResponse };

export interface RemoteSessionSummary {
	readonly id: string;
	readonly projectCwd: string;
	readonly projectName: string;
	readonly title: string;
	readonly preview?: string;
	readonly updatedAt: number;
	readonly status: RemoteSessionStatus;
	readonly pendingPlanReview?: boolean;
	/** True when the desktop currently holds a live runtime instance for it. */
	readonly live: boolean;
	/** Set while the session is pinned (the desktop sidebar's pin); newer pins sort first. */
	readonly pinnedAt?: number;
	/**
	 * Workspace the session belongs to: a conversation's own membership, or its project's.
	 * Missing means the main workspace, or a desktop without workspaces.
	 */
	readonly spaceId?: string;
	/** Set when the session runs in a Git worktree of its project instead of the project directory (ADR-0172). */
	readonly worktree?: RemoteSessionWorktree;
	/** Explicitly resumable desktop session listed for the automation editor. */
	readonly canBindAutomation?: boolean;
}

export interface RemoteSessionWorktree {
	/** Branch checked out there; missing when HEAD is detached or the worktree is gone. */
	readonly branch?: string;
	/** The worktree directory was deleted, so the session can no longer be opened; only deleting it is left. */
	readonly removed?: boolean;
}

export interface RemoteSessionQueueEntry {
	readonly id: string;
	readonly behavior: "steer" | "followUp";
	readonly kind: "message" | "context_compaction";
	/** Bounded text for presentation. Runtime prompt context and attachment paths are never included. */
	readonly displayText: string;
}

export interface RemoteSessionQueue {
	readonly paused: boolean;
	readonly entries: readonly RemoteSessionQueueEntry[];
	readonly hasMore?: boolean;
}

/** Display-only descriptions. Attachment references and product-authored context stay on the desktop. */
export interface RemoteQueueMaterials {
	readonly id: string;
	readonly files: readonly { readonly name: string; readonly kind: "file" | "directory" | "image" }[];
	readonly imageCount: number;
	readonly contextCount: number;
	readonly resourceCount: number;
}

export type RemoteSessionQueueAction =
	| { readonly action: "list" | "resume" }
	| { readonly action: "swap"; readonly firstId: string; readonly secondId: string }
	| { readonly action: "guide"; readonly itemId: string }
	| { readonly action: "remove"; readonly itemId: string; readonly draftId?: string };

export type RemoteSessionTagRequest =
	| { readonly action: "list" }
	| { readonly action: "create"; readonly version: string; readonly name: string; readonly color: string }
	| {
			readonly action: "update";
			readonly version: string;
			readonly id: string;
			readonly name: string;
			readonly color: string;
	  }
	| { readonly action: "delete"; readonly version: string; readonly id: string }
	| { readonly action: "assign"; readonly version: string; readonly id: string; readonly assigned: boolean };

export interface RemoteSessionTags {
	readonly version: string;
	readonly tags: readonly {
		readonly id: string;
		readonly name: string;
		readonly color: string;
		readonly assigned: boolean;
	}[];
}

export interface RemoteSessionSearchRequest {
	readonly query: string;
	readonly limit?: number;
	readonly sourceKind?: "conversation" | "project" | "batch" | "claw";
	readonly projectCwd?: string;
	readonly modifiedFrom?: number;
	readonly modifiedBefore?: number;
	readonly tagId?: string;
	/** Last visible result's opaque session ID. */
	readonly before?: string;
}

export interface RemoteSessionSearchResult {
	readonly session: RemoteSessionSummary;
	readonly snippet: string;
}

/** A question or reply on the active branch, identified by the same ID as session.history. */
export interface RemoteTimelineHit {
	readonly id: string;
	readonly kind: "user" | "assistant";
	readonly snippet: string;
	readonly at?: number;
}

/** Visible user turns in reverse chronological order. Sibling IDs never leave the desktop. */
export interface RemoteMessageVersion {
	/** Presence enables material edits. An empty list permits the first upload. Nonempty lists exclude legacy text edits and deletes. */
	readonly materials?: readonly {
		readonly kind: "file" | "directory" | "image" | "reference";
		readonly name?: string;
	}[];
	readonly entryId: string;
	readonly text: string;
	readonly canEdit: boolean;
	readonly index: number;
	readonly count: number;
}

export type RemoteMessageVersionChange = { readonly version: string; readonly entryId: string } & (
	| { readonly action: "edit"; readonly text: string }
	| {
			readonly action: "editWithMaterials";
			readonly text: string;
			readonly keep: readonly number[];
			readonly attachments?: readonly string[];
	  }
	| { readonly action: "previous" | "next" | "fork" | "delete" }
);

const GOAL_STATUSES = ["active", "paused", "blocked", "usage_limited", "complete"] as const;
const GOAL_REASONS = [
	"restored",
	"executionFailed",
	"noProgress",
	"sessionStartFailed",
	"sessionResumeFailed",
] as const;

export interface RemoteSessionGoal {
	readonly goalId: string;
	readonly objective: string;
	readonly status: (typeof GOAL_STATUSES)[number];
	readonly reason?: (typeof GOAL_REASONS)[number];
	readonly detail?: string;
	readonly truncated?: true;
	readonly tokensUsed: number;
	readonly timeUsedSeconds: number;
	readonly continuationCount: number;
}

export type RemoteGoalAction =
	| { readonly action: "read" }
	| { readonly action: "start"; readonly objective: string; readonly goalId?: string }
	| {
			readonly action: "pause" | "resume" | "clear";
			readonly goalId: string;
			readonly status: RemoteSessionGoal["status"];
	  };

export interface RemoteSessionState {
	/** Omission preserves the previous goal. A null value explicitly clears it. */
	readonly goal?: RemoteSessionGoal | null;
	readonly historyChanged?: true;
	/** A full queue snapshot when present. Omission on a state delta preserves the preceding queue. */
	readonly queue?: RemoteSessionQueue;
	readonly status: RemoteSessionStatus;
	readonly pendingPlanReview?: boolean;
	/** Human-readable detail such as "compacting" or a retry counter. */
	readonly detail?: string;
	/** Display name of the session's model. */
	readonly model?: string;
	/** `provider/modelId`, as `session.configure` takes it. */
	readonly modelKey?: string;
	/** The session's current thinking level, e.g. "off" or "high". */
	readonly thinkingLevel?: string;
	readonly contextPercent?: number;
	readonly error?: { readonly code: string; readonly message: string };
	/** Present while the desktop waits for an answer that the phone may give. */
	readonly pendingQuestion?: RemoteQuestionRequest;
}

export interface RemoteQuestionOption {
	readonly label: string;
	readonly description: string;
}

export type RemoteApprovalValue = string | boolean | number | string[];

export interface RemoteApprovalField {
	readonly key: string;
	readonly kind: "string" | "number" | "integer" | "boolean" | "single-select" | "multi-select";
	readonly title: string;
	readonly description?: string;
	readonly required: boolean;
	readonly defaultValue?: RemoteApprovalValue;
	readonly format?: "email" | "uri" | "date" | "date-time";
	readonly minLength?: number;
	readonly maxLength?: number;
	readonly minimum?: number;
	readonly maximum?: number;
	readonly minItems?: number;
	readonly maxItems?: number;
	readonly options?: readonly { readonly value: string; readonly label: string }[];
}

export interface RemoteApproval {
	readonly requestId: string;
	readonly kind: "sandbox" | "mcp" | "action";
	readonly title: string;
	readonly sessionId?: string;
	readonly sessionTitle?: string;
	readonly message?: string;
	readonly scope?: string;
	readonly target?: string;
	readonly details?: string;
	readonly fields?: readonly RemoteApprovalField[];
	readonly expiresAt?: number;
	readonly desktopOnly?: boolean;
}

export interface RemoteApprovalAnswer {
	readonly requestId: string;
	readonly kind: RemoteApproval["kind"];
	readonly decision: "allow_once" | "deny";
	readonly content?: Readonly<Record<string, RemoteApprovalValue>>;
}

export interface RemoteQuestionItem {
	readonly question: string;
	readonly header: string;
	readonly options: readonly RemoteQuestionOption[];
	readonly multiSelect?: boolean;
}

export interface RemoteQuestionRequest {
	readonly requestId: string;
	readonly questions: readonly RemoteQuestionItem[];
}

export interface RemoteQuestionAnswer {
	readonly question: string;
	readonly answers: readonly string[];
}

export type RemoteToolPhase = "generating" | "started" | "updated" | "phase" | "completed" | "failed";

/** A rich image, video, or Office/PDF output extracted from a tool call result. */
export interface RemoteToolMedia {
	readonly kind: "image" | "video" | "file";
	/** Path the phone passes to `file.stat` / `file.read` (desktop resolves and enforces preview sandboxing). */
	readonly path: string;
	readonly name: string;
	readonly mimeType: string;
	readonly title?: string;
	readonly width?: number;
	readonly height?: number;
	readonly durationSeconds?: number;
}

export interface RemoteToolEvent {
	readonly toolCallId: string;
	readonly toolName: string;
	readonly phase: RemoteToolPhase;
	readonly args?: string;
	readonly result?: string;
	readonly label?: string;
	readonly durationMs?: number;
	readonly media?: readonly RemoteToolMedia[];
}

export type RemoteMessageEvent =
	| {
			readonly kind: "user";
			readonly text: string;
			readonly at: number;
			readonly materials?: RemoteMessageVersion["materials"];
	  }
	| { readonly kind: "assistant_delta"; readonly text: string }
	| { readonly kind: "thinking_delta"; readonly text: string }
	| { readonly kind: "turn_end"; readonly at: number };

export interface RemoteToolCallSummary {
	readonly toolCallId: string;
	readonly toolName: string;
	readonly args?: string;
	readonly result?: string;
	readonly isError?: boolean;
	readonly durationMs?: number;
	readonly media?: readonly RemoteToolMedia[];
}

/**
 * Most characters `tool.result` returns. A sealed frame carries at most ~1 MB of JSON;
 * a longer result answers `too_large` and the phone keeps the preview.
 */
export const REMOTE_MAX_TOOL_RESULT_CHARS = 512 * 1024;

/** Most characters of serialized JSON one `action.run` returns, for the same reason. */
export const REMOTE_MAX_ACTION_RESULT_CHARS = 512 * 1024;

/** `tool.call`: a tool call's whole arguments and result, for a view that renders them (ADR-0173). */
export interface RemoteToolCall {
	readonly toolCallId: string;
	readonly toolName: string;
	/** The complete arguments as JSON text; events and history carry only a preview. */
	readonly args: string;
	readonly result?: string;
	readonly isError?: boolean;
}

/** `tool.result`: a tool call's whole result, where events and history carry a preview. */
export interface RemoteToolResult {
	readonly toolCallId: string;
	readonly toolName: string;
	/** The result's text content, as the model saw it. */
	readonly result: string;
	readonly isError: boolean;
}

/**
 * One installed plugin's Module Federation bundle, as a phone's plugin view host needs it to
 * load and activate the plugin (ADR-0173).
 */
export interface RemotePluginBundle {
	readonly id: string;
	readonly version: string;
	/** Opaque cache key: an installed plugin's `version`; a dev-linked plugin's adds its reload token. */
	readonly revision: string;
	readonly remoteName: string;
	readonly expose: string;
	/** Path inside the plugin directory, e.g. `dist/mf-manifest.json`. */
	readonly entry: string;
	readonly styles: readonly string[];
	/** Language code to a path inside the plugin directory, e.g. `{ en: "locales/en.json" }`. */
	readonly locales: Readonly<Record<string, string>>;
	readonly defaultLocale: string;
	readonly permissions: readonly string[];
}

/** A tool whose call row a plugin replaces with its own component. */
export interface RemotePluginView {
	readonly toolName: string;
	readonly plugin: RemotePluginBundle;
}

/** `plugin.views` response and event payload. */
export interface RemotePluginViews {
	/** Fingerprint of the host page build (hash of its `index.html`); a phone caches the host files by it. */
	readonly hostVersion: string;
	readonly views: readonly RemotePluginView[];
}

/**
 * `plugin.asset`: without `pluginId` it reads a host page file and `revision` is the `hostVersion`;
 * with `pluginId` it reads a file of that plugin and `revision` is the bundle's `revision`.
 * A stale `revision` answers `file_changed` and the phone asks `plugin.views` again.
 */
export interface RemotePluginAssetRequest {
	readonly pluginId?: string;
	readonly revision: string;
	readonly path: string;
	readonly offset?: number;
	/** Defaults to and is capped at `REMOTE_FILE_CHUNK_BYTES`; phones pass a smaller one over P2P. */
	readonly length?: number;
}

export interface RemotePluginAssetChunk {
	/** Base64, at most `REMOTE_FILE_CHUNK_BYTES` bytes before encoding. */
	readonly data: string;
	readonly offset: number;
	/** Whole file size in bytes. */
	readonly size: number;
	readonly mimeType: string;
}

/** `plugin.call`: the only plugin `ctx` methods a phone's view host may reach (ADR-0173). */
export interface RemotePluginCallRequest {
	readonly pluginId: string;
	readonly method: "storage.list" | "storage.readFile" | "storage.writeFile";
	readonly args: readonly unknown[];
}

export type RemoteTranscriptEntry =
	| {
			readonly kind: "user";
			readonly id: string;
			readonly text: string;
			readonly at?: number;
			readonly materials?: RemoteMessageVersion["materials"];
	  }
	| {
			readonly kind: "assistant";
			readonly id: string;
			readonly text: string;
			readonly thinking?: string;
			readonly toolCalls: readonly RemoteToolCallSummary[];
			readonly at?: number;
			readonly error?: string;
	  }
	| { readonly kind: "marker"; readonly id: string; readonly text: string; readonly at?: number };

/** A model the session can switch to, with the thinking levels it accepts. */
export interface RemoteModelOption {
	/** `provider/modelId`. */
	readonly key: string;
	readonly name: string;
	readonly provider: string;
	/** Empty when the model has no thinking control; otherwise includes "off" or "none". */
	readonly thinkingLevels: readonly string[];
	readonly defaultThinkingLevel?: string;
	readonly supportsImage: boolean;
}

/**
 * A skill the phone may reference by writing `@skill:<name>` into a prompt. Already filtered and ordered as the desktop
 * composer's picker shows them.
 */
export interface RemoteSkillOption {
	/** What the token carries; the agent looks the skill up by it. */
	readonly name: string;
	/** Display name; omitted when it equals `name`. */
	readonly alias?: string;
	readonly description: string;
	readonly type: "skill";
	/** Where it was installed: `builtin`, `plugin`, `user`, `project`, `market`, `agents-user`… */
	readonly source: string;
	/** False when the skill is installed but currently toggled off on the desktop. */
	readonly enabled?: boolean;
}

export type RemoteUploadKind = "image" | "file";

/**
 * Raw bytes per upload frame. With chunkedUploads the complete file may
 * reach REMOTE_MAX_FILE_BYTES. Only the final response supplies an uploadId.
 */
export const REMOTE_MAX_UPLOAD_BYTES = 700 * 1024;

/**
 * A file or folder the phone may look at, as `file.list` and `file.stat` describe it.
 *
 * `path` is the desktop's canonical form and what the phone passes back to
 * `file.stat`, `file.read` and `file.list`: relative to the session's working
 * directory inside it (the directory itself is ""), `~/…` under the home
 * directory, absolute anywhere else. The phone never builds paths itself
 *
 */
export interface RemoteFileEntry {
	readonly name: string;
	readonly path: string;
	readonly isDirectory: boolean;
	readonly size: number;
	/** Milliseconds since the epoch. */
	readonly modifiedAt: number;
}

/** A computer file or directory selected by its session-relative path and desktop-issued identity. */
export interface RemoteFileReference {
	readonly id: string;
	readonly path: string;
	readonly isDirectory: boolean;
}

type RemoteManagedPath = { readonly path: string; readonly isDirectory: boolean };
type RemoteManagedSelection = RemoteManagedPath & { readonly version: string };
export type RemoteFileManagementRequest =
	| { readonly action: "createFile" | "createFolder"; readonly directory: string; readonly name: string }
	| ({ readonly action: "inspect"; readonly size: number; readonly modifiedAt: number } & RemoteManagedPath)
	| ({ readonly action: "rename"; readonly name: string } & RemoteManagedSelection)
	| ({ readonly action: "move"; readonly directory: string } & RemoteManagedSelection)
	| ({ readonly action: "copy"; readonly directory: string; readonly name: string } & RemoteManagedSelection)
	| ({ readonly action: "trash"; readonly confirmed: true } & RemoteManagedSelection);

export type RemoteFileManagementResult =
	| { readonly status: "ready"; readonly version: string; readonly count: number; readonly bytes: number }
	| { readonly status: "changed"; readonly path: string }
	| { readonly status: "exists" | "conflict" | "busy" | "unsupported" | "tooLarge" };

export interface RemoteFileInfo extends RemoteFileEntry {
	/** Guessed from the extension; a chunk's `mimeType` says what was actually sent (scaled images arrive as JPEG). */
	readonly mimeType: string;
	/** The home directory abbreviated to `~`, for showing where the file lives. */
	readonly displayPath: string;
}

/** One chunk of `file.read`. */
export interface RemoteFileChunk {
	/** base64 of at most `REMOTE_FILE_CHUNK_BYTES`. */
	readonly data: string;
	readonly offset: number;
	/** Size of the whole content being read, which for images is the scaled-down copy. */
	readonly totalSize: number;
	readonly modifiedAt: number;
	readonly mimeType: string;
}

/** Most bytes one `file.read` returns; a chunk has to fit a sealed frame, like an upload. */
export const REMOTE_FILE_CHUNK_BYTES = 700 * 1024;

/** Largest file the phone may preview, the desktop's own preview limit. */
export const REMOTE_MAX_FILE_BYTES = 10 * 1024 * 1024;

/** Largest video, audio, or Office/PDF document the phone may stream chunk-by-chunk. */
export const REMOTE_MAX_MEDIA_FILE_BYTES = 64 * 1024 * 1024;

/**
 * The desktop's screen as the phone may see it. `stopped` while no phone
 * subscribes; `permission_denied` when macOS withholds Screen Recording, so the phone
 * explains it instead of showing black; `unavailable` when capture failed otherwise.
 */
export type RemoteScreenState = "stopped" | "streaming" | "permission_denied" | "unavailable";

/**
 * Whether taps and keys reach the desktop: `permission_denied` when macOS withholds
 * Accessibility, `unsupported` on a system without input injection.
 */
export type RemoteInputState = "ready" | "permission_denied" | "unsupported";

export interface RemoteScreenStatus {
	readonly screen: RemoteScreenState;
	readonly input: RemoteInputState;
}

/**
 * The pointer as the desktop shows it now (arrow, I-beam, hand…), for a phone that draws
 * the pointer itself where its finger put it instead of waiting for the video. Sizes are
 * in the desktop's points; `screenWidth` is the display's, so the phone can scale it.
 */
export interface RemoteScreenCursor {
	/** base64 PNG. */
	readonly image: string;
	readonly width: number;
	readonly height: number;
	/** The point of the image that is the pointer's position, from its top-left. */
	readonly hotspotX: number;
	readonly hotspotY: number;
	readonly screenWidth: number;
}

export interface RemoteDeviceStatus {
	readonly deviceName: string;
	readonly osLabel?: string;
	readonly lanEndpoints: readonly string[];
	readonly relayEnabled: boolean;
	readonly runningSessionCount: number;
	/**
	 * Whether the phone this status goes to may view and operate the desktop's screen.
	 * Desktops before it leave it out; they let every phone view.
	 */
	readonly desktopControl?: boolean;
	/**
	 * The relay this desktop uses now, when access away from its network is on. A phone
	 * that paired with another relay switches to this one. Older desktops leave it out.
	 */
	readonly relayBaseUrl?: string;
	/**
	 * Whether the desktop answers `file.list`, `file.stat` and `file.read`.
	 * The phone learns it here rather than from the handshake, whose `hello_ack` does not
	 * carry the desktop's capabilities. Older desktops leave it out and drop the link on
	 * those methods, so the phone must not send them.
	 */
	readonly fileRead?: boolean;
	/** Opens a versioned, local UTF-8 snapshot and permits conditional replacement. */
	readonly fileWrite?: boolean;
	readonly projectManagement?: boolean;
	readonly fileReferences?: boolean;
	readonly goalMode?: boolean;
	readonly knowledgeBatch?: boolean;
	readonly queueAttachments?: boolean;
	readonly automationAbort?: boolean;
	readonly knowledgeRecords?: boolean;
	readonly messageDeletion?: boolean;
	readonly sessionTimeline?: boolean;
	readonly sessionExport?: boolean;
	readonly sessionExportHtml?: boolean;
	readonly knowledgeSettings?: boolean;
	readonly automationNotifications?: boolean;
	readonly desktopIntegrations?: boolean;
	readonly sessionTerminal?: boolean;
	readonly sessionDiagnostics?: boolean;
	readonly desktopSsh?: boolean;
	readonly automationBinding?: boolean;
	readonly sessionAgents?: boolean;
	readonly automationModels?: boolean;
	readonly automationCalendar?: boolean;
	readonly automationAgents?: boolean;
	readonly automationDedicated?: boolean;
	readonly automationLatest?: boolean;
	readonly automationRetarget?: boolean;
	readonly automationEvents?: boolean;
	readonly automationProjectHistory?: boolean;
	readonly automationCron?: boolean;
	readonly taskOutput?: boolean;
	readonly fileManagement?: boolean;
	readonly messageVersions?: boolean;
	readonly queueEditing?: boolean;
	readonly teamMembers?: boolean;
	readonly teamManagement?: boolean;
	readonly teamAttachments?: boolean;
	readonly batchCreate?: boolean;
	readonly batchConfiguration?: boolean;
	readonly automationManagement?: boolean;
	readonly approvals?: boolean;
	/** Changes only on authorized links. Refetch on reconnect even when the revision is unchanged. */
	readonly approvalRevision?: number;
	/** Per-pairing address for opt-in notifications. Never a provider credential. */
	readonly pushRoute?: string;
	readonly pushEnabled?: boolean;
	/** Reviews both sides of the index for one changed file in the current session. */
	readonly gitDiff?: boolean;
	/**
	 * Whether the desktop answers `screen.subscribe` and captures only while a phone
	 * subscribes. Older desktops leave it out and stream whenever a P2P link
	 * is up; the iPhone does not open one to them.
	 */
	readonly screen?: boolean;
	/**
	 * Whether the desktop answers `tool.result` with a tool call's full result. Tool results
	 * in events and history are cut to a preview; a phone that renders a tool's output asks
	 * for the whole text. Older desktops leave it out and drop the link on that method.
	 */
	readonly toolResult?: boolean;
	/**
	 * Whether the desktop answers `action.run` for the plugin actions it offers to phones
	 * (read-only ones a plugin registered with `remote: true`). Older desktops leave it out
	 * and drop the link on that method.
	 */
	readonly actions?: boolean;
	/**
	 * Whether the desktop answers `plugin.views`, `plugin.asset`, `tool.call` and `plugin.call`
	 * so a phone can render plugin tool-call views in a WebView (ADR-0173). Older desktops leave
	 * it out and drop the link on those methods.
	 */
	readonly pluginViews?: boolean;
	/** Whether the desktop answers `automation.*` scheduled task requests. */
	readonly automations?: boolean;
	/** Whether the desktop answers `memory.read` and `memory.write` requests. */
	readonly memory?: boolean;
	/** Whether the desktop answers `resource.list` requests for cross-session resource library. */
	readonly resources?: boolean;
	/** Whether the desktop answers `session.activity` (Plan / Todo / background tasks). */
	readonly activity?: boolean;
	/** Whether the desktop answers `knowledge.*` requests. */
	readonly knowledge?: boolean;
	/** Whether the desktop answers `team.*` requests. */
	readonly teams?: boolean;
	/** Whether the desktop answers `batch.*` requests. */
	readonly batchTasks?: boolean;
	/** Whether the desktop answers `session.archive`, `session.archived.list`, `session.space`, and `skill.uninstall`. */
	readonly workspaceAdmin?: boolean;
	/** Enables chunked session and knowledge transfers. */
	readonly chunkedUploads?: boolean;
	readonly sessionSearch?: boolean;
	readonly sessionTags?: boolean;
	readonly advancedSearch?: boolean;
	readonly sessionQueue?: boolean;
}

// ---- Session Activity (Plan / Todo / Background Tasks) ----

export interface RemotePlanSnapshot {
	readonly content: string;
	readonly status: string;
	/** Set while a desktop plan review gate is actively awaiting approve / revise. */
	readonly pendingRequestId?: string;
	/** Current session permission mode (`default` or `plan`). */
	readonly permissionMode?: string;
}

export type RemoteActivityAction =
	| "kill_task"
	| "interrupt_subagent"
	| "clear_finished"
	| "clear_todos"
	| "set_permission_mode";

export type RemotePlanReviewDecision = "approve" | "revise" | "cancelled";

export interface RemoteGitStatusEntry {
	readonly path: string;
	readonly status: string;
}

export interface RemoteGitStatusResponse {
	readonly isRepo: boolean;
	readonly branch?: string;
	readonly entries: readonly RemoteGitStatusEntry[];
	readonly truncated?: boolean;
}

export interface RemoteGitDiffResponse {
	readonly path: string;
	readonly staged: string;
	readonly unstaged: string;
	readonly binary: boolean;
	readonly truncated: boolean;
}

export interface RemoteFileEdit {
	readonly text: string;
	/** Opaque desktop revision. The phone must echo it on save. */
	readonly version: string;
}

export interface RemoteTodoItem {
	readonly id: string;
	readonly content: string;
	readonly status: string;
	readonly activeForm?: string;
}

export interface RemoteBackgroundTask {
	readonly id: string;
	readonly kind: "bash" | "subagent" | "mcp";
	readonly title: string;
	readonly status: string;
	readonly detail?: string;
}

export interface RemoteSessionActivitySnapshot {
	readonly plan?: RemotePlanSnapshot;
	readonly permissionMode?: string;
	readonly todos: readonly RemoteTodoItem[];
	readonly backgroundTasks: readonly RemoteBackgroundTask[];
}

// ---- Knowledge Base ----

const knowledgeItemKinds = [
	"reply",
	"tool",
	"auth",
	"billing",
	"rate",
	"context",
	"model",
	"network",
	"timeout",
	"aborted",
	"error",
] as const;

export interface RemoteKnowledgeRecord {
	readonly id: string;
	readonly updatedAt: number;
	readonly newerId?: string;
	readonly olderId?: string;
	readonly truncated: boolean;
	readonly items: readonly { readonly kind: (typeof knowledgeItemKinds)[number]; readonly text: string }[];
}

export interface RemoteKnowledgeBase {
	readonly id: string;
	readonly name: string;
	readonly isDefault: boolean;
	readonly updatedAt: number;
	readonly fileCount: number;
}

export interface RemoteKnowledgeEntry {
	readonly id: string;
	readonly name: string;
	readonly type: "file" | "directory";
	readonly size: number;
	readonly childCount: number;
	readonly status?: string;
	readonly hasWiki: boolean;
	/** Opaque selection revision. Only a versioned row can be modified in a batch. */
	readonly revision?: string;
}

export interface RemoteKnowledgeListResponse {
	readonly processing: boolean;
	readonly bases: readonly RemoteKnowledgeBase[];
}

export interface RemoteKnowledgeDirResponse {
	readonly kbId: string;
	readonly relPath: string;
	readonly entries: readonly RemoteKnowledgeEntry[];
}

export interface RemoteKnowledgeReadResponse {
	readonly name: string;
	readonly mimeType: string;
	readonly dataBase64: string;
	readonly size: number;
	readonly isWiki: boolean;
}

// ---- Agent Teams ----

interface ReviewedTeam {
	readonly teamId: string;
	readonly teamRevision: number;
}

export interface RemoteAgentProfileSummary {
	readonly editableRevision?: number;
	readonly deleteImpact?: readonly (ReviewedTeam & {
		readonly teamName: string;
		readonly deletesTeam: boolean;
		readonly nextLeaderName?: string;
	})[];
	/** Only profiles in the shared library can join a team. */
	readonly libraryHandle?: string;
	readonly id: string;
	readonly name: string;
	readonly role: string;
	readonly description: string;
	readonly modelKey?: string;
}

export interface RemoteTeamMemberSummary {
	readonly bindingKind?: "reference" | "copy";
	/** The public override only. Private member instructions stay on the desktop. */
	readonly responsibility?: string;
	readonly id: string;
	readonly handle: string;
	readonly name: string;
	readonly role: string;
	readonly isLeader: boolean;
}

/** A structured team mention emitted by a mobile composer. Offsets are UTF-16. */
export interface RemoteTeamMessageMention {
	readonly participantId: string;
	readonly handle: string;
	readonly start: number;
	readonly end: number;
}

export interface RemoteTeamSummary {
	readonly maxAutomaticRetries?: number;
	/** Omitted for provider-owned teams and on older hosts. */
	readonly editableRevision?: number;
	readonly id: string;
	readonly name: string;
	readonly description: string;
	readonly leaderMemberId: string;
	readonly members: readonly RemoteTeamMemberSummary[];
}

export type RemoteTeamMemberChange = {
	readonly leader: boolean;
	/** Omit to preserve the current override, send an empty string to clear it. */
	readonly responsibility?: string;
} & (
	| { readonly kind: "existing"; readonly memberId: string }
	| { readonly kind: "new"; readonly agentProfileId: string; readonly bindingKind: "reference" | "copy" }
);

type TeamFields = { readonly name: string; readonly description: string; readonly maxAutomaticRetries: number };
type ProfileFields = { readonly name: string; readonly description: string; readonly mentionHandle: string };
type ProfileTarget = { readonly agentProfileId: string; readonly expectedRevision: number };

export type RemoteTeamManagementRequest =
	| ({ readonly action: "createAgent" } & ProfileFields)
	| ({ readonly action: "updateAgent" } & ProfileTarget & ProfileFields)
	| ({ readonly action: "deleteAgent"; readonly reviewedTeams: readonly ReviewedTeam[] } & ProfileTarget)
	| ({
			readonly action: "createTeam";
			readonly members: readonly Extract<RemoteTeamMemberChange, { kind: "new" }>[];
	  } & TeamFields)
	| ({ readonly action: "updateTeam" } & TeamFields & RemoteTeamMembersRequest)
	| { readonly action: "deleteTeam"; readonly teamId: string; readonly expectedRevision: number };

export interface RemoteTeamMembersRequest {
	readonly teamId: string;
	readonly expectedRevision: number;
	readonly members: readonly RemoteTeamMemberChange[];
	/** Every current member is either retained or explicitly removed. */
	readonly removedMemberIds: readonly string[];
}

export interface RemoteTeamSessionSummary {
	readonly id: string;
	readonly teamId: string;
	readonly teamName: string;
	readonly title: string;
	readonly coordinationSessionPath: string;
	readonly updatedAt: number;
}

export interface RemoteTeamMessage {
	readonly id: string;
	readonly role: string;
	readonly senderId?: string;
	readonly senderName?: string;
	readonly attachmentNames?: readonly string[];
	readonly content: string;
	readonly timestamp: number;
}

export interface RemoteTeamActivity {
	readonly memberId: string;
	readonly memberName: string;
	readonly status: string;
	readonly detail?: string;
}

export interface RemoteTeamSessionSnapshot {
	readonly session: RemoteTeamSessionSummary;
	readonly messages: readonly RemoteTeamMessage[];
	readonly activities: readonly RemoteTeamActivity[];
}

export interface RemoteTeamCatalogResponse {
	readonly agents: readonly RemoteAgentProfileSummary[];
	readonly teams: readonly RemoteTeamSummary[];
	readonly sessions: readonly RemoteTeamSessionSummary[];
}

// ---- Batch Tasks ----

/** Create pending work from local project folders already visible on the computer. */
export interface RemoteBatchCreateRequest {
	readonly configuration?: RemoteBatchConfiguration;
	readonly name: string;
	readonly prompt: string;
	readonly folders: readonly string[];
	readonly concurrency: number;
	readonly executionMode: "sandbox" | "full-access";
}

export interface RemoteBatchConfiguration {
	readonly modelKey?: string;
	readonly skills: readonly string[];
	readonly timeoutMinutes: number;
	readonly artifactPatterns: readonly string[];
	readonly notifyEnabled: boolean;
}

export interface RemoteBatchRevision {
	readonly projectId: string;
	readonly updatedAt: number;
}

export interface RemoteBatchUpdateRequest extends RemoteBatchRevision {
	readonly prompt: string;
	readonly folders: readonly string[];
	readonly concurrency: number;
	readonly executionMode: "sandbox" | "full-access" | "inherit";
	readonly configuration: RemoteBatchConfiguration;
}

export type RemoteBatchRecovery = RemoteBatchRevision &
	(
		| { readonly action: "resume"; readonly taskId: string; readonly text: string }
		| { readonly action: "retry" | "reset"; readonly taskIds: readonly string[] }
	);

export interface RemoteBatchTaskItem {
	readonly id: string;
	readonly name: string;
	readonly status: string;
	readonly error?: string;
	readonly sessionId?: string;
	readonly updatedAt: number;
}

export interface RemoteBatchProjectSummary {
	readonly id: string;
	readonly name: string;
	readonly prompt: string;
	readonly concurrency: number;
	readonly executionMode?: "sandbox" | "full-access" | "inherit";
	readonly total: number;
	readonly completed: number;
	readonly running: number;
	readonly failed: number;
	readonly pending: number;
	readonly paused: number;
	readonly updatedAt: number;
	readonly tasks: readonly RemoteBatchTaskItem[];
}

export type RemoteBatchAction =
	| "start_project"
	| "stop_project"
	| "reset_project"
	| "run_task"
	| "retry_task"
	| "stop_task"
	| "resume_task"
	| "delete_task"
	| "delete_project";

// ---- Workspace Admin (Archives / Spaces / Skill Uninstall) ----

export interface RemoteArchivedSession {
	readonly id: string;
	readonly path: string;
	readonly title: string;
	readonly projectCwd: string;
	readonly projectName: string;
	readonly archivedAt: number;
}

export type RemoteResourceCategory = "image" | "video" | "document" | "code" | "other";

export type RemoteResourceOrigin = "upload" | "tool_media" | "tool_file" | "reply_link";

export interface RemoteResourceItem {
	readonly id: string;
	readonly sessionId: string;
	readonly sessionTitle: string;
	readonly projectCwd: string;
	readonly projectName: string;
	readonly path: string;
	readonly displayPath: string;
	readonly name: string;
	readonly mimeType: string;
	readonly category: RemoteResourceCategory;
	readonly origin: RemoteResourceOrigin;
	readonly size: number;
	readonly modifiedAt: number;
}

export interface RemoteResourceListRequest {
	readonly category?: RemoteResourceCategory;
	readonly query?: string;
	readonly sessionId?: string;
	readonly limit?: number;
}

export interface RemoteResourceListResponse {
	readonly items: readonly RemoteResourceItem[];
}

export type RemoteAutomationScheduleKind = "once" | "hourly" | "daily" | "weekly" | "monthly" | "interval" | "custom";

const automationPresetFields = ["at", "hour", "minute", "weekdays", "everyMinutes", "monthDays", "lastDay"] as const;

type RemoteAutomationPreset =
	| { readonly scheduleKind: "hourly"; readonly minute: number }
	| {
			readonly scheduleKind: "monthly";
			readonly hour: number;
			readonly minute: number;
			readonly monthDays: readonly number[];
			readonly lastDay: boolean;
	  }
	| { readonly scheduleKind: "once"; readonly at: number }
	| { readonly scheduleKind: "daily"; readonly hour: number; readonly minute: number }
	| {
			readonly scheduleKind: "weekly";
			readonly hour: number;
			readonly minute: number;
			readonly weekdays: readonly number[];
	  }
	| { readonly scheduleKind: "interval"; readonly everyMinutes: number };

/** Omit timing to keep an existing desktop schedule. Custom schedules require automationCron and automationCalendar. */
export type RemoteAutomationTiming =
	| (RemoteAutomationPreset & { readonly cron?: never })
	| ({ readonly scheduleKind: "custom"; readonly cron: string } & {
			readonly [key in (typeof automationPresetFields)[number]]?: never;
	  });

/** Only explicit choices travel across the wire. No credentials or provider configuration. */
export interface RemoteAutomationModel {
	readonly key: string;
	readonly reasoning?: string;
}

/** Read-only settings. No command, endpoint identity, delivery address or template. */
export interface RemoteAutomationPolicy {
	/** Effective timeout in seconds. Absent when there is no precheck. */
	readonly precheckTimeoutSeconds?: number;
	readonly webhooks?: { readonly count: number; readonly when: "always" | "success" | "failure" };
	readonly notifyClaw: boolean;
}

export interface RemoteAutomationTask {
	/** Absent on older desktops. A policy with all settings off is still reported. */
	readonly policy?: RemoteAutomationPolicy;
	readonly agentProfileId?: string;
	readonly agentName?: string;
	readonly model?: RemoteAutomationModel;
	readonly id: string;
	readonly name: string;
	readonly prompt: string;
	readonly enabled: boolean;
	readonly scheduleKind: RemoteAutomationScheduleKind;
	readonly scheduleSummary: string;
	readonly projectCwd: string;
	readonly projectName: string;
	readonly running: boolean;
	readonly runId?: string;
	/** Original creation time in Unix milliseconds. Absent on older desktops. */
	readonly createdAt?: number;
	readonly lastRunAt?: number;
	readonly lastStatus?: string;
	readonly nextRunAt?: number;
	readonly suspendedReason?: string;
	readonly updatedAt?: number;
	readonly timing?: RemoteAutomationTiming;
	readonly targetMode?: "new-session" | "same-session";
	/** The same opaque ID as session.list. The session file path stays on the desktop. */
	readonly boundSessionId?: string;
}

export interface RemoteAutomationUpdateRequest {
	/** Omit to keep a task's expert. Null clears the selection for future sessions. */
	readonly agentProfileId?: string | null;
	/** Absent preserves the selection. Null returns to the desktop default. */
	readonly model?: RemoteAutomationModel | null;
	readonly id: string;
	readonly updatedAt: number;
	readonly name: string;
	readonly prompt: string;
	readonly timing?: RemoteAutomationTiming;
	/** Absent keeps the target. Null selects the default conversation folder. */
	readonly projectCwd?: string | null;
}

export const REMOTE_AUTOMATION_HISTORY_PAGE_SIZE = 20;

export interface RemoteAutomationRun {
	/** Required for aggregate records. Their id is a project history cursor, not a stop handle. */
	readonly taskName?: string;
	readonly id: string;
	readonly startedAt: number;
	readonly status: "running" | "success" | "failed" | "aborted" | "skipped" | "missed";
	readonly sessionId?: string;
	readonly preview?: string;
	readonly error?: string;
	readonly reason?: string;
	readonly missedCount?: number;
	readonly durationMs?: number;
	/** Epoch milliseconds of the last missed run when the desktop groups misses. */
	readonly missedUntil?: number;
	/** Never transmit channel names or the notification provider's error text. */
	readonly notificationFailed?: boolean;
}

export interface RemoteAutomationProjectHistory extends RemoteAutomationHistory {
	readonly records: readonly (RemoteAutomationRun & { readonly taskName: string })[];
}

export interface RemoteAutomationHistory {
	readonly records: readonly RemoteAutomationRun[];
	readonly hasMore: boolean;
}

/** Only the original schedules may omit fields supplied by the legacy create defaults. */
export type RemoteAutomationCreateRequest = {
	readonly agentProfileId?: string;
	readonly name: string;
	readonly prompt: string;
	readonly projectCwd?: string;
	readonly enabled?: boolean;
	readonly model?: RemoteAutomationModel;
	readonly hour?: number;
	readonly minute?: number;
	readonly weekdays?: readonly number[];
	readonly everyMinutes?: number;
	readonly at?: number;
} & (
	| { readonly scheduleKind: "daily" | "weekly" | "interval" | "once"; readonly cron?: never }
	| Extract<RemoteAutomationTiming, { scheduleKind: "hourly" | "monthly" | "custom" }>
);

export interface RemoteMemoryFile {
	readonly content: string;
	readonly exists: boolean;
	readonly label?: string;
}

export interface RemoteMemorySnapshot {
	readonly user: RemoteMemoryFile;
	readonly project?: RemoteMemoryFile;
}

/** Sealed follow-up to a manual pairing approval; carries the long-lived credential. */
export interface RemoteDevicePaired {
	readonly pairingId: string;
	readonly mobileSecret: string;
	readonly desktopName: string;
	readonly lanEndpoints: readonly string[];
	readonly relayBaseUrl?: string;
}

export interface RemoteDiagnosticsSnapshot extends RemoteDeviceStatus {
	readonly liveSessionCount: number;
	readonly cpu?: string;
	readonly ram?: string;
}

/** Either a legacy single frame or a sequential transfer. No top-level data on chunks:
 * a legacy desktop must never save the first chunk as the entire file. */
export type RemoteUploadBody =
	| { readonly data: string; readonly chunk?: never }
	| {
			readonly data?: never;
			readonly chunk:
				| { readonly transferId?: string; readonly offset: number; readonly total: number; readonly data: string }
				| { readonly transferId: string; readonly cancel: true };
	  };
export type RemoteUploadProgress =
	| { readonly transferId: string; readonly nextOffset: number }
	| { readonly cancelled: true };

interface RemoteTextCursor {
	readonly snapshot?: string;
	readonly offset?: number;
}

interface RemoteTextPage {
	readonly snapshot: string;
	readonly offset: number;
	readonly total: number;
	readonly text: string;
}

export interface RemoteRequestPayloads {
	readonly "project.list": undefined;
	readonly "project.catalog": undefined;
	readonly "project.manage": RemoteProjectChange;
	readonly "project.git.branches": { readonly projectId: string };
	readonly "project.git.change": RemoteGitChange;
	/** After hasMore, pass the last visible session ID as before. The desktop returns at most 80 rows per page. */
	readonly "session.list":
		| { readonly projectCwd?: string; readonly limit?: number; readonly before?: string }
		| undefined;
	readonly "session.create":
		| {
				readonly projectCwd?: string;
				/** Workspace for a new conversation; ignored for projects, `"main"` and unknown ids. */
				readonly spaceId?: string;
		  }
		| undefined;
	/** Searches readable desktop sessions beyond the loaded list. At most 200 UTF-16 units, 1–50 hits. */
	readonly "session.search": RemoteSessionSearchRequest;
	readonly "session.tags": RemoteSessionTagRequest;
	readonly "session.goal": RemoteGoalAction;
	readonly "session.queue": RemoteSessionQueueAction;
	readonly "session.versions": { readonly before?: string; readonly version?: string };
	readonly "session.versions.change": RemoteMessageVersionChange;
	readonly "session.queue.draft": { readonly itemId: string; readonly includeAttachments?: true };
	readonly "session.open": undefined;
	/**
	 * Without `limit`, the newest 240 entries, as phones before paging expect. With it, a page
	 * of at most `limit` entries ending just before the entry `before` names (the newest when
	 * absent); pages are also cut to fit one frame.
	 */
	readonly "session.history": { readonly limit?: number; readonly before?: string } | undefined;
	/** `attachments` are `uploadId`s returned by `session.upload` for the same session. */
	readonly "session.prompt.recalled": RemoteRequestPayloads["session.prompt"] & { readonly draftId: string };
	readonly "session.prompt": {
		readonly text: string;
		readonly attachments?: readonly string[];
		readonly references?: readonly RemoteFileReference[];
		readonly streamingBehavior?: "followUp" | "steer";
	};
	readonly "session.upload": {
		readonly kind: RemoteUploadKind;
		readonly name: string;
		readonly mimeType: string;
	} & RemoteUploadBody;
	readonly "model.list": undefined;
	/** `cwd` must be one of `project.list`'s projects; anything else lists global skills only. */
	readonly "skill.list": { readonly cwd?: string } | undefined;
	readonly "session.configure": { readonly modelKey?: string; readonly thinkingLevel?: string };
	readonly "session.rename": { readonly title: string };
	readonly "session.pin": { readonly pinned: boolean };
	readonly "session.delete": undefined;
	readonly "session.respond": {
		readonly requestId: string;
		readonly cancelled: boolean;
		readonly answers: readonly RemoteQuestionAnswer[];
	};
	readonly "session.abort": undefined;
	readonly "session.resume": { readonly lastEventSequence: number };
	readonly "diagnostics.snapshot": undefined;
	/** Manage local entries only with this phone's explicit file-management grant. */
	readonly "file.manage": RemoteFileManagementRequest;
	/** Lists a folder inside the session's working directory; `path` omitted or "" is the directory itself. */
	readonly "file.list": { readonly path?: string } | undefined;
	/** `path` may be a link exactly as the assistant wrote it: relative, absolute, `~/…` or `file://`. */
	readonly "file.stat": { readonly path: string };
	readonly "file.references": { readonly projectCwd?: string; readonly query: string };
	readonly "file.edit": { readonly path: string };
	readonly "file.save": RemoteFileEdit & { readonly path: string };
	readonly "project.git.diff": { readonly path: string };
	readonly "file.read": {
		readonly path: string;
		readonly offset: number;
		/** Defaults to, and is capped at, `REMOTE_FILE_CHUNK_BYTES`. */
		readonly length?: number;
		/** From the first chunk, so a file rewritten mid-read answers `file_changed` instead of mixing versions. */
		readonly modifiedAt?: number;
	};
	/**
	 * `true` when the remote desktop screen opens, `false` when it closes or the app
	 * leaves the foreground. The desktop captures only between the two.
	 */
	readonly "screen.subscribe": {
		readonly active: boolean;
		/** The phone draws the pointer itself and wants `screen.cursor` whenever its shape changes. */
		readonly cursor?: boolean;
	};
	readonly "approval.list": { readonly offset?: number } | undefined;
	readonly "approval.respond": RemoteApprovalAnswer;
	readonly "push.configure":
		| { readonly enabled: false }
		| { readonly enabled: true; readonly platform: "ios" | "android"; readonly language: "zh" | "en" };
	/** One tool call of the session, by the `toolCallId` its events and history carry. */
	readonly "tool.result": { readonly toolCallId: string };
	/** A plugin action offered to phones, by its global id, e.g. `plugin.jsk-map.scene-geometry`. */
	readonly "action.run": { readonly actionId: string; readonly input?: unknown };
	readonly "plugin.views": undefined;
	readonly "plugin.asset": RemotePluginAssetRequest;
	/** One tool call of the session, with its full arguments and result. */
	readonly "tool.call": { readonly toolCallId: string };
	readonly "plugin.call": RemotePluginCallRequest;
	/** Only supported when automationEvents is advertised. Omit watch for an ordinary read. */
	readonly "automation.list": { readonly watch: boolean } | undefined;
	readonly "automation.toggle": { readonly id: string; readonly enabled: boolean };
	readonly "automation.run": { readonly id: string; readonly updatedAt?: number };
	readonly "automation.create": RemoteAutomationCreateRequest;
	readonly "automation.update": RemoteAutomationUpdateRequest;
	readonly "automation.history": { readonly id: string; readonly before?: string };
	/** Opt in only on a desktop advertising automationProjectHistory. Use the exact project.list cwd. */
	readonly "automation.project.history": { readonly projectCwd: string; readonly before?: string };
	readonly "automation.delete": { readonly id: string };
	readonly "memory.read": { readonly cwd?: string } | undefined;
	readonly "memory.write": { readonly scope: "user" | "project"; readonly content: string; readonly cwd?: string };
	readonly "resource.list": RemoteResourceListRequest | undefined;
	readonly "session.activity": undefined;
	/** Subsequent pages echo the same snapshot and the next UTF-16 offset. */
	readonly "automation.bind": RemoteAutomationCreateRequest & {
		readonly projectCwd: string;
		readonly agentProfileId?: never;
	};
	readonly "automation.abort": { readonly id: string; readonly runId: string };
	readonly "knowledge.records": { readonly id?: string } | undefined;
	readonly "session.timeline": { readonly query: string; readonly before?: string };
	readonly "session.export": RemoteTextCursor & { readonly format?: "html" };
	readonly "knowledge.settings": RemoteKnowledgeSettingsRequest;
	readonly "automation.notifications": RemoteAutomationNotificationsRequest;
	readonly "desktop.integrations": RemoteIntegrationRequest;
	readonly "desktop.ssh": RemoteSshRequest;
	readonly "session.terminal": RemoteTerminalRequest;
	readonly "session.diagnostics": Record<string, never>;
	readonly "session.agents": undefined;
	readonly "session.agent.create": RemoteRequestPayloads["session.create"] & { readonly agentProfileId: string };
	readonly "automation.models": undefined;
	readonly "automation.preview": Exclude<RemoteAutomationTiming, { scheduleKind: "once" | "interval" }>;
	readonly "automation.dedicate": RemoteAutomationCreateRequest;
	readonly "automation.latest": { readonly id: string };
	readonly "automation.retarget": RemoteAutomationUpdateRequest & { readonly projectCwd: string } & (
			| { readonly target: "fresh" | "dedicated" }
			| { readonly target: "existing"; readonly agentProfileId?: never }
		);
	readonly "session.task.output": RemoteTextCursor & { readonly taskId: string };
	readonly "session.activity.action": {
		readonly action: RemoteActivityAction;
		readonly taskId?: string;
		readonly permissionMode?: "default" | "plan";
	};
	readonly "session.plan.respond": {
		readonly requestId: string;
		readonly decision: RemotePlanReviewDecision;
		readonly feedback?: string;
		readonly plan?: string;
	};
	readonly "session.retry": undefined;
	readonly "session.compact": undefined;
	readonly "knowledge.list": undefined;
	readonly "knowledge.dir": { readonly kbId: string; readonly relPath?: string };
	readonly "knowledge.batch": {
		readonly action: "deleteEntries" | "deleteWiki";
		readonly kbId: string;
		readonly relPath: string;
		readonly items: readonly { readonly id: string; readonly revision: string }[];
	};
	readonly "knowledge.scan": undefined;
	readonly "knowledge.retry": undefined;
	readonly "knowledge.create": { readonly name: string };
	readonly "knowledge.rename": { readonly kbId: string; readonly relPath?: string; readonly newName: string };
	readonly "knowledge.upload": { readonly kbId: string; readonly name: string } & RemoteUploadBody;
	readonly "knowledge.delete": { readonly kbId: string; readonly relPath?: string };
	readonly "knowledge.read": {
		readonly kbId: string;
		readonly relPath: string;
		readonly wiki?: boolean;
		readonly length?: number;
		readonly offset?: number;
		readonly modifiedAt?: number;
	};
	readonly "team.catalog": undefined;
	readonly "team.members.update": RemoteTeamMembersRequest;
	readonly "team.manage": RemoteTeamManagementRequest;
	readonly "team.session.upload": RemoteRequestPayloads["session.upload"];
	readonly "team.session.get": { readonly sessionId: string; readonly coordinationSessionPath?: string };
	readonly "team.session.create": { readonly teamId: string };
	readonly "team.session.send": {
		readonly sessionId: string;
		readonly attachments?: readonly string[];
		readonly text: string;
		readonly targetMemberIds?: readonly string[];
		readonly memberMentions?: readonly RemoteTeamMessageMention[];
	};
	readonly "team.session.abort": { readonly sessionId: string };
	readonly "team.session.rename": {
		readonly sessionId: string;
		readonly title: string;
		readonly coordinationSessionPath?: string;
	};
	readonly "team.session.delete": { readonly sessionId: string; readonly coordinationSessionPath?: string };
	readonly "batch.list": undefined;
	readonly "batch.create": RemoteBatchCreateRequest;
	readonly "batch.options": RemoteBatchRevision | undefined;
	readonly "batch.update": RemoteBatchUpdateRequest;
	readonly "batch.recover": RemoteBatchRecovery;
	readonly "batch.action": {
		readonly action: RemoteBatchAction;
		readonly projectId: string;
		readonly taskId?: string;
	};
	readonly "session.archive": { readonly archived: boolean; readonly path?: string };
	readonly "session.archived.list": undefined;
	readonly "session.space": { readonly spaceId: string | null };
	readonly "space.create": { readonly name: string; readonly icon?: RemoteSpaceIcon };
	readonly "space.rename": { readonly id: string; readonly name: string };
	readonly "space.delete": { readonly id: string };
	readonly "skill.uninstall": { readonly name: string };
	readonly "skill.toggle": { readonly name: string };
	readonly "skill.install": { readonly slug: string };
	readonly "project.git.status": { readonly cwd?: string } | undefined;
}

export interface RemoteResponsePayloads {
	readonly "project.catalog": RemoteProjectCatalog;
	readonly "project.manage": RemoteProjectResult;
	readonly "project.git.branches":
		| { readonly status: "ready"; readonly git: RemoteGitWorkspace }
		| { readonly status: "missing" | "notRepo" | "unavailable" | "failed" };
	readonly "project.git.change": RemoteProjectResult;
	readonly "project.list": {
		readonly projects: readonly RemoteProjectSummary[];
		/** Custom workspaces in desktop order, main excluded. Missing on an older desktop. */
		readonly spaces?: readonly RemoteSpace[];
	};
	readonly "session.list": { readonly sessions: readonly RemoteSessionSummary[]; readonly hasMore?: boolean };
	readonly "session.create": { readonly session: RemoteSessionSummary };
	readonly "session.tags": RemoteSessionTags;
	readonly "session.search": { readonly results: readonly RemoteSessionSearchResult[]; readonly hasMore: boolean };
	readonly "session.goal":
		| { readonly status: "ok" | "conflict"; readonly goal: RemoteSessionGoal | null }
		| { readonly status: "busy" };
	readonly "session.queue": RemoteSessionQueue;
	readonly "session.versions":
		| { readonly status: "conflict" }
		| {
				readonly status: "ready";
				readonly version: string;
				readonly messages: readonly RemoteMessageVersion[];
				readonly hasMore: boolean;
		  };
	readonly "session.versions.change":
		| { readonly status: "changed" | "busy" | "conflict" | "failed" }
		| { readonly status: "forked"; readonly session: RemoteSessionSummary };
	readonly "session.queue.draft":
		| { readonly itemId: string; readonly text: string; readonly materials?: RemoteQueueMaterials }
		| { readonly itemId: string; readonly desktopOnly: true };
	readonly "session.open": { readonly session: RemoteSessionSummary; readonly state: RemoteSessionState };
	readonly "session.history": {
		readonly entries: readonly RemoteTranscriptEntry[];
		/** Older entries exist; ask with `before` set to the first entry's id. Older desktops leave it out. */
		readonly hasMore?: boolean;
		readonly state: RemoteSessionState;
	};
	readonly "session.prompt.recalled": RemoteResponsePayloads["session.prompt"];
	readonly "session.prompt": {
		readonly accepted: true;
		readonly queued?: boolean;
		readonly queue?: RemoteSessionQueue;
	};
	readonly "session.upload": { readonly uploadId: string } | RemoteUploadProgress;
	readonly "model.list": { readonly models: readonly RemoteModelOption[] };
	readonly "skill.list": { readonly skills: readonly RemoteSkillOption[] };
	readonly "session.configure": { readonly state: RemoteSessionState };
	readonly "session.rename": { readonly session: RemoteSessionSummary };
	readonly "session.pin": { readonly session: RemoteSessionSummary };
	readonly "session.delete": { readonly deleted: true };
	readonly "session.respond": { readonly responded: true };
	readonly "session.abort": { readonly aborted: true };
	readonly "session.resume": { readonly resumed: true };
	readonly "diagnostics.snapshot": RemoteDiagnosticsSnapshot;
	readonly "file.manage": RemoteFileManagementResult;
	readonly "file.list": { readonly path: string; readonly entries: readonly RemoteFileEntry[] };
	readonly "file.stat": { readonly file: RemoteFileInfo };
	readonly "file.read": RemoteFileChunk;
	readonly "file.references": { readonly entries: readonly RemoteFileReference[]; readonly hasMore: boolean };
	readonly "file.edit": RemoteFileEdit;
	readonly "file.save": { readonly version: string };
	readonly "project.git.diff": RemoteGitDiffResponse;
	readonly "screen.subscribe": RemoteScreenStatus;
	readonly "approval.list": { readonly items: readonly RemoteApproval[]; readonly nextOffset?: number };
	readonly "approval.respond": { readonly responded: true };
	readonly "push.configure": { readonly enabled: boolean };
	readonly "tool.result": RemoteToolResult;
	readonly "action.run": { readonly result: unknown };
	readonly "plugin.views": RemotePluginViews;
	readonly "plugin.asset": RemotePluginAssetChunk;
	readonly "tool.call": RemoteToolCall;
	readonly "plugin.call": { readonly result: unknown };
	readonly "automation.list": { readonly tasks: readonly RemoteAutomationTask[] };
	readonly "automation.toggle": { readonly task: RemoteAutomationTask };
	readonly "automation.run": { readonly accepted: true };
	readonly "automation.create": { readonly task: RemoteAutomationTask };
	readonly "automation.update": { readonly task: RemoteAutomationTask } | { readonly conflict: true };
	readonly "automation.history": RemoteAutomationHistory;
	readonly "automation.project.history": RemoteAutomationProjectHistory;
	readonly "automation.delete": { readonly deleted: true };
	readonly "memory.read": RemoteMemorySnapshot;
	readonly "memory.write": { readonly saved: true };
	readonly "resource.list": RemoteResourceListResponse;
	readonly "session.activity": RemoteSessionActivitySnapshot;
	readonly "automation.bind": RemoteResponsePayloads["automation.create"];
	readonly "automation.abort": { readonly accepted: boolean };
	readonly "knowledge.records": { readonly record: RemoteKnowledgeRecord | null };
	readonly "session.timeline": { readonly hits: readonly RemoteTimelineHit[]; readonly hasMore: boolean };
	readonly "session.export": RemoteTextPage;
	readonly "knowledge.settings": RemoteKnowledgeSettingsResult;
	readonly "automation.notifications": RemoteAutomationNotificationsResult;
	readonly "desktop.integrations": RemoteIntegrationResult;
	readonly "desktop.ssh": RemoteSshResult;
	readonly "session.terminal": RemoteTerminalResult;
	readonly "session.diagnostics": RemoteSessionDiagnostics;
	readonly "session.agents": Pick<RemoteTeamCatalogResponse, "agents">;
	readonly "session.agent.create": RemoteResponsePayloads["session.create"] & { readonly agentProfileId: string };
	readonly "automation.models": RemoteResponsePayloads["model.list"];
	readonly "automation.preview": { readonly nextRunAt: number; readonly timeZone: string };
	readonly "automation.dedicate": RemoteResponsePayloads["automation.create"];
	readonly "automation.latest": { readonly session: RemoteSessionSummary | null };
	readonly "automation.retarget": RemoteResponsePayloads["automation.update"];
	readonly "session.task.output": RemoteTextPage & { readonly taskId: string };
	readonly "session.activity.action": { readonly ok: true; readonly count?: number };
	readonly "session.plan.respond": { readonly responded: true };
	readonly "session.retry": { readonly accepted: true };
	readonly "session.compact": { readonly queued: boolean };
	readonly "knowledge.list": RemoteKnowledgeListResponse;
	readonly "knowledge.dir": RemoteKnowledgeDirResponse;
	readonly "knowledge.batch": { readonly applied: readonly string[]; readonly failed: readonly string[] };
	readonly "knowledge.scan": { readonly skipped: boolean; readonly reason?: string };
	readonly "knowledge.retry": { readonly skipped: boolean; readonly reason?: string };
	readonly "knowledge.create": { readonly created: true };
	readonly "knowledge.rename": { readonly renamed: true };
	readonly "knowledge.upload": { readonly uploaded: true } | RemoteUploadProgress;
	readonly "knowledge.delete": { readonly deleted: true };
	readonly "knowledge.read":
		| RemoteKnowledgeReadResponse
		| (RemoteFileChunk & { readonly name: string; readonly isWiki: boolean });
	readonly "team.catalog": RemoteTeamCatalogResponse;
	readonly "team.members.update": { readonly saved: true } | { readonly conflict: true };
	readonly "team.manage": RemoteResponsePayloads["team.members.update"];
	readonly "team.session.upload": RemoteResponsePayloads["session.upload"];
	readonly "team.session.get": RemoteTeamSessionSnapshot;
	readonly "team.session.create": RemoteTeamSessionSnapshot;
	readonly "team.session.send": { readonly accepted: true };
	readonly "team.session.abort": { readonly aborted: true };
	readonly "team.session.rename": { readonly renamed: true };
	readonly "team.session.delete": { readonly deleted: true };
	readonly "batch.list": { readonly projects: readonly RemoteBatchProjectSummary[] };
	readonly "batch.create": { readonly projectId: string } | { readonly nameTaken: true };
	readonly "batch.options": {
		readonly models: readonly { key: string; name: string }[];
		readonly skills: readonly { name: string; alias?: string }[];
		readonly sources: readonly string[];
		readonly configuration: RemoteBatchConfiguration;
	};
	readonly "batch.update": RemoteBatchRevision;
	readonly "batch.recover": { readonly affectedTaskIds: readonly string[] };
	readonly "batch.action": { readonly ok: true };
	readonly "session.archive": { readonly archived: boolean };
	readonly "session.archived.list": { readonly sessions: readonly RemoteArchivedSession[] };
	readonly "session.space": { readonly spaceId: string | null };
	readonly "space.create": { readonly space: RemoteSpace };
	readonly "space.rename": { readonly renamed: true };
	readonly "space.delete": { readonly deleted: true };
	readonly "skill.uninstall": { readonly uninstalled: true };
	readonly "skill.toggle": { readonly enabled: boolean };
	readonly "skill.install": { readonly installed: true };
	readonly "project.git.status": RemoteGitStatusResponse;
}

export interface RemoteEventPayloads {
	readonly "device.status": RemoteDeviceStatus;
	readonly "device.paired": RemoteDevicePaired;
	readonly "session.list": { readonly sessions: readonly RemoteSessionSummary[]; readonly hasMore?: boolean };
	readonly "session.state": RemoteSessionState;
	readonly "session.message": RemoteMessageEvent;
	readonly "session.tool": RemoteToolEvent;
	readonly "session.input":
		| { readonly kind: "question"; readonly request: RemoteQuestionRequest }
		| {
				readonly kind: "resolved";
				readonly requestId: string;
		  };
	readonly "session.resync": undefined;
	readonly "automation.changed": undefined;
	readonly "diagnostics.updated": RemoteDiagnosticsSnapshot;
	/** The screen or input state changed while subscribed, e.g. a permission was granted. */
	readonly "screen.status": RemoteScreenStatus;
	readonly "screen.cursor": RemoteScreenCursor;
	/** The desktop's plugin view list changed (a plugin enabled, disabled or upgraded). */
	readonly "plugin.views": RemotePluginViews;
}

function isRecord(value: unknown): value is Record<string, unknown> {
	return typeof value === "object" && value !== null && !Array.isArray(value);
}

function str(value: unknown): string | undefined {
	return typeof value === "string" ? value : undefined;
}

function num(value: unknown): number | undefined {
	return typeof value === "number" && Number.isFinite(value) ? value : undefined;
}

const sessionStatuses = new Set<RemoteSessionStatus>([
	"idle",
	"running",
	"thinking",
	"waiting_input",
	"completed",
	"error",
	"aborted",
]);

export function readSessionStatus(value: unknown): RemoteSessionStatus {
	return typeof value === "string" && sessionStatuses.has(value as RemoteSessionStatus)
		? (value as RemoteSessionStatus)
		: "idle";
}

/** Tolerant decoder for the phone: unknown fields are dropped, malformed entries are skipped. */
export function readSessionSummary(value: unknown): RemoteSessionSummary | undefined {
	if (!isRecord(value)) return undefined;
	const id = str(value.id);
	const projectCwd = str(value.projectCwd);
	if (!id || !projectCwd) return undefined;
	return {
		id,
		projectCwd,
		projectName: str(value.projectName) ?? projectCwd,
		title: str(value.title) ?? "",
		preview: str(value.preview),
		updatedAt: num(value.updatedAt) ?? 0,
		status: readSessionStatus(value.status),
		...(value.pendingPlanReview === true ? { pendingPlanReview: true } : {}),
		live: value.live === true,
		pinnedAt: num(value.pinnedAt),
		...(value.canBindAutomation === true ? { canBindAutomation: true } : {}),
		spaceId: str(value.spaceId),
		worktree: isRecord(value.worktree)
			? { branch: str(value.worktree.branch), removed: value.worktree.removed === true }
			: undefined,
	};
}

export function readSessionSummaries(value: unknown): RemoteSessionSummary[] {
	const list = isRecord(value) && Array.isArray(value.sessions) ? value.sessions : [];
	return list.map(readSessionSummary).filter((entry): entry is RemoteSessionSummary => entry !== undefined);
}

export function readQuestionRequest(value: unknown): RemoteQuestionRequest | undefined {
	if (!isRecord(value)) return undefined;
	const requestId = str(value.requestId);
	if (!requestId || !Array.isArray(value.questions)) return undefined;
	const questions = value.questions.filter(isRecord).flatMap((item): RemoteQuestionItem[] => {
		const question = str(item.question);
		if (!question) return [];
		const options = Array.isArray(item.options)
			? item.options.filter(isRecord).flatMap((option): RemoteQuestionOption[] => {
					const label = str(option.label);
					return label ? [{ label, description: str(option.description) ?? "" }] : [];
				})
			: [];
		return [{ question, header: str(item.header) ?? "", options, multiSelect: item.multiSelect === true }];
	});
	return { requestId, questions };
}

export function readSessionQueue(value: unknown): RemoteSessionQueue | undefined {
	if (!isRecord(value) || typeof value.paused !== "boolean" || !Array.isArray(value.entries)) return undefined;
	const entries: RemoteSessionQueueEntry[] = [];
	const seen = new Set<string>();
	for (const entry of value.entries) {
		if (!isRecord(entry)) return undefined;
		const { id, behavior, kind, displayText } = entry;
		if (
			typeof id !== "string" ||
			!id.trim() ||
			id.length > 256 ||
			seen.has(id) ||
			typeof displayText !== "string" ||
			(behavior !== "followUp" && behavior !== "steer") ||
			(kind !== "message" && kind !== "context_compaction")
		)
			return undefined;
		seen.add(id);
		entries.push({ id, behavior, kind, displayText });
	}
	return { paused: value.paused, entries, ...(value.hasMore === true ? { hasMore: true } : {}) };
}

export function readSessionSearchResults(value: unknown): RemoteResponsePayloads["session.search"] | undefined {
	if (!isRecord(value) || !Array.isArray(value.results) || typeof value.hasMore !== "boolean") return undefined;
	const results: RemoteSessionSearchResult[] = [];
	const seen = new Set<string>();
	for (const hit of value.results) {
		if (!isRecord(hit) || typeof hit.snippet !== "string") continue;
		const session = readSessionSummary(hit.session);
		if (!session || seen.has(session.id)) continue;
		seen.add(session.id);
		results.push({ session, snippet: hit.snippet });
	}
	return { results, hasMore: value.hasMore };
}

function readGoal(value: unknown): RemoteSessionGoal | null | undefined {
	if (value === null) return null;
	if (!isRecord(value)) return undefined;
	const status = GOAL_STATUSES.find((s) => s === value.status);
	const reason = GOAL_REASONS.find((s) => s === value.reason);
	const objective = str(value.objective);
	const goalId = str(value.goalId);
	const tokensUsed = num(value.tokensUsed);
	const timeUsedSeconds = num(value.timeUsedSeconds);
	const continuationCount = num(value.continuationCount);
	if (
		!status ||
		!objective ||
		!goalId ||
		tokensUsed === undefined ||
		tokensUsed < 0 ||
		!Number.isSafeInteger(tokensUsed) ||
		timeUsedSeconds === undefined ||
		timeUsedSeconds < 0 ||
		!Number.isFinite(timeUsedSeconds) ||
		continuationCount === undefined ||
		continuationCount < 0 ||
		!Number.isSafeInteger(continuationCount)
	)
		return undefined;
	return {
		status,
		objective,
		goalId,
		tokensUsed,
		timeUsedSeconds,
		continuationCount,
		...(value.truncated === true ? { truncated: true as const } : {}),
		...(reason ? { reason } : typeof value.detail === "string" ? { detail: value.detail } : {}),
	};
}

export function readSessionState(value: unknown): RemoteSessionState {
	if (!isRecord(value)) return { status: "idle" };
	const errorRecord = isRecord(value.error) ? value.error : undefined;
	const queue = readSessionQueue(value.queue);
	const goal = readGoal(value.goal);
	return {
		...(goal !== undefined ? { goal } : {}),
		status: readSessionStatus(value.status),
		...(queue ? { queue } : {}),
		...(value.historyChanged === true ? { historyChanged: true } : {}),
		...(value.pendingPlanReview === true ? { pendingPlanReview: true } : {}),
		detail: str(value.detail),
		model: str(value.model),
		modelKey: str(value.modelKey),
		thinkingLevel: str(value.thinkingLevel),
		contextPercent: num(value.contextPercent),
		error: errorRecord
			? { code: str(errorRecord.code) ?? "internal_error", message: str(errorRecord.message) ?? "" }
			: undefined,
		pendingQuestion: readQuestionRequest(value.pendingQuestion),
	};
}

export function readToolMedia(value: unknown): RemoteToolMedia[] {
	if (!Array.isArray(value)) return [];
	return value.filter(isRecord).flatMap((item): RemoteToolMedia[] => {
		const rawKind = str(item.kind);
		const kind: RemoteToolMedia["kind"] = rawKind === "image" || rawKind === "video" ? rawKind : "file";
		const path = str(item.path);
		const name = str(item.name);
		if (!path || !name) return [];
		return [
			{
				kind,
				path,
				name,
				mimeType: str(item.mimeType) ?? "application/octet-stream",
				...(str(item.title) ? { title: str(item.title) } : {}),
				...(num(item.width) !== undefined ? { width: num(item.width) } : {}),
				...(num(item.height) !== undefined ? { height: num(item.height) } : {}),
				...(num(item.durationSeconds) !== undefined ? { durationSeconds: num(item.durationSeconds) } : {}),
			},
		];
	});
}

export function readToolEvent(value: unknown): RemoteToolEvent | undefined {
	if (!isRecord(value)) return undefined;
	const toolCallId = str(value.toolCallId);
	const toolName = str(value.toolName);
	const phase = str(value.phase) as RemoteToolPhase | undefined;
	if (!toolCallId || !toolName || !phase) return undefined;
	const media = readToolMedia(value.media);
	return {
		toolCallId,
		toolName,
		phase,
		args: str(value.args),
		result: str(value.result),
		label: str(value.label),
		durationMs: num(value.durationMs),
		...(media.length > 0 ? { media } : {}),
	};
}

/** Omission preserves local echoes from older desktops. An explicit empty list clears them. */
function readUserMaterials(value: unknown): Pick<RemoteMessageVersion, "materials"> | undefined {
	if (value === undefined) return {};
	if (!Array.isArray(value) || value.length > 100) return undefined;
	const materials: NonNullable<RemoteMessageVersion["materials"]>[number][] = [];
	for (const item of value) {
		if (!isRecord(item)) return undefined;
		const { kind, name } = item;
		if (kind !== "image" && kind !== "file" && kind !== "directory" && kind !== "reference") return undefined;
		if (kind === "image" && name === undefined) materials.push({ kind });
		else if (
			typeof name === "string" &&
			name.length > 0 &&
			name.length <= 256 &&
			!name.includes("/") &&
			!name.includes("\\")
		)
			materials.push({ kind, name });
		else return undefined;
	}
	return { materials };
}

export function readMessageEvent(value: unknown): RemoteMessageEvent | undefined {
	if (!isRecord(value)) return undefined;
	switch (value.kind) {
		case "user": {
			const text = str(value.text);
			const parts = readUserMaterials(value.materials);
			return text === undefined || !parts
				? undefined
				: { kind: "user", text, at: num(value.at) ?? Date.now(), ...parts };
		}
		case "assistant_delta":
		case "thinking_delta": {
			const text = str(value.text);
			return text === undefined ? undefined : { kind: value.kind, text };
		}
		case "turn_end":
			return { kind: "turn_end", at: num(value.at) ?? Date.now() };
		default:
			return undefined;
	}
}

export function readTranscriptEntries(value: unknown): RemoteTranscriptEntry[] {
	const list = isRecord(value) && Array.isArray(value.entries) ? value.entries : [];
	return list.flatMap((entry): RemoteTranscriptEntry[] => {
		if (!isRecord(entry)) return [];
		const id = str(entry.id);
		if (!id) return [];
		switch (entry.kind) {
			case "user": {
				const parts = readUserMaterials(entry.materials);
				if (!parts) return [];
				return [{ kind: "user", id, text: str(entry.text) ?? "", at: num(entry.at), ...parts }];
			}
			case "assistant":
				return [
					{
						kind: "assistant",
						id,
						text: str(entry.text) ?? "",
						thinking: str(entry.thinking),
						toolCalls: Array.isArray(entry.toolCalls)
							? entry.toolCalls.filter(isRecord).flatMap((call): RemoteToolCallSummary[] => {
									const toolCallId = str(call.toolCallId);
									const toolName = str(call.toolName);
									if (!toolCallId || !toolName) return [];
									const media = readToolMedia(call.media);
									return [
										{
											toolCallId,
											toolName,
											args: str(call.args),
											result: str(call.result),
											isError: call.isError === true,
											durationMs: num(call.durationMs),
											...(media.length > 0 ? { media } : {}),
										},
									];
								})
							: [],
						at: num(entry.at),
						error: str(entry.error),
					},
				];
			case "marker":
				return [{ kind: "marker", id, text: str(entry.text) ?? "", at: num(entry.at) }];
			default:
				return [];
		}
	});
}

export function readDeviceStatus(value: unknown): RemoteDeviceStatus | undefined {
	if (!isRecord(value)) return undefined;
	const deviceName = str(value.deviceName);
	if (!deviceName) return undefined;
	return {
		deviceName,
		osLabel: str(value.osLabel),
		lanEndpoints: Array.isArray(value.lanEndpoints)
			? value.lanEndpoints.filter((entry): entry is string => typeof entry === "string")
			: [],
		relayEnabled: value.relayEnabled === true,
		runningSessionCount: num(value.runningSessionCount) ?? 0,
		desktopControl: typeof value.desktopControl === "boolean" ? value.desktopControl : undefined,
		relayBaseUrl: str(value.relayBaseUrl),
		fileRead: value.fileRead === true,
		...(typeof value.fileWrite === "boolean" ? { fileWrite: value.fileWrite } : {}),
		...(typeof value.projectManagement === "boolean" ? { projectManagement: value.projectManagement } : {}),
		...(typeof value.fileReferences === "boolean" ? { fileReferences: value.fileReferences } : {}),
		...(typeof value.goalMode === "boolean" ? { goalMode: value.goalMode } : {}),
		...(typeof value.knowledgeBatch === "boolean" ? { knowledgeBatch: value.knowledgeBatch } : {}),
		...(typeof value.queueAttachments === "boolean" ? { queueAttachments: value.queueAttachments } : {}),
		...(typeof value.automationAbort === "boolean" ? { automationAbort: value.automationAbort } : {}),
		...(typeof value.knowledgeRecords === "boolean" ? { knowledgeRecords: value.knowledgeRecords } : {}),
		...(typeof value.messageDeletion === "boolean" ? { messageDeletion: value.messageDeletion } : {}),
		...(typeof value.sessionTimeline === "boolean" ? { sessionTimeline: value.sessionTimeline } : {}),
		...(typeof value.sessionExport === "boolean" ? { sessionExport: value.sessionExport } : {}),
		...(typeof value.sessionExportHtml === "boolean" ? { sessionExportHtml: value.sessionExportHtml } : {}),
		...(typeof value.knowledgeSettings === "boolean" ? { knowledgeSettings: value.knowledgeSettings } : {}),
		...(typeof value.automationNotifications === "boolean"
			? { automationNotifications: value.automationNotifications }
			: {}),
		...(typeof value.desktopIntegrations === "boolean" ? { desktopIntegrations: value.desktopIntegrations } : {}),
		...(typeof value.sessionTerminal === "boolean" ? { sessionTerminal: value.sessionTerminal } : {}),
		...(typeof value.sessionDiagnostics === "boolean" ? { sessionDiagnostics: value.sessionDiagnostics } : {}),
		...(typeof value.desktopSsh === "boolean" ? { desktopSsh: value.desktopSsh } : {}),
		...(typeof value.automationBinding === "boolean" ? { automationBinding: value.automationBinding } : {}),
		...(typeof value.sessionAgents === "boolean" ? { sessionAgents: value.sessionAgents } : {}),
		...(typeof value.automationModels === "boolean" ? { automationModels: value.automationModels } : {}),
		...(typeof value.automationCalendar === "boolean" ? { automationCalendar: value.automationCalendar } : {}),
		...(typeof value.automationAgents === "boolean" ? { automationAgents: value.automationAgents } : {}),
		...(typeof value.automationDedicated === "boolean" ? { automationDedicated: value.automationDedicated } : {}),
		...(typeof value.automationLatest === "boolean" ? { automationLatest: value.automationLatest } : {}),
		...(typeof value.automationRetarget === "boolean" ? { automationRetarget: value.automationRetarget } : {}),
		...(typeof value.automationEvents === "boolean" ? { automationEvents: value.automationEvents } : {}),
		...(typeof value.automationProjectHistory === "boolean"
			? { automationProjectHistory: value.automationProjectHistory }
			: {}),
		...(typeof value.automationCron === "boolean" ? { automationCron: value.automationCron } : {}),
		...(typeof value.taskOutput === "boolean" ? { taskOutput: value.taskOutput } : {}),
		...(typeof value.fileManagement === "boolean" ? { fileManagement: value.fileManagement } : {}),
		...(typeof value.messageVersions === "boolean" ? { messageVersions: value.messageVersions } : {}),
		...(typeof value.queueEditing === "boolean" ? { queueEditing: value.queueEditing } : {}),
		...(typeof value.teamMembers === "boolean" ? { teamMembers: value.teamMembers } : {}),
		...(typeof value.teamManagement === "boolean" ? { teamManagement: value.teamManagement } : {}),
		...(typeof value.teamAttachments === "boolean" ? { teamAttachments: value.teamAttachments } : {}),
		...(typeof value.batchConfiguration === "boolean" ? { batchConfiguration: value.batchConfiguration } : {}),
		...(typeof value.batchCreate === "boolean" ? { batchCreate: value.batchCreate } : {}),
		...(typeof value.automationManagement === "boolean" ? { automationManagement: value.automationManagement } : {}),
		...(typeof value.pushRoute === "string" && /^pr_[a-f0-9]{32}$/.test(value.pushRoute)
			? { pushRoute: value.pushRoute, pushEnabled: value.pushEnabled === true }
			: {}),
		...(typeof value.approvals === "boolean" ? { approvals: value.approvals } : {}),
		...(value.approvals === true && typeof value.approvalRevision === "number"
			? { approvalRevision: value.approvalRevision }
			: {}),
		...(value.gitDiff === true ? { gitDiff: true } : {}),
		screen: value.screen === true,
		toolResult: value.toolResult === true,
		actions: value.actions === true,
		pluginViews: value.pluginViews === true,
		automations: value.automations === true,
		memory: value.memory === true,
		resources: value.resources === true,
		activity: value.activity === true,
		knowledge: value.knowledge === true,
		teams: value.teams === true,
		batchTasks: value.batchTasks === true,
		workspaceAdmin: value.workspaceAdmin === true,
		...(value.chunkedUploads === true ? { chunkedUploads: true } : {}),
		...(value.sessionSearch === true ? { sessionSearch: true } : {}),
		...(value.sessionTags === true ? { sessionTags: true } : {}),
		...(value.advancedSearch === true ? { advancedSearch: true } : {}),
		...(value.sessionQueue === true ? { sessionQueue: true } : {}),
	};
}

export function readDevicePaired(value: unknown): RemoteDevicePaired | undefined {
	if (!isRecord(value)) return undefined;
	const pairingId = str(value.pairingId);
	const mobileSecret = str(value.mobileSecret);
	const desktopName = str(value.desktopName);
	if (!pairingId || !mobileSecret || !desktopName) return undefined;
	return {
		pairingId,
		mobileSecret,
		desktopName,
		lanEndpoints: Array.isArray(value.lanEndpoints)
			? value.lanEndpoints.filter((entry): entry is string => typeof entry === "string")
			: [],
		relayBaseUrl: str(value.relayBaseUrl),
	};
}

export function readProjectSummaries(value: unknown): RemoteProjectSummary[] {
	const list = isRecord(value) && Array.isArray(value.projects) ? value.projects : [];
	return list.flatMap((entry): RemoteProjectSummary[] => {
		if (!isRecord(entry)) return [];
		const cwd = str(entry.cwd);
		if (!cwd) return [];
		return [
			{
				cwd,
				name: str(entry.name) ?? cwd,
				kind: entry.kind === "conversation" ? "conversation" : "project",
				sessionCount: num(entry.sessionCount) ?? 0,
				spaceId: str(entry.spaceId),
			},
		];
	});
}

/** Custom workspaces from a `project.list` result; absent or malformed means none. */
export function readSpaces(value: unknown): RemoteSpace[] {
	const list = isRecord(value) && Array.isArray(value.spaces) ? value.spaces : [];
	return list.flatMap((entry): RemoteSpace[] => {
		if (!isRecord(entry) || !isRecord(entry.icon)) return [];
		const id = str(entry.id);
		const name = str(entry.name);
		const iconValue = str(entry.icon.value);
		if (!id || !name || !iconValue) return [];
		if (entry.icon.kind !== "solar" && entry.icon.kind !== "emoji") return [];
		return [{ id, name, icon: { kind: entry.icon.kind, value: iconValue } }];
	});
}

export function readModelOptions(value: unknown): RemoteModelOption[] {
	const list = isRecord(value) && Array.isArray(value.models) ? value.models : [];
	return list.flatMap((entry): RemoteModelOption[] => {
		if (!isRecord(entry)) return [];
		const key = str(entry.key);
		if (!key) return [];
		const levels = Array.isArray(entry.thinkingLevels)
			? entry.thinkingLevels.filter((level): level is string => typeof level === "string" && level.length > 0)
			: [];
		return [
			{
				key,
				name: str(entry.name) ?? key,
				provider: str(entry.provider) ?? key.split("/")[0] ?? "",
				thinkingLevels: levels,
				defaultThinkingLevel: str(entry.defaultThinkingLevel),
				supportsImage: entry.supportsImage === true,
			},
		];
	});
}

function readFileEntry(value: unknown): RemoteFileEntry | undefined {
	if (!isRecord(value)) return undefined;
	const name = str(value.name);
	const path = str(value.path);
	if (!name || path === undefined) return undefined;
	return {
		name,
		path,
		isDirectory: value.isDirectory === true,
		size: num(value.size) ?? 0,
		modifiedAt: num(value.modifiedAt) ?? 0,
	};
}

export function readFileEntries(value: unknown): RemoteFileEntry[] {
	const list = isRecord(value) && Array.isArray(value.entries) ? value.entries : [];
	return list.map(readFileEntry).filter((entry): entry is RemoteFileEntry => entry !== undefined);
}

export function readFileInfo(value: unknown): RemoteFileInfo | undefined {
	const file = isRecord(value) ? value.file : undefined;
	const entry = readFileEntry(file);
	if (!entry || !isRecord(file)) return undefined;
	return {
		...entry,
		mimeType: str(file.mimeType) ?? "application/octet-stream",
		displayPath: str(file.displayPath) ?? entry.path,
	};
}

export function readFileChunk(value: unknown): RemoteFileChunk | undefined {
	if (!isRecord(value)) return undefined;
	const data = str(value.data);
	const offset = num(value.offset);
	const totalSize = num(value.totalSize);
	if (data === undefined || offset === undefined || totalSize === undefined) return undefined;
	return {
		data,
		offset,
		totalSize,
		modifiedAt: num(value.modifiedAt) ?? 0,
		mimeType: str(value.mimeType) ?? "application/octet-stream",
	};
}

const screenStates = new Set<RemoteScreenState>(["stopped", "streaming", "permission_denied", "unavailable"]);
const inputStates = new Set<RemoteInputState>(["ready", "permission_denied", "unsupported"]);

/** An unknown state from a newer desktop reads as `unavailable` / `unsupported`. */
export function readScreenStatus(value: unknown): RemoteScreenStatus | undefined {
	if (!isRecord(value)) return undefined;
	const screen = str(value.screen);
	const input = str(value.input);
	if (screen === undefined || input === undefined) return undefined;
	return {
		screen: screenStates.has(screen as RemoteScreenState) ? (screen as RemoteScreenState) : "unavailable",
		input: inputStates.has(input as RemoteInputState) ? (input as RemoteInputState) : "unsupported",
	};
}

export function readScreenCursor(value: unknown): RemoteScreenCursor | undefined {
	if (!isRecord(value)) return undefined;
	const image = str(value.image);
	const width = num(value.width);
	const height = num(value.height);
	const screenWidth = num(value.screenWidth);
	if (!image || !width || !height || !screenWidth || width <= 0 || height <= 0 || screenWidth <= 0) return undefined;
	return {
		image,
		width,
		height,
		hotspotX: Math.min(Math.max(num(value.hotspotX) ?? 0, 0), width),
		hotspotY: Math.min(Math.max(num(value.hotspotY) ?? 0, 0), height),
		screenWidth,
	};
}

const automationScheduleKinds = new Set<RemoteAutomationScheduleKind>([
	"once",
	"hourly",
	"daily",
	"weekly",
	"monthly",
	"interval",
	"custom",
]);

export function readAutomationTiming(value: unknown): RemoteAutomationTiming | undefined {
	if (!isRecord(value)) return undefined;
	const { scheduleKind, at, hour, minute, weekdays, everyMinutes, monthDays, lastDay } = value;
	if (scheduleKind === "custom") {
		if (typeof value.cron !== "string" || automationPresetFields.some((field) => value[field] !== undefined))
			return undefined;
		const fields = value.cron.trim().split(/\s+/);
		return fields.length === 5 ? { scheduleKind, cron: fields.join(" ") } : undefined;
	}
	if (value.cron !== undefined) return undefined;
	if (
		scheduleKind === "once" &&
		typeof at === "number" &&
		Number.isSafeInteger(at) &&
		at > 0 &&
		at <= 8_640_000_000_000_000
	)
		return { scheduleKind, at };
	if (
		scheduleKind === "interval" &&
		typeof everyMinutes === "number" &&
		Number.isInteger(everyMinutes) &&
		everyMinutes >= 1 &&
		everyMinutes <= 10_080
	)
		return { scheduleKind, everyMinutes };
	if (typeof minute !== "number" || !Number.isInteger(minute) || minute < 0 || minute > 59) return undefined;
	if (scheduleKind === "hourly") return { scheduleKind, minute };
	if (typeof hour !== "number" || !Number.isInteger(hour) || hour < 0 || hour > 23) return undefined;
	if (
		scheduleKind === "monthly" &&
		typeof lastDay === "boolean" &&
		Array.isArray(monthDays) &&
		(monthDays.length > 0 || lastDay) &&
		monthDays.length <= 31 &&
		monthDays.every((day): day is number => Number.isInteger(day) && day >= 1 && day <= 31) &&
		new Set(monthDays).size === monthDays.length
	) {
		return { scheduleKind, hour, minute, monthDays: [...monthDays].sort((a, b) => a - b), lastDay };
	}
	if (scheduleKind === "daily") return { scheduleKind, hour, minute };
	if (
		scheduleKind === "weekly" &&
		Array.isArray(weekdays) &&
		weekdays.length >= 1 &&
		weekdays.length <= 7 &&
		weekdays.every((day): day is number => Number.isInteger(day) && day >= 0 && day <= 6) &&
		new Set(weekdays).size === weekdays.length
	) {
		return { scheduleKind, hour, minute, weekdays };
	}
	return undefined;
}

export function readAutomationModel(value: unknown): RemoteAutomationModel | undefined {
	if (!isRecord(value) || Object.keys(value).some((key) => key !== "key" && key !== "reasoning")) return undefined;
	const { key, reasoning } = value;
	if (typeof key !== "string" || !key.trim()) return undefined;
	if (reasoning === undefined) return { key };
	if (typeof reasoning !== "string" || !reasoning.trim()) return undefined;
	return { key, reasoning };
}

export function readAutomationAgentId(value: unknown): string | undefined {
	return typeof value === "string" && value.length > 0 && value.trim() === value ? value : undefined;
}

function readAutomationPolicy(value: unknown): RemoteAutomationPolicy | undefined {
	if (!isRecord(value) || typeof value.notifyClaw !== "boolean") return undefined;
	const seconds = value.precheckTimeoutSeconds;
	if (
		seconds !== undefined &&
		(typeof seconds !== "number" || !Number.isInteger(seconds) || seconds < 1 || seconds > 3600)
	)
		return undefined;
	let webhooks: RemoteAutomationPolicy["webhooks"];
	if (value.webhooks !== undefined) {
		if (!isRecord(value.webhooks)) return undefined;
		const { count, when } = value.webhooks;
		if (typeof count !== "number" || !Number.isSafeInteger(count) || count < 1) return undefined;
		if (when !== "always" && when !== "success" && when !== "failure") return undefined;
		webhooks = { count, when };
	}
	return {
		notifyClaw: value.notifyClaw,
		...(seconds !== undefined ? { precheckTimeoutSeconds: seconds } : {}),
		...(webhooks ? { webhooks } : {}),
	};
}

export function readAutomationTask(value: unknown): RemoteAutomationTask | undefined {
	if (!isRecord(value)) return undefined;
	const id = str(value.id);
	const name = str(value.name);
	if (!id || !name) return undefined;
	const agentProfileId = readAutomationAgentId(value.agentProfileId);
	if (value.agentProfileId !== undefined && !agentProfileId) return undefined;
	const model = readAutomationModel(value.model);
	if (value.model !== undefined && !model) return undefined;
	const policy = readAutomationPolicy(value.policy);
	if (value.policy !== undefined && !policy) return undefined;
	const createdAt = num(value.createdAt);
	const rawKind = str(value.scheduleKind) ?? "custom";
	const scheduleKind: RemoteAutomationScheduleKind = automationScheduleKinds.has(
		rawKind as RemoteAutomationScheduleKind,
	)
		? (rawKind as RemoteAutomationScheduleKind)
		: "custom";
	return {
		id,
		name,
		prompt: str(value.prompt) ?? "",
		enabled: value.enabled === true,
		scheduleKind,
		scheduleSummary: str(value.scheduleSummary) ?? "",
		projectCwd: str(value.projectCwd) ?? "",
		projectName: str(value.projectName) ?? "",
		running: value.running === true,
		runId: value.running === true && str(value.runId)?.trim() ? str(value.runId) : undefined,
		...(createdAt !== undefined && Number.isInteger(createdAt) && createdAt >= 0 && createdAt <= 8_640_000_000_000_000
			? { createdAt }
			: {}),
		lastRunAt: num(value.lastRunAt),
		lastStatus: str(value.lastStatus),
		nextRunAt: num(value.nextRunAt),
		...(policy ? { policy } : {}),
		suspendedReason: str(value.suspendedReason),
		updatedAt: num(value.updatedAt),
		...(agentProfileId ? { agentProfileId, agentName: str(value.agentName) } : {}),
		...(model ? { model } : {}),
		timing: readAutomationTiming(value.timing),
		targetMode:
			value.targetMode === "new-session" || value.targetMode === "same-session" ? value.targetMode : undefined,
		...(value.targetMode === "same-session" && str(value.boundSessionId)?.trim()
			? { boundSessionId: str(value.boundSessionId) }
			: {}),
	};
}

export function readAutomationTasks(value: unknown): RemoteAutomationTask[] {
	const list = isRecord(value) && Array.isArray(value.tasks) ? value.tasks : [];
	return list.map(readAutomationTask).filter((entry): entry is RemoteAutomationTask => entry !== undefined);
}

export function readAutomationHistory(
	value: unknown,
	scope: "task" | "project" = "task",
): RemoteAutomationHistory | undefined {
	if (!isRecord(value) || !Array.isArray(value.records) || typeof value.hasMore !== "boolean") return undefined;
	if (scope === "project" && value.records.length > REMOTE_AUTOMATION_HISTORY_PAGE_SIZE) return undefined;
	const records: RemoteAutomationRun[] = [];
	for (const item of value.records) {
		if (!isRecord(item)) return undefined;
		const { status } = item;
		const id = str(item.id);
		const startedAt = num(item.startedAt);
		if (
			!id ||
			startedAt === undefined ||
			!(
				status === "running" ||
				status === "success" ||
				status === "failed" ||
				status === "aborted" ||
				status === "skipped" ||
				status === "missed"
			)
		)
			return undefined;
		const { durationMs, missedUntil, notificationFailed } = item;
		if (
			durationMs !== undefined &&
			(typeof durationMs !== "number" || !Number.isSafeInteger(durationMs) || durationMs < 0)
		)
			return undefined;
		if (
			missedUntil !== undefined &&
			(status !== "missed" ||
				typeof missedUntil !== "number" ||
				!Number.isSafeInteger(missedUntil) ||
				missedUntil <= 0 ||
				missedUntil < startedAt ||
				missedUntil > 8_640_000_000_000_000)
		)
			return undefined;
		if (
			notificationFailed !== undefined &&
			(typeof notificationFailed !== "boolean" || (status !== "success" && status !== "failed"))
		)
			return undefined;
		const taskName = scope === "project" ? str(item.taskName) : undefined;
		if (
			scope === "project" &&
			(!taskName?.trim() ||
				records.some((row) => row.id === id) ||
				(records.at(-1)?.startedAt ?? startedAt) < startedAt)
		)
			return undefined;
		records.push({
			id,
			startedAt,
			status,
			...(taskName ? { taskName } : {}),
			sessionId: str(item.sessionId),
			preview: str(item.preview),
			error: str(item.error),
			reason: str(item.reason),
			missedCount: num(item.missedCount),
			durationMs,
			missedUntil,
			notificationFailed,
		});
	}
	if (value.hasMore && records.length === 0) return undefined;
	return { records, hasMore: value.hasMore };
}

function readMemoryFile(value: unknown): RemoteMemoryFile | undefined {
	if (!isRecord(value)) return undefined;
	return {
		content: str(value.content) ?? "",
		exists: value.exists === true,
		label: str(value.label),
	};
}

export function readMemorySnapshot(value: unknown): RemoteMemorySnapshot | undefined {
	if (!isRecord(value)) return undefined;
	const user = readMemoryFile(value.user);
	if (!user) return undefined;
	const project = value.project === undefined ? undefined : readMemoryFile(value.project);
	return { user, ...(project ? { project } : {}) };
}

const resourceCategories = new Set<RemoteResourceCategory>(["image", "video", "document", "code", "other"]);
const resourceOrigins = new Set<RemoteResourceOrigin>(["upload", "tool_media", "tool_file", "reply_link"]);

export function readResourceItem(value: unknown): RemoteResourceItem | undefined {
	if (!isRecord(value)) return undefined;
	const id = str(value.id);
	const sessionId = str(value.sessionId);
	const path = str(value.path);
	const name = str(value.name);
	if (!id || !sessionId || !path || !name) return undefined;
	const rawCategory = str(value.category) ?? "other";
	const category: RemoteResourceCategory = resourceCategories.has(rawCategory as RemoteResourceCategory)
		? (rawCategory as RemoteResourceCategory)
		: "other";
	const rawOrigin = str(value.origin) ?? "tool_file";
	const origin: RemoteResourceOrigin = resourceOrigins.has(rawOrigin as RemoteResourceOrigin)
		? (rawOrigin as RemoteResourceOrigin)
		: "tool_file";
	return {
		id,
		sessionId,
		sessionTitle: str(value.sessionTitle) ?? "",
		projectCwd: str(value.projectCwd) ?? "",
		projectName: str(value.projectName) ?? "",
		path,
		displayPath: str(value.displayPath) ?? path,
		name,
		mimeType: str(value.mimeType) ?? "application/octet-stream",
		category,
		origin,
		size: num(value.size) ?? 0,
		modifiedAt: num(value.modifiedAt) ?? 0,
	};
}

export function readResourceItems(value: unknown): RemoteResourceItem[] {
	const list = isRecord(value) && Array.isArray(value.items) ? value.items : [];
	return list.map(readResourceItem).filter((entry): entry is RemoteResourceItem => entry !== undefined);
}

export function readSessionActivitySnapshot(value: unknown): RemoteSessionActivitySnapshot {
	if (!isRecord(value)) return { todos: [], backgroundTasks: [] };
	const planRaw = isRecord(value.plan) ? value.plan : undefined;
	const permissionMode = str(value.permissionMode);
	const plan: RemotePlanSnapshot | undefined =
		planRaw && str(planRaw.content)
			? {
					content: str(planRaw.content) ?? "",
					status: str(planRaw.status) ?? "pending-review",
					...(str(planRaw.pendingRequestId) ? { pendingRequestId: str(planRaw.pendingRequestId) } : {}),
					...(str(planRaw.permissionMode) ? { permissionMode: str(planRaw.permissionMode) } : {}),
				}
			: undefined;
	const todos: RemoteTodoItem[] = (Array.isArray(value.todos) ? value.todos : []).flatMap((raw) => {
		if (!isRecord(raw)) return [];
		const content = str(raw.content);
		if (!content) return [];
		return [
			{
				id: str(raw.id) ?? content,
				content,
				status: str(raw.status) ?? "pending",
				...(str(raw.activeForm) ? { activeForm: str(raw.activeForm) } : {}),
			},
		];
	});
	const backgroundTasks: RemoteBackgroundTask[] = (
		Array.isArray(value.backgroundTasks) ? value.backgroundTasks : []
	).flatMap((raw) => {
		if (!isRecord(raw)) return [];
		const id = str(raw.id);
		const title = str(raw.title);
		if (!id || !title) return [];
		const kindRaw = str(raw.kind);
		const kind: RemoteBackgroundTask["kind"] = kindRaw === "subagent" || kindRaw === "mcp" ? kindRaw : "bash";
		return [
			{
				id,
				kind,
				title,
				status: str(raw.status) ?? "running",
				...(str(raw.detail) ? { detail: str(raw.detail) } : {}),
			},
		];
	});
	return {
		...(plan ? { plan } : {}),
		...(permissionMode ? { permissionMode } : {}),
		todos,
		backgroundTasks,
	};
}

export function readGitStatus(value: unknown): RemoteGitStatusResponse {
	if (!isRecord(value)) return { isRepo: false, entries: [] };
	const entries: RemoteGitStatusEntry[] = (Array.isArray(value.entries) ? value.entries : []).flatMap((raw) => {
		if (!isRecord(raw)) return [];
		const path = str(raw.path);
		const status = str(raw.status);
		return path && status ? [{ path, status }] : [];
	});
	return {
		isRepo: value.isRepo === true,
		...(value.truncated === true ? { truncated: true } : {}),
		...(str(value.branch) ? { branch: str(value.branch) } : {}),
		entries,
	};
}

/** Null means there are no visible records. Undefined means the reply cannot be displayed. */
export function readKnowledgeRecord(value: unknown, requested?: string): RemoteKnowledgeRecord | null | undefined {
	if (!isRecord(value)) return undefined;
	const row = value.record;
	if (row === null && requested === undefined) return null;
	if (!isRecord(row)) return undefined;
	const { id, updatedAt, newerId, olderId, items, truncated } = row;
	const valid = (key: unknown): key is string => typeof key === "string" && /^[a-f0-9]{24}$/.test(key);
	if (
		!valid(id) ||
		(requested !== undefined && requested !== id) ||
		(newerId !== undefined && !valid(newerId)) ||
		(olderId !== undefined && !valid(olderId)) ||
		typeof updatedAt !== "number" ||
		!Number.isSafeInteger(updatedAt) ||
		updatedAt < 0 ||
		updatedAt > 8_640_000_000_000_000 ||
		typeof truncated !== "boolean" ||
		!Array.isArray(items) ||
		items.length > 64
	)
		return undefined;
	const rows: RemoteKnowledgeRecord["items"][number][] = [];
	for (const item of items) {
		if (!isRecord(item) || typeof item.text !== "string" || item.text.length > 2001) return undefined;
		const kind = knowledgeItemKinds.find((name) => name === item.kind);
		if (!kind) return undefined;
		rows.push({ kind, text: item.text });
	}
	return { id, updatedAt, newerId, olderId, truncated, items: rows };
}

export function readKnowledgeListResponse(value: unknown): RemoteKnowledgeListResponse {
	if (!isRecord(value)) return { processing: false, bases: [] };
	const bases: RemoteKnowledgeBase[] = (Array.isArray(value.bases) ? value.bases : []).flatMap((raw) => {
		if (!isRecord(raw)) return [];
		const id = str(raw.id);
		const name = str(raw.name) ?? id;
		if (!id || !name) return [];
		return [
			{
				id,
				name,
				isDefault: raw.isDefault === true,
				updatedAt: num(raw.updatedAt) ?? 0,
				fileCount: num(raw.fileCount) ?? 0,
			},
		];
	});
	return { processing: value.processing === true, bases };
}

export function readKnowledgeDirResponse(value: unknown): RemoteKnowledgeDirResponse {
	if (!isRecord(value)) return { kbId: "", relPath: "", entries: [] };
	const entries: RemoteKnowledgeEntry[] = (Array.isArray(value.entries) ? value.entries : []).flatMap((raw) => {
		if (!isRecord(raw)) return [];
		const id = str(raw.id);
		const name = str(raw.name) ?? id;
		if (!id || !name) return [];
		return [
			{
				id,
				name,
				type: raw.type === "directory" ? "directory" : "file",
				size: num(raw.size) ?? 0,
				childCount: num(raw.childCount) ?? 0,
				...(str(raw.status) ? { status: str(raw.status) } : {}),
				hasWiki: raw.hasWiki === true,
				...(typeof raw.revision === "string" && /^[0-9a-f]{64}$/.test(raw.revision)
					? { revision: raw.revision }
					: {}),
			},
		];
	});
	return {
		kbId: str(value.kbId) ?? "",
		relPath: typeof value.relPath === "string" ? value.relPath : "",
		entries,
	};
}

export function readKnowledgeReadResponse(value: unknown): RemoteKnowledgeReadResponse | undefined {
	if (!isRecord(value)) return undefined;
	const name = str(value.name);
	if (!name) return undefined;
	return {
		name,
		mimeType: str(value.mimeType) ?? "application/octet-stream",
		dataBase64: typeof value.dataBase64 === "string" ? value.dataBase64 : "",
		size: num(value.size) ?? 0,
		isWiki: value.isWiki === true,
	};
}

function readProfileManagement(
	raw: Record<string, unknown>,
): Pick<RemoteAgentProfileSummary, "editableRevision" | "deleteImpact"> {
	if (!Number.isSafeInteger(raw.editableRevision) || !Array.isArray(raw.deleteImpact)) return {};
	const deleteImpact = raw.deleteImpact.flatMap((item) => {
		if (
			!isRecord(item) ||
			!str(item.teamId) ||
			!str(item.teamName) ||
			!Number.isSafeInteger(item.teamRevision) ||
			typeof item.deletesTeam !== "boolean"
		)
			return [];
		return [
			{
				teamId: String(item.teamId),
				teamName: String(item.teamName),
				teamRevision: Number(item.teamRevision),
				deletesTeam: item.deletesTeam,
				...(str(item.nextLeaderName) ? { nextLeaderName: str(item.nextLeaderName) } : {}),
			},
		];
	});
	return deleteImpact.length === raw.deleteImpact.length
		? { editableRevision: Number(raw.editableRevision), deleteImpact }
		: {};
}

export function readTeamCatalogResponse(value: unknown): RemoteTeamCatalogResponse {
	if (!isRecord(value)) return { agents: [], teams: [], sessions: [] };
	const agents: RemoteAgentProfileSummary[] = (Array.isArray(value.agents) ? value.agents : []).flatMap((raw) => {
		if (!isRecord(raw)) return [];
		const id = str(raw.id);
		const name = str(raw.name) ?? id;
		if (!id || !name) return [];
		return [
			{
				id,
				name,
				role: str(raw.role) ?? "",
				description: str(raw.description) ?? "",
				...readProfileManagement(raw),
				...(str(raw.libraryHandle) ? { libraryHandle: str(raw.libraryHandle) } : {}),
				...(str(raw.modelKey) ? { modelKey: str(raw.modelKey) } : {}),
			},
		];
	});
	const teams: RemoteTeamSummary[] = (Array.isArray(value.teams) ? value.teams : []).flatMap((raw) => {
		if (!isRecord(raw)) return [];
		const id = str(raw.id);
		const name = str(raw.name) ?? id;
		if (!id || !name) return [];
		const members: RemoteTeamMemberSummary[] = (Array.isArray(raw.members) ? raw.members : []).flatMap((m) => {
			if (!isRecord(m)) return [];
			const mid = str(m.id);
			if (!mid) return [];
			return [
				{
					id: mid,
					handle: str(m.handle) ?? mid,
					name: str(m.name) ?? mid,
					role: str(m.role) ?? "",
					isLeader: m.isLeader === true,
					...(m.bindingKind === "copy" || m.bindingKind === "reference" ? { bindingKind: m.bindingKind } : {}),
					...(typeof m.responsibility === "string" ? { responsibility: m.responsibility } : {}),
				},
			];
		});
		return [
			{
				id,
				name,
				description: str(raw.description) ?? "",
				leaderMemberId: str(raw.leaderMemberId) ?? "",
				...(Number.isSafeInteger(raw.maxAutomaticRetries)
					? { maxAutomaticRetries: Number(raw.maxAutomaticRetries) }
					: {}),
				...(Number.isSafeInteger(raw.editableRevision) &&
				Array.isArray(raw.members) &&
				members.length === raw.members.length
					? { editableRevision: num(raw.editableRevision) }
					: {}),
				members,
			},
		];
	});
	const sessions: RemoteTeamSessionSummary[] = (Array.isArray(value.sessions) ? value.sessions : []).flatMap((raw) => {
		if (!isRecord(raw)) return [];
		const id = str(raw.id);
		const teamId = str(raw.teamId);
		if (!id || !teamId) return [];
		return [
			{
				id,
				teamId,
				teamName: str(raw.teamName) ?? "",
				title: str(raw.title) ?? "",
				coordinationSessionPath: str(raw.coordinationSessionPath) ?? "",
				updatedAt: num(raw.updatedAt) ?? 0,
			},
		];
	});
	return { agents, teams, sessions };
}

export function readTeamSessionSnapshot(value: unknown): RemoteTeamSessionSnapshot | undefined {
	if (!isRecord(value) || !isRecord(value.session)) return undefined;
	const s = value.session;
	const id = str(s.id);
	const teamId = str(s.teamId);
	if (!id || !teamId) return undefined;
	const session: RemoteTeamSessionSummary = {
		id,
		teamId,
		teamName: str(s.teamName) ?? "",
		title: str(s.title) ?? "",
		coordinationSessionPath: str(s.coordinationSessionPath) ?? "",
		updatedAt: num(s.updatedAt) ?? 0,
	};
	const messages: RemoteTeamMessage[] = (Array.isArray(value.messages) ? value.messages : []).flatMap((raw) => {
		if (!isRecord(raw)) return [];
		const mid = str(raw.id);
		if (!mid) return [];
		return [
			{
				id: mid,
				role: str(raw.role) ?? "assistant",
				...(str(raw.senderId) ? { senderId: str(raw.senderId) } : {}),
				...(str(raw.senderName) ? { senderName: str(raw.senderName) } : {}),
				...(Array.isArray(raw.attachmentNames)
					? { attachmentNames: raw.attachmentNames.filter((name): name is string => typeof name === "string") }
					: {}),
				content: typeof raw.content === "string" ? raw.content : "",
				timestamp: num(raw.timestamp) ?? 0,
			},
		];
	});
	const activities: RemoteTeamActivity[] = (Array.isArray(value.activities) ? value.activities : []).flatMap((raw) => {
		if (!isRecord(raw)) return [];
		const memberId = str(raw.memberId);
		if (!memberId) return [];
		return [
			{
				memberId,
				memberName: str(raw.memberName) ?? memberId,
				status: str(raw.status) ?? "idle",
				...(str(raw.detail) ? { detail: str(raw.detail) } : {}),
			},
		];
	});
	return { session, messages, activities };
}

export function readBatchProjectSummaries(value: unknown): RemoteBatchProjectSummary[] {
	const list = isRecord(value) && Array.isArray(value.projects) ? value.projects : [];
	return list.flatMap((raw) => {
		if (!isRecord(raw)) return [];
		const id = str(raw.id);
		const name = str(raw.name) ?? id;
		if (!id || !name) return [];
		const tasks: RemoteBatchTaskItem[] = (Array.isArray(raw.tasks) ? raw.tasks : []).flatMap((t) => {
			if (!isRecord(t)) return [];
			const tid = str(t.id);
			if (!tid) return [];
			return [
				{
					id: tid,
					name: str(t.name) ?? tid,
					status: str(t.status) ?? "pending",
					...(str(t.error) ? { error: str(t.error) } : {}),
					...(str(t.sessionId) ? { sessionId: str(t.sessionId) } : {}),
					updatedAt: num(t.updatedAt) ?? 0,
				},
			];
		});
		return [
			{
				id,
				name,
				prompt: typeof raw.prompt === "string" ? raw.prompt : "",
				concurrency: num(raw.concurrency) ?? 1,
				executionMode:
					raw.executionMode === "sandbox" || raw.executionMode === "full-access" || raw.executionMode === "inherit"
						? raw.executionMode
						: undefined,
				total: num(raw.total) ?? tasks.length,
				completed: num(raw.completed) ?? 0,
				running: num(raw.running) ?? 0,
				failed: num(raw.failed) ?? 0,
				pending: num(raw.pending) ?? 0,
				paused: num(raw.paused) ?? 0,
				updatedAt: num(raw.updatedAt) ?? 0,
				tasks,
			},
		];
	});
}

export function readArchivedSessions(value: unknown): RemoteArchivedSession[] {
	const list = isRecord(value) && Array.isArray(value.sessions) ? value.sessions : [];
	return list.flatMap((raw) => {
		if (!isRecord(raw)) return [];
		const path = str(raw.path);
		if (!path) return [];
		return [
			{
				id: str(raw.id) ?? path,
				path,
				title: str(raw.title) ?? path,
				projectCwd: str(raw.projectCwd) ?? "",
				projectName: str(raw.projectName) ?? "",
				archivedAt: num(raw.archivedAt) ?? 0,
			},
		];
	});
}

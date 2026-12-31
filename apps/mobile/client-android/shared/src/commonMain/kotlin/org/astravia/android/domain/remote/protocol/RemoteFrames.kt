package org.astravia.android.domain.remote.protocol

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

const val REMOTE_PROTOCOL_VERSION = 2

@Serializable
enum class RemoteRole {
    @SerialName("mobile")
    Mobile,

    @SerialName("desktop")
    Desktop,
}

@Serializable
data class RemoteCapabilities(
    val chat: Boolean,
    val sessionRead: Boolean,
    val fileRead: Boolean? = null,
    val fileWrite: Boolean? = null,
    val projectManagement: Boolean? = null,
    val fileReferences: Boolean? = null,
    val goalMode: Boolean? = null,
    val knowledgeBatch: Boolean? = null,
    val queueAttachments: Boolean? = null,
    val automationAbort: Boolean? = null,
    val knowledgeRecords: Boolean? = null,
    val knowledgeSettings: Boolean? = null,
    val automationNotifications: Boolean? = null,
    val desktopIntegrations: Boolean? = null,
    val desktopSsh: Boolean? = null,
    val sessionTerminal: Boolean? = null,
    val sessionDiagnostics: Boolean? = null,
    val messageDeletion: Boolean? = null,
    val sessionTimeline: Boolean? = null,
    val sessionExport: Boolean? = null,
    val sessionExportHtml: Boolean? = null,
    val automationBinding: Boolean? = null,
    val sessionAgents: Boolean? = null,
    val automationModels: Boolean? = null,
    val automationCalendar: Boolean? = null,
    val automationAgents: Boolean? = null,
    val automationDedicated: Boolean? = null,
    val automationLatest: Boolean? = null,
    val automationRetarget: Boolean? = null,
    val automationEvents: Boolean? = null,
    val automationProjectHistory: Boolean? = null,
    val automationCron: Boolean? = null,
    val taskOutput: Boolean? = null,
    val fileManagement: Boolean? = null,
    val messageVersions: Boolean? = null,
    val queueEditing: Boolean? = null,
    val teamMembers: Boolean? = null,
    val teamManagement: Boolean? = null,
    val teamAttachments: Boolean? = null,
    val batchCreate: Boolean? = null,
    val batchConfiguration: Boolean? = null,
    val automationManagement: Boolean? = null,
    val toolResult: Boolean? = null,
    val approvals: Boolean? = null,
    val gitDiff: Boolean? = null,
    val terminal: Boolean? = null,
    val screen: Boolean? = null,
    val input: Boolean? = null,
    val automations: Boolean? = null,
    val memory: Boolean? = null,
    val resources: Boolean? = null,
    val activity: Boolean? = null,
    val knowledge: Boolean? = null,
    val teams: Boolean? = null,
    val batchTasks: Boolean? = null,
    val workspaceAdmin: Boolean? = null,
    val chunkedUploads: Boolean? = null,
    val sessionSearch: Boolean? = null,
    val sessionTags: Boolean? = null,
    val advancedSearch: Boolean? = null,
    val sessionQueue: Boolean? = null,
)

@Serializable
sealed interface RemoteFrame

sealed interface RemoteSessionFrame : RemoteFrame

@Serializable
@SerialName("hello")
data class RemoteHello(
    val protocolVersion: Int = REMOTE_PROTOCOL_VERSION,
    val role: RemoteRole,
    val deviceId: String,
    val deviceName: String,
    val capabilities: RemoteCapabilities,
    val connectionId: String,
    val identityKey: String,
    val ephemeralKey: String,
) : RemoteFrame

@Serializable
@SerialName("hello_ack")
data class RemoteHelloAck(
    val protocolVersion: Int = REMOTE_PROTOCOL_VERSION,
    val connectionId: String,
    val peerDeviceId: String,
    val peerIdentityKey: String,
    val peerEphemeralKey: String,
) : RemoteFrame

@Serializable
@SerialName("pairing_pending")
data class RemotePairingPending(
    val connectionId: String,
    val peerDeviceId: String,
    val peerIdentityKey: String,
) : RemoteFrame

@Serializable
@SerialName("peer_status")
data class RemotePeerStatus(val online: Boolean) : RemoteFrame

@Serializable
@SerialName("sealed")
data class RemoteSealed(
    val nonce: String,
    val ciphertext: String,
) : RemoteFrame

@Serializable
enum class RemoteRequestMethod {
    @SerialName("project.list") ProjectList,
    @SerialName("session.list") SessionList,
    @SerialName("session.search") SessionSearch,
    @SerialName("session.tags") SessionTags,
    @SerialName("session.queue") SessionQueue,
    @SerialName("session.versions") SessionVersions,
    @SerialName("session.versions.change") SessionVersionsChange,
    @SerialName("session.queue.draft") SessionQueueDraft,
    @SerialName("approval.list") ApprovalList,
    @SerialName("push.configure") PushConfigure,
    @SerialName("approval.respond") ApprovalRespond,
    @SerialName("session.create") SessionCreate,
    @SerialName("session.open") SessionOpen,
    @SerialName("session.history") SessionHistory,
    @SerialName("session.prompt") SessionPrompt,
    @SerialName("session.upload") SessionUpload,
    @SerialName("model.list") ModelList,
    @SerialName("session.configure") SessionConfigure,
    @SerialName("session.rename") SessionRename,
    @SerialName("session.pin") SessionPin,
    @SerialName("session.delete") SessionDelete,
    @SerialName("session.respond") SessionRespond,
    @SerialName("session.abort") SessionAbort,
    @SerialName("session.resume") SessionResume,
    @SerialName("diagnostics.snapshot") DiagnosticsSnapshot,
    @SerialName("screen.subscribe") ScreenSubscribe,
    @SerialName("skill.list") SkillList,
    @SerialName("file.list") FileList,
    @SerialName("file.stat") FileStat,
    @SerialName("file.read") FileRead,
    @SerialName("file.references") FileReferences,
    @SerialName("session.goal") SessionGoal,
    @SerialName("knowledge.batch") KnowledgeBatch,
    @SerialName("session.prompt.recalled") SessionPromptRecalled,
    @SerialName("automation.bind") AutomationBind,
    @SerialName("automation.abort") AutomationAbort,
    @SerialName("knowledge.records") KnowledgeRecords,
    @SerialName("knowledge.settings") KnowledgeSettings,
    @SerialName("automation.notifications") AutomationNotifications,
    @SerialName("desktop.integrations") DesktopIntegrations,
    @SerialName("desktop.ssh") DesktopSsh,
    @SerialName("session.terminal") SessionTerminal,
    @SerialName("session.diagnostics") SessionDiagnostics,
    @SerialName("session.timeline") SessionTimeline,
    @SerialName("session.export") SessionExport,
    @SerialName("session.agents") SessionAgents,
    @SerialName("session.agent.create") SessionAgentCreate,
    @SerialName("automation.models") AutomationModels,
    @SerialName("automation.preview") AutomationPreview,
    @SerialName("automation.dedicate") AutomationDedicate,
    @SerialName("automation.latest") AutomationLatest,
    @SerialName("automation.retarget") AutomationRetarget,
    @SerialName("session.task.output") SessionTaskOutput,
    @SerialName("file.manage") FileManage,
    @SerialName("file.edit") FileEdit,
    @SerialName("file.save") FileSave,

    /** Plugin tool-call views for a WebView (ADR-0173); sent only to a desktop that declares `pluginViews`. */
    @SerialName("plugin.views") PluginViews,
    @SerialName("plugin.asset") PluginAsset,
    @SerialName("tool.call") ToolCall,
    @SerialName("tool.result") ToolResult,
    @SerialName("plugin.call") PluginCall,
    @SerialName("automation.list") AutomationList,
    @SerialName("automation.toggle") AutomationToggle,
    @SerialName("automation.run") AutomationRun,
    @SerialName("automation.create") AutomationCreate,
    @SerialName("automation.update") AutomationUpdate,
    @SerialName("automation.history") AutomationHistory,
    @SerialName("automation.project.history") AutomationProjectHistory,
    @SerialName("automation.delete") AutomationDelete,
    @SerialName("memory.read") MemoryRead,
    @SerialName("memory.write") MemoryWrite,
    @SerialName("resource.list") ResourceList,
    @SerialName("session.activity") SessionActivity,
    @SerialName("session.activity.action") SessionActivityAction,
    @SerialName("session.plan.respond") SessionPlanRespond,
    @SerialName("session.retry") SessionRetry,
    @SerialName("session.compact") SessionCompact,
    @SerialName("knowledge.list") KnowledgeList,
    @SerialName("knowledge.dir") KnowledgeDir,
    @SerialName("knowledge.scan") KnowledgeScan,
    @SerialName("knowledge.retry") KnowledgeRetry,
    @SerialName("knowledge.create") KnowledgeCreate,
    @SerialName("knowledge.rename") KnowledgeRename,
    @SerialName("knowledge.upload") KnowledgeUpload,
    @SerialName("knowledge.delete") KnowledgeDelete,
    @SerialName("knowledge.read") KnowledgeRead,
    @SerialName("team.catalog") TeamCatalog,
    @SerialName("team.members.update") TeamMembersUpdate,
    @SerialName("team.manage") TeamManage,
    @SerialName("team.session.upload") TeamSessionUpload,
    @SerialName("team.session.get") TeamSessionGet,
    @SerialName("team.session.create") TeamSessionCreate,
    @SerialName("team.session.send") TeamSessionSend,
    @SerialName("team.session.abort") TeamSessionAbort,
    @SerialName("team.session.rename") TeamSessionRename,
    @SerialName("team.session.delete") TeamSessionDelete,
    @SerialName("batch.list") BatchList,
    @SerialName("batch.create") BatchCreate,
    @SerialName("batch.options") BatchOptions,
    @SerialName("batch.update") BatchUpdate,
    @SerialName("batch.recover") BatchRecover,
    @SerialName("batch.action") BatchAction,
    @SerialName("session.archive") SessionArchive,
    @SerialName("session.archived.list") SessionArchivedList,
    @SerialName("session.space") SessionSpace,
    @SerialName("space.create") SpaceCreate,
    @SerialName("space.rename") SpaceRename,
    @SerialName("space.delete") SpaceDelete,
    @SerialName("skill.uninstall") SkillUninstall,
    @SerialName("skill.toggle") SkillToggle,
    @SerialName("skill.install") SkillInstall,
    @SerialName("project.git.status") ProjectGitStatus,
    @SerialName("project.git.diff") ProjectGitDiff,
    @SerialName("project.catalog") ProjectCatalog,
    @SerialName("project.manage") ProjectManage,
    @SerialName("project.git.branches") ProjectGitBranches,
    @SerialName("project.git.change") ProjectGitChange,
}

@Serializable
@SerialName("request")
data class RemoteRequest(
    val requestId: String,
    val method: RemoteRequestMethod,
    val sessionId: String? = null,
    val payload: JsonElement? = null,
) : RemoteSessionFrame

@Serializable
@SerialName("response")
data class RemoteResponse(
    val requestId: String,
    val success: Boolean,
    val payload: JsonElement? = null,
    val error: RemoteError? = null,
) : RemoteSessionFrame

@Serializable
enum class RemoteEventName {
    @SerialName("device.status") DeviceStatus,
    @SerialName("device.paired") DevicePaired,
    @SerialName("device.revoked") DeviceRevoked,
    @SerialName("session.list") SessionList,
    @SerialName("session.state") SessionState,
    @SerialName("session.message") SessionMessage,
    @SerialName("session.tool") SessionTool,
    @SerialName("session.input") SessionInput,
    @SerialName("session.resync") SessionResync,
    @SerialName("diagnostics.updated") DiagnosticsUpdated,
    @SerialName("screen.status") ScreenStatus,
    @SerialName("screen.cursor") ScreenCursor,
    @SerialName("automation.changed") AutomationChanged,

    /** The desktop's plugin view list changed (ADR-0173). */
    @SerialName("plugin.views") PluginViews,
}

@Serializable
@SerialName("event")
data class RemoteEvent(
    val eventId: String,
    val sequence: Long,
    val name: RemoteEventName,
    val sessionId: String? = null,
    val payload: JsonElement? = null,
) : RemoteSessionFrame

@Serializable
@SerialName("ack")
data class RemoteAck(val sequence: Long) : RemoteSessionFrame

@Serializable
@SerialName("resume")
data class RemoteResume(val lastEventSequence: Long) : RemoteSessionFrame

@Serializable
enum class RemoteErrorCode {
    @SerialName("invalid_frame") InvalidFrame,
    @SerialName("unsupported_version") UnsupportedVersion,
    @SerialName("unauthorized") Unauthorized,
    @SerialName("approval_rejected") ApprovalRejected,
    @SerialName("not_found") NotFound,
    @SerialName("busy") Busy,
    @SerialName("request_timeout") RequestTimeout,
    @SerialName("transport_closed") TransportClosed,
    @SerialName("internal_error") InternalError,

    /** The file lies outside what the phone may read (ADR-0139). */
    @SerialName("forbidden") Forbidden,

    /** The file is larger than a phone may preview. */
    @SerialName("too_large") TooLarge,

    /** The file changed between two chunks of one `file.read`, or a `plugin.asset` revision is stale; start again. */
    @SerialName("file_changed") FileChanged,
}

@Serializable
data class RemoteError(
    val code: RemoteErrorCode,
    val message: String,
    val retryable: Boolean,
)

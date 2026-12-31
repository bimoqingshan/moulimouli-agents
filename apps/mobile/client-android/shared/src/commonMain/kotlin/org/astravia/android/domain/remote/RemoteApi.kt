package org.astravia.android.domain.remote

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import org.astravia.android.core.nowEpochMs
import java.util.TimeZone

/*
 * Payload contracts carried inside requests, responses and events (port of the
 * iOS `RemoteAPI.swift`, itself a port of `packages/remote-control/src/api.ts`).
 * Readers are tolerant: unknown fields are dropped and malformed entries skipped.
 */

@Serializable
enum class RemoteSessionStatus {
    @SerialName("idle") Idle,
    @SerialName("running") Running,
    @SerialName("thinking") Thinking,
    @SerialName("waiting_input") WaitingInput,
    @SerialName("completed") Completed,
    @SerialName("error") Error,
    @SerialName("aborted") Aborted,
    ;

    val isActive: Boolean
        get() = this == Running || this == Thinking || this == WaitingInput

    companion object {
        fun parse(value: String?): RemoteSessionStatus =
            when (value) {
                "running" -> Running
                "thinking" -> Thinking
                "waiting_input" -> WaitingInput
                "completed" -> Completed
                "error" -> Error
                "aborted" -> Aborted
                else -> Idle
            }
    }
}

@Serializable
data class RemoteProjectSummary(
    val cwd: String,
    val name: String,
    /** "conversation" for the desktop's project-less chats, otherwise "project". */
    val kind: String,
    val sessionCount: Int,
    /** The workspace a project belongs to; [MAIN_SPACE_ID] from a desktop that reports none. */
    val spaceId: String = MAIN_SPACE_ID,
) {
    val isConversation: Boolean
        get() = kind == "conversation"
}

/** The id of the desktop's main workspace; it is never listed in `project.list`'s `spaces`. */
const val MAIN_SPACE_ID = "main"

/** `kind` is "solar" (a desktop icon name) or "emoji" (the emoji itself in `value`). */
@Serializable
data class RemoteSpaceIcon(val kind: String, val value: String)

/** A custom workspace of the desktop. */
@Serializable
data class RemoteSpace(val id: String, val name: String, val icon: RemoteSpaceIcon)

@Serializable
data class RemoteSessionSummary(
    val id: String,
    val projectCwd: String,
    val projectName: String,
    val title: String,
    val preview: String? = null,
    val updatedAt: Long,
    val status: RemoteSessionStatus,
    /** True when the desktop currently holds a live runtime instance for it. */
    val live: Boolean,
    /** Set while pinned, shared with the desktop sidebar; newer pins sort first. */
    val pinnedAt: Long? = null,
    /** The workspace of a conversation, or of the session's project; [MAIN_SPACE_ID] from a desktop that reports none. */
    val spaceId: String = MAIN_SPACE_ID,
    /** Set when the session runs in a Git worktree of its project; a desktop without worktrees sends none. */
    val worktree: RemoteSessionWorktree? = null,
    val canBindAutomation: Boolean = false,
    val pendingPlanReview: Boolean = false,
) {
    val pinned: Boolean
        get() = pinnedAt != null

    fun allowsAutomation(project: String?): Boolean =
        canBindAutomation && projectCwd == project && worktree?.removed != true
}

@Serializable
data class RemoteSessionWorktree(
    /** The branch checked out there; null when HEAD is detached or the worktree is gone. */
    val branch: String? = null,
    /** The worktree directory was deleted: the desktop can no longer open the session, only delete it. */
    val removed: Boolean = false,
)

@Serializable
data class RemoteQuestionOption(val label: String, val description: String)

@Serializable
data class RemoteQuestionItem(
    val question: String,
    val header: String,
    val options: List<RemoteQuestionOption>,
    val multiSelect: Boolean,
)

@Serializable
data class RemoteQuestionRequest(val requestId: String, val questions: List<RemoteQuestionItem>)

data class RemoteQuestionAnswer(val question: String, val answers: List<String>) {
    fun toJson(): JsonObject =
        buildJsonObject {
            put("question", question)
            put("answers", buildJsonArray { answers.forEach { add(JsonPrimitive(it)) } })
        }
}

/** What a `session.upload` carries: a picture the desktop can look at, or any other file. */
@Serializable
enum class AttachmentKind(val wire: String) {
    @SerialName("image") Image("image"),
    @SerialName("file") File("file"),
}

@Serializable
data class RemoteSessionError(val code: String, val message: String)

@Serializable
data class RemoteSessionState(
    val status: RemoteSessionStatus,
    val detail: String? = null,
    /** Display name of the session's model. */
    val model: String? = null,
    /** `provider/modelId`, as `session.configure` takes it. */
    val modelKey: String? = null,
    val thinkingLevel: String? = null,
    val contextPercent: Double? = null,
    val error: RemoteSessionError? = null,
    /** Present while the desktop waits for an answer that the phone may give. */
    val pendingQuestion: RemoteQuestionRequest? = null,
    val pendingPlanReview: Boolean = false,
    /** Ordinary status updates omit this. Only an explicit empty queue clears the last snapshot. */
    val queue: RemoteSessionQueue? = null,
)

/** A model the session can switch to, with the thinking levels it accepts. */
@Serializable
data class RemoteModelOption(
    /** `provider/modelId`. */
    val key: String,
    val name: String,
    val provider: String,
    /** Empty when the model has no thinking control; otherwise starts with "off" or "none". */
    val thinkingLevels: List<String>,
    val defaultThinkingLevel: String? = null,
    val supportsImage: Boolean,
)

enum class RemoteToolPhase {
    Generating,
    Started,
    Updated,
    Phase,
    Completed,
    Failed,
    ;

    companion object {
        fun parse(value: String?): RemoteToolPhase? =
            when (value) {
                "generating" -> Generating
                "started" -> Started
                "updated" -> Updated
                "phase" -> Phase
                "completed" -> Completed
                "failed" -> Failed
                else -> null
            }
    }
}

@Serializable
data class RemoteToolMedia(
    val kind: String,
    val path: String,
    val name: String,
    val mimeType: String = "application/octet-stream",
    val title: String? = null,
    val width: Double? = null,
    val height: Double? = null,
    val durationSeconds: Double? = null,
)

data class RemoteToolEvent(
    val toolCallId: String,
    val toolName: String,
    val phase: RemoteToolPhase,
    val args: String? = null,
    val result: String? = null,
    val label: String? = null,
    val durationMs: Double? = null,
    val media: List<RemoteToolMedia> = emptyList(),
)

sealed interface RemoteMessageEvent {
    data class User(val text: String, val at: Long, val materials: List<VersionMaterial>? = null) : RemoteMessageEvent

    data class AssistantDelta(val text: String) : RemoteMessageEvent

    data class ThinkingDelta(val text: String) : RemoteMessageEvent

    data class TurnEnd(val at: Long) : RemoteMessageEvent
}

data class RemoteToolCallSummary(
    val toolCallId: String,
    val toolName: String,
    val args: String? = null,
    val result: String? = null,
    val isError: Boolean = false,
    val durationMs: Double? = null,
    val media: List<RemoteToolMedia> = emptyList(),
)

sealed interface RemoteTranscriptEntry {
    val id: String

    data class User(
        override val id: String,
        val text: String,
        val at: Long?,
        val materials: List<VersionMaterial>? = null,
    ) : RemoteTranscriptEntry

    data class Assistant(
        override val id: String,
        val text: String,
        val thinking: String?,
        val toolCalls: List<RemoteToolCallSummary>,
        val at: Long?,
        val error: String?,
    ) : RemoteTranscriptEntry

    data class Marker(override val id: String, val text: String, val at: Long?) : RemoteTranscriptEntry
}

data class RemoteDeviceStatus(
    val deviceName: String,
    val osLabel: String?,
    val lanEndpoints: List<String>,
    val relayEnabled: Boolean,
    val runningSessionCount: Int,
    /** Whether this phone may view and operate the desktop's screen; null from desktops that let every phone view. */
    val desktopControl: Boolean? = null,
    /** The relay the desktop uses now; a phone paired with another one follows it. Null when away access is off, or from older desktops. */
    val relayBaseUrl: String? = null,
    /**
     * Whether the desktop answers `screen.subscribe` and captures only while it is open
     * (ADR-0140); older desktops share the screen whenever the P2P link is up.
     */
    val screen: Boolean = false,
    /** Whether the desktop answers `file.list`, `file.stat` and `file.read` (ADR-0139). */
    val fileRead: Boolean = false,
    val toolResult: Boolean = false,
    /** Whether the desktop answers `plugin.views`, `plugin.asset`, `tool.call` and `plugin.call` (ADR-0173). */
    val pluginViews: Boolean = false,
    /** Whether the desktop answers `automation.*` scheduled task requests. */
    val automations: Boolean = false,
    /** Whether the desktop answers `memory.read` and `memory.write` requests. */
    val memory: Boolean = false,
    /** Whether the desktop answers `resource.list` requests. */
    val resources: Boolean = false,
    /** Whether the desktop answers `session.activity`. */
    val activity: Boolean = false,
    /** Whether the desktop answers `knowledge.*`. */
    val knowledge: Boolean = false,
    /** Whether the desktop answers `team.*`. */
    val teams: Boolean = false,
    /** Whether the desktop answers `batch.*`. */
    val batchTasks: Boolean = false,
    /** Whether the desktop answers `session.archive`, `session.archived.list`, `session.space`, `skill.uninstall`. */
    val workspaceAdmin: Boolean = false,
    val chunkedUploads: Boolean = false,
    val sessionSearch: Boolean = false,
    val sessionTags: Boolean = false,
    val advancedSearch: Boolean = false,
    val sessionQueue: Boolean = false,
    /** null on older desktops, false when editing is disabled for this phone. */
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
    val approvals: Boolean? = null,
    val approvalRevision: Long? = null,
    val pushRoute: String? = null,
    val pushEnabled: Boolean = false,
    val gitDiff: Boolean = false,
) {
    val canOpenTerminal get() = sessionTerminal == true && desktopControl != false
    val canManageSsh get() = desktopSsh == true && projectManagement != false
}

@Serializable
data class RemoteResourceItem(
    val id: String,
    val sessionId: String,
    val sessionTitle: String = "",
    val projectCwd: String = "",
    val projectName: String = "",
    val path: String,
    val displayPath: String = path,
    val name: String,
    val mimeType: String = "application/octet-stream",
    val category: String = "other",
    val origin: String = "tool_file",
    val size: Long = 0,
    val modifiedAt: Long = 0,
)

@Serializable
data class RemoteAutomationModel(val key: String, val reasoning: String? = null) {
    val valid: Boolean get() = key.isNotBlank() && (reasoning == null || reasoning.isNotBlank())

    fun toJson(): JsonObject = buildJsonObject {
        put("key", key)
        if (reasoning != null) put("reasoning", reasoning)
    }

    companion object {
        fun read(value: JsonElement): RemoteAutomationModel? {
            val obj = value as? JsonObject ?: return null
            val key = obj.string("key") ?: return null
            val level = if ("reasoning" in obj) obj.string("reasoning") ?: return null else null
            return RemoteAutomationModel(key, level).takeIf { it.valid }
        }
    }
}

@Serializable
data class RemoteAutomationPolicy(
    val notifyClaw: Boolean,
    val precheckTimeoutSeconds: Int? = null,
    val webhooks: Webhooks? = null,
) {
    @Serializable
    enum class Delivery {
        @SerialName("always") Always,
        @SerialName("success") Success,
        @SerialName("failure") Failure,
    }

    @Serializable
    data class Webhooks(val count: Long, @SerialName("when") val delivery: Delivery)

    companion object {
        fun read(value: JsonElement): RemoteAutomationPolicy? {
            val obj = value as? JsonObject ?: return null
            val notifyClaw = obj.bool("notifyClaw") ?: return null
            val seconds = obj["precheckTimeoutSeconds"]?.let { raw ->
                (raw as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull?.takeIf { it in 1..3600 } ?: return null
            }
            val webhooks = obj["webhooks"]?.let { raw ->
                val hooks = raw as? JsonObject ?: return null
                val count = (hooks["count"] as? JsonPrimitive)?.takeUnless { it.isString }?.longOrNull
                    ?.takeIf { it in 1L..9_007_199_254_740_991L } ?: return null
                val delivery = when (hooks.string("when")) {
                    "always" -> Delivery.Always
                    "success" -> Delivery.Success
                    "failure" -> Delivery.Failure
                    else -> return null
                }
                Webhooks(count, delivery)
            }
            return RemoteAutomationPolicy(notifyClaw, seconds, webhooks)
        }
    }
}

@Serializable
data class RemoteAutomationTask(
    val id: String,
    val name: String,
    val prompt: String = "",
    val enabled: Boolean = false,
    val scheduleKind: String = "custom",
    val scheduleSummary: String = "",
    val projectCwd: String = "",
    val projectName: String = "",
    val running: Boolean = false,
    val lastRunAt: Long? = null,
    val lastStatus: String? = null,
    val nextRunAt: Long? = null,
    val suspendedReason: String? = null,
    val updatedAt: Long? = null,
    val targetMode: String? = null,
    val boundSessionId: String? = null,
    val model: RemoteAutomationModel? = null,
    val timing: RemoteAutomationTiming? = null,
    val runId: String? = null,
    val agentProfileId: String? = null,
    val agentName: String? = null,
    val policy: RemoteAutomationPolicy? = null,
    val createdAt: Long? = null,
) {
    val awaitingSession: Boolean get() = targetMode == "same-session" && boundSessionId == null
}

sealed interface AutomationChatResult {
    data class Available(val id: String) : AutomationChatResult
    data object Unavailable : AutomationChatResult
    data object Failed : AutomationChatResult
}

enum class AutomationStopResult { Requested, Changed, Failed }

enum class WorkspaceSaveResult { Saved, Conflict, Failed }

@Serializable
data class RemoteAutomationTiming(
    val scheduleKind: String,
    val hour: Int? = null,
    val minute: Int? = null,
    val weekdays: List<Int>? = null,
    val everyMinutes: Int? = null,
    val at: Long? = null,
    val monthDays: List<Int>? = null,
    val lastDay: Boolean? = null,
    val cron: String? = null,
) {
    val isCalendar: Boolean get() = at == null && everyMinutes == null

    /** Keep anchored intervals and one-off dates out of recurring calendar expressions. */
    val cronDraft: String?
        get() {
            if (cron != null) return cron
            val minute = minute ?: return null
            if (hour == null) return "$minute * * * *"
            val dates = monthDays.orEmpty().map(Int::toString) + if (lastDay == true) listOf("L") else emptyList()
            val day = dates.joinToString(",").ifEmpty { "*" }
            val weekday = weekdays?.joinToString(",") ?: "*"
            return "$minute $hour $day * $weekday"
        }

    companion object {
        private fun days(value: JsonElement?, range: IntRange): List<Int>? {
            val raw = value as? JsonArray ?: return null
            if (raw.size > range.count()) return null
            val selected = raw.map { (it as? JsonPrimitive)?.takeUnless { day -> day.isString }?.intOrNull ?: return null }
            if (selected.any { it !in range } || selected.distinct().size != raw.size) return null
            return selected.sorted()
        }

        fun read(value: JsonElement?): RemoteAutomationTiming? {
            val obj = value as? JsonObject ?: return null
            fun integer(key: String) = (obj[key] as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull
            val kind = obj.text("scheduleKind")
            if (kind != "custom" && "cron" in obj) return null
            return when (kind) {
                "custom" -> {
                    if (listOf("at", "everyMinutes", "hour", "minute", "weekdays", "monthDays", "lastDay").any(obj::containsKey)) return null
                    val plan = AutomationCron.parse(obj.string("cron") ?: return null) ?: return null
                    RemoteAutomationTiming(kind, cron = plan.normalized)
                }
                "once" -> {
                    val at = (obj["at"] as? JsonPrimitive)?.takeUnless { it.isString }?.longOrNull ?: return null
                    if (at !in 1..8_640_000_000_000_000L) return null
                    RemoteAutomationTiming(kind, at = at)
                }
                "interval" -> {
                    val every = integer("everyMinutes")?.takeIf { it in 1..10_080 } ?: return null
                    RemoteAutomationTiming(kind, everyMinutes = every)
                }
                "hourly", "daily", "weekly", "monthly" -> {
                    val minute = integer("minute")?.takeIf { it in 0..59 } ?: return null
                    if (kind == "hourly") return RemoteAutomationTiming(kind, minute = minute)
                    val hour = integer("hour")?.takeIf { it in 0..23 } ?: return null
                    if (kind == "daily") return RemoteAutomationTiming(kind, hour, minute)
                    if (kind == "weekly") {
                        val chosen = days(obj["weekdays"], 0..6)?.takeIf { it.isNotEmpty() } ?: return null
                        return RemoteAutomationTiming(kind, hour, minute, weekdays = chosen)
                    }
                    val last = obj.bool("lastDay") ?: return null
                    val chosen = days(obj["monthDays"], 1..31) ?: return null
                    if (!last && chosen.isEmpty()) return null
                    RemoteAutomationTiming(kind, hour, minute, monthDays = chosen, lastDay = last)
                }
                else -> null
            }
        }
    }
}

sealed interface AutomationPreviewResult {
    data class Ready(val preview: AutomationPreview) : AutomationPreviewResult
    data object Invalid : AutomationPreviewResult
    data object Unavailable : AutomationPreviewResult
}

data class AutomationPreview(val timeZone: String, val nextRunAt: Long) {
    companion object {
        fun read(value: JsonElement?): AutomationPreview? {
            val obj = value as? JsonObject ?: return null
            val zone = obj.text("timeZone") ?: return null
            // TimeZone silently returns GMT for unknown identifiers.
            if (TimeZone.getTimeZone(zone).id != zone) return null
            val at = (obj["nextRunAt"] as? JsonPrimitive)?.takeUnless { it.isString }?.longOrNull ?: return null
            if (at !in 1..8_640_000_000_000_000L) return null
            return AutomationPreview(zone, at)
        }
    }
}

data class RemoteAutomationRun(
    val id: String,
    val startedAt: Long,
    val status: String,
    val sessionId: String?,
    val preview: String?,
    val error: String?,
    val reason: String?,
    val missedCount: Int?,
    val durationMs: Long? = null,
    val missedUntil: Long? = null,
    val notificationFailed: Boolean = false,
    val taskName: String? = null,
)

data class RemoteAutomationHistory(val records: List<RemoteAutomationRun>, val hasMore: Boolean)

data class RemoteAutomationCreateRequest(
    val name: String,
    val prompt: String,
    val scheduleKind: String = "daily",
    val hour: Int = 9,
    val minute: Int = 0,
    val weekdays: List<Int> = listOf(1),
    val everyMinutes: Int = 60,
    val at: Long? = null,
    val projectCwd: String? = null,
    val enabled: Boolean = true,
    val boundSessionId: String? = null,
    val model: RemoteAutomationModel? = null,
    val monthDays: List<Int> = emptyList(),
    val lastDay: Boolean = false,
    val agentProfileId: String? = null,
    val dedicated: Boolean = false,
    val retarget: Boolean = false,
    val cron: String = "",
) {
    val timing: RemoteAutomationTiming? get() = RemoteAutomationTiming.read(timingJson())

    fun needsCalendarSupport(editing: RemoteAutomationTask? = null): Boolean =
        (scheduleKind == "hourly" || scheduleKind == "monthly" || scheduleKind == "custom") &&
            (editing == null || editing.timing != null && editing.timing != timing)

    fun canSendTiming(desktop: RemoteDeviceStatus?, editing: RemoteAutomationTask? = null): Boolean =
        !needsCalendarSupport(editing) ||
            (desktop?.automationCalendar == true && (scheduleKind != "custom" || desktop.automationCron == true))

    fun matchesTiming(saved: RemoteAutomationTask, editing: RemoteAutomationTask? = null): Boolean {
        if (!needsCalendarSupport(editing) && editing?.timing?.cron == null) return true
        return saved.scheduleKind == scheduleKind && saved.timing == timing
    }

    fun isValid(projects: List<RemoteProjectSummary>, editing: RemoteAutomationTask? = null, now: Long = nowEpochMs()): Boolean {
        if (name.isBlank() || name.length > 200 || prompt.isBlank()) return false
        if (projectCwd != null && projects.none { it.cwd == projectCwd }) return false
        if (agentProfileId != null && (agentProfileId.isBlank() || agentProfileId.trim() != agentProfileId || boundSessionId != null)) return false
        if (retarget && (editing == null || projectCwd == null)) return false
        if (!retarget && editing?.boundSessionId != null && editing.agentProfileId != agentProfileId) return false
        if (model?.valid == false) return false
        if (dedicated && (editing != null && !retarget || boundSessionId != null)) return false
        if (boundSessionId != null && (editing != null && !retarget || projectCwd == null || boundSessionId.isBlank())) return false
        if (editing != null && editing.timing == null) return editing.scheduleKind == scheduleKind
        val timing = timing ?: return false
        return timing.at == null || timing.at > now || timing == editing?.timing
    }

    fun savedAgent(original: RemoteAutomationTask): String? =
        if (boundSessionId == null) agentProfileId else original.agentProfileId

    fun matchesTarget(task: RemoteAutomationTask, original: RemoteAutomationTask): Boolean {
        if (!retarget) return true
        val previous = original.updatedAt ?: return false
        val updated = task.updatedAt ?: return false
        val mode = if (dedicated || boundSessionId != null) "same-session" else "new-session"
        return updated > previous && task.projectCwd == projectCwd && task.boundSessionId == boundSessionId && task.targetMode == mode
    }

    fun updatePayload(original: RemoteAutomationTask, projects: List<RemoteProjectSummary>): JsonObject? {
        val revision = original.updatedAt ?: return null
        if (!isValid(projects, original)) return null
        return buildJsonObject {
            put("id", original.id)
            put("updatedAt", revision)
            put("name", name)
            put("prompt", prompt)
            if (original.agentProfileId != savedAgent(original)) put("agentProfileId", agentProfileId?.let(::JsonPrimitive) ?: JsonNull)
            if (original.model != model) put("model", model?.toJson() ?: JsonNull)
            if (retarget) {
                put("projectCwd", projectCwd)
                put("target", when {
                    boundSessionId != null -> "existing"
                    dedicated -> "dedicated"
                    else -> "fresh"
                })
            } else if (original.targetMode == "new-session") {
                val previous = original.projectCwd.takeUnless { dir -> projects.any { it.isConversation && it.cwd == dir } }
                if (previous != projectCwd) put("projectCwd", projectCwd?.let(::JsonPrimitive) ?: JsonNull)
            }
            if (original.timing != null && timing != original.timing) put("timing", timingJson())
        }
    }

    internal fun timingJson(): JsonObject = buildJsonObject {
        put("scheduleKind", scheduleKind)
        when (scheduleKind) {
            "custom" -> put("cron", cron)
            "once" -> if (at != null) put("at", at)
            "interval" -> put("everyMinutes", everyMinutes)
            "hourly" -> put("minute", minute)
            "daily", "weekly", "monthly" -> {
                put("hour", hour)
                put("minute", minute)
                if (scheduleKind == "weekly") {
                    put("weekdays", buildJsonArray { weekdays.forEach { add(JsonPrimitive(it)) } })
                } else if (scheduleKind == "monthly") {
                    put("monthDays", buildJsonArray { monthDays.forEach { add(JsonPrimitive(it)) } })
                    put("lastDay", lastDay)
                }
            }
        }
    }

    fun toJson(): JsonObject =
        buildJsonObject {
            timingJson().forEach { (key, value) -> put(key, value) }
            put("name", name)
            put("prompt", prompt)
            if (agentProfileId != null) put("agentProfileId", agentProfileId)
            if (model != null) put("model", model.toJson())
            if (!projectCwd.isNullOrBlank()) {
                put("projectCwd", projectCwd)
            }
            put("enabled", enabled)
        }
}

@Serializable
data class RemoteMemoryFile(
    val content: String = "",
    val exists: Boolean = false,
    val label: String? = null,
)

@Serializable
data class RemoteMemorySnapshot(
    val user: RemoteMemoryFile,
    val project: RemoteMemoryFile? = null,
)

/**
 * A file or folder the phone may look at, as `file.list` and `file.stat` describe it.
 * `path` is the desktop's canonical form and what the phone passes back; the phone never
 * builds paths itself (ADR-0139).
 */
data class RemoteFileEntry(
    val name: String,
    val path: String,
    val isDirectory: Boolean,
    val size: Long,
    /** Milliseconds since the epoch. */
    val modifiedAt: Double,
)

data class RemoteFileInfo(
    val name: String,
    val path: String,
    val isDirectory: Boolean,
    val size: Long,
    val modifiedAt: Double,
    /** Guessed from the extension; a chunk's type says what was actually sent (scaled images arrive as JPEG). */
    val mimeType: String,
    /** The home directory abbreviated to `~`, for showing where the file lives. */
    val displayPath: String,
)

/** One chunk of `file.read`. */
class RemoteFileChunk(val data: ByteArray, val offset: Long, val totalSize: Long, val modifiedAt: Double, val mimeType: String)

/**
 * A skill or scene the phone may reference by writing `@skill:<name>` / `@scene:<name>`
 * into a prompt, already filtered and ordered as the desktop composer's picker shows them
 * (ADR-0137).
 */
data class RemoteSkillOption(
    /** What the token carries; the agent looks the skill up by it. */
    val name: String,
    /** Display name; null when it equals [name]. */
    val alias: String?,
    val description: String,
    val kind: Kind,
    /** Where it was installed: `builtin`, `plugin`, `user`, `project`, `market`… */
    val source: String,
    /** False when installed but currently disabled on the desktop. */
    val enabled: Boolean = true,
) {
    enum class Kind(val wire: String) {
        Skill("skill"),
        Scene("scene"),
    }

    val id: String
        get() = "${kind.wire}:$name"

    val displayName: String
        get() = alias ?: name
}

/**
 * The pointer as the desktop shows it now (arrow, I-beam, hand…), for a phone that draws
 * the pointer itself where its finger put it. Sizes are in the desktop's points;
 * `screenWidth` is its display's, to scale the pointer with the picture.
 */
class RemoteScreenCursor(
    /** PNG. */
    val image: ByteArray,
    val width: Float,
    val height: Float,
    /** The point of the image that is the pointer's position, from its top-left. */
    val hotspotX: Float,
    val hotspotY: Float,
    val screenWidth: Float,
) {
    /**
     * How much to scale the desktop's pointer when its screen is shown `shownWidth` wide:
     * its height stays between [MIN_SHOWN_HEIGHT] and [MAX_SHOWN_HEIGHT] dp however small the
     * picture is or however far it is zoomed, readable and never in the way.
     */
    fun scale(shownWidth: Float): Float = (height * shownWidth / screenWidth).coerceIn(MIN_SHOWN_HEIGHT, MAX_SHOWN_HEIGHT) / height

    companion object {
        const val MIN_SHOWN_HEIGHT = 18f
        const val MAX_SHOWN_HEIGHT = 30f
    }
}

/** Why frames or taps might not reach the phone, from `screen.subscribe` and `screen.status`. */
enum class RemoteScreenState {
    Stopped,
    Streaming,

    /** macOS withholds Screen Recording: the phone explains it instead of showing black. */
    PermissionDenied,
    Unavailable,
}

enum class RemoteInputState {
    Ready,

    /** macOS withholds Accessibility: the picture shows, taps and keys do nothing. */
    PermissionDenied,
    Unsupported,
}

data class RemoteScreenStatus(val screen: RemoteScreenState, val input: RemoteInputState)

/** Sealed follow-up to a manual pairing approval; carries the long-lived credential. */
data class RemoteDevicePaired(
    val pairingId: String,
    val mobileSecret: String,
    val desktopName: String,
    val lanEndpoints: List<String>,
    val relayBaseUrl: String?,
)

object RemoteApi {
    /** Raw bytes per sealed upload frame, also the whole-file limit on older desktops. */
    const val MAX_UPLOAD_BYTES = 700 * 1024

    private fun readMaterials(value: JsonElement): List<VersionMaterial>? {
        val entries = value as? JsonArray ?: return null
        if (entries.size > 100) return null
        return entries.map { raw ->
            val part = raw as? JsonObject ?: return null
            val kind = when (part.string("kind")) {
                "file" -> TranscriptAttachmentKind.File
                "directory" -> TranscriptAttachmentKind.Directory
                "image" -> TranscriptAttachmentKind.Image
                "reference" -> TranscriptAttachmentKind.Reference
                else -> return null
            }
            val name = part.string("name")
            if (name == null) {
                if (kind != TranscriptAttachmentKind.Image || "name" in part) return null
            } else if (name.length !in 1..256 || '/' in name || '\\' in name) return null
            VersionMaterial(kind, name)
        }
    }

    fun versionPage(value: JsonElement?, previous: MessageVersions?): MessageVersionResult {
        val failed = MessageVersionResult.Failed
        val obj = value as? JsonObject ?: return failed
        if (obj.string("status") == "conflict") return MessageVersionResult.Conflict
        if (obj.string("status") != "ready") return failed
        val version = obj.text("version") ?: return failed
        if (previous != null && previous.version != version) return MessageVersionResult.Conflict
        val more = obj.bool("hasMore") ?: return failed
        val raw = obj["messages"] as? JsonArray ?: return failed
        if (more && raw.isEmpty()) return failed
        val items = previous?.messages.orEmpty().toMutableList()
        val seen = items.mapTo(mutableSetOf()) { it.id }
        for (entry in raw) {
            val row = entry as? JsonObject ?: return failed
            val id = row.text("entryId") ?: return failed
            val text = row.string("text") ?: return failed
            val canEdit = row.bool("canEdit") ?: return failed
            val index = (row["index"] as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull ?: return failed
            val count = (row["count"] as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull ?: return failed
            if (!seen.add(id) || index !in 0 until count) return failed
            val materials = row["materials"]?.let { readMaterials(it) ?: return failed }
            if (materials != null && materials.isEmpty() != canEdit) return failed
            items += MessageVersion(id, text, canEdit, index, count, materials)
        }
        return MessageVersionResult.Ready(MessageVersions(version, items, more))
    }

    fun readSessionSummary(value: JsonElement?): RemoteSessionSummary? {
        val obj = value as? JsonObject ?: return null
        val id = obj.text("id") ?: return null
        val projectCwd = obj.text("projectCwd") ?: return null
        return RemoteSessionSummary(
            id = id,
            projectCwd = projectCwd,
            projectName = obj.string("projectName") ?: projectCwd,
            title = obj.string("title").orEmpty(),
            preview = obj.string("preview"),
            updatedAt = obj.long("updatedAt") ?: 0,
            status = RemoteSessionStatus.parse(obj.string("status")),
            live = obj.bool("live") == true,
            pinnedAt = obj.long("pinnedAt"),
            canBindAutomation = obj.bool("canBindAutomation") == true,
            pendingPlanReview = obj.bool("pendingPlanReview") == true,
            spaceId = obj.text("spaceId") ?: MAIN_SPACE_ID,
            worktree = (obj["worktree"] as? JsonObject)?.let { RemoteSessionWorktree(it.text("branch"), it.bool("removed") == true) },
        )
    }

    fun hasMore(value: JsonElement?): Boolean = (value as? JsonObject)?.bool("hasMore") == true

    fun readSessionSummaries(value: JsonElement?): List<RemoteSessionSummary> =
        (value as? JsonObject).array("sessions").mapNotNull(::readSessionSummary)

    fun readSessionQueue(value: JsonElement?): RemoteSessionQueue? {
        val obj = value as? JsonObject ?: return null
        val paused = obj.bool("paused") ?: return null
        val entries = obj["entries"] as? JsonArray ?: return null
        val seen = mutableSetOf<String>()
        val items = entries.map { raw ->
            val entry = raw as? JsonObject ?: return null
            val id = entry.text("id") ?: return null
            if (!validQueueId(id) || !seen.add(id)) return null
            val behavior = when (entry.string("behavior")) {
                "steer" -> RemoteQueueEntry.Behavior.Steer
                "followUp" -> RemoteQueueEntry.Behavior.FollowUp
                else -> return null
            }
            val kind = when (entry.string("kind")) {
                "message" -> RemoteQueueEntry.Kind.Message
                "context_compaction" -> RemoteQueueEntry.Kind.Compaction
                else -> return null
            }
            RemoteQueueEntry(id, entry.string("displayText") ?: return null, behavior, kind)
        }
        return RemoteSessionQueue(paused, items, hasMore(value))
    }

    fun timeline(value: JsonElement?, query: String, previous: TimelinePage?): TimelinePage? {
        val obj = value as? JsonObject ?: return null
        val rows = obj["hits"] as? JsonArray ?: return null
        val more = obj.bool("hasMore") ?: return null
        if (rows.size > 40 || (more && rows.isEmpty())) return null
        val hits = previous?.hits.orEmpty().toMutableList()
        val seen = hits.mapTo(mutableSetOf()) { it.id }
        for (entry in rows) {
            val row = entry as? JsonObject ?: return null
            val id = row.string("id")?.takeIf { it.isNotEmpty() && seen.add(it) } ?: return null
            val kind = when (row.string("kind")) {
                "user" -> TimelineHit.Kind.User
                "assistant" -> TimelineHit.Kind.Assistant
                else -> return null
            }
            val snippet = row.string("snippet")?.takeIf { it.length in 1..364 } ?: return null
            hits += TimelineHit(id, kind, snippet, row.long("at"))
        }
        return TimelinePage(query, hits, more)
    }

    fun readSessionSearch(value: JsonElement?): RemoteSessionSearch? {
        val obj = value as? JsonObject ?: return null
        val results = obj["results"] as? JsonArray ?: return null
        val more = obj.bool("hasMore") ?: return null
        val hits = results.mapNotNull { raw ->
            val item = raw as? JsonObject ?: return@mapNotNull null
            val session = readSessionSummary(item["session"]) ?: return@mapNotNull null
            RemoteSessionHit(session, item.string("snippet") ?: return@mapNotNull null)
        }.distinctBy { it.session.id }
        return RemoteSessionSearch(hits.take(RemoteSessionSearch.LIMIT), more || hits.size > RemoteSessionSearch.LIMIT)
    }

    fun readQuestionRequest(value: JsonElement?): RemoteQuestionRequest? {
        val obj = value as? JsonObject ?: return null
        val requestId = obj.text("requestId") ?: return null
        val list = obj["questions"] as? JsonArray ?: return null
        val questions =
            list.mapNotNull { item ->
                val question = item as? JsonObject ?: return@mapNotNull null
                val text = question.text("question") ?: return@mapNotNull null
                val options =
                    question.array("options").mapNotNull { option ->
                        val entry = option as? JsonObject ?: return@mapNotNull null
                        val label = entry.text("label") ?: return@mapNotNull null
                        RemoteQuestionOption(label, entry.string("description").orEmpty())
                    }
                RemoteQuestionItem(
                    question = text,
                    header = question.string("header").orEmpty(),
                    options = options,
                    multiSelect = question.bool("multiSelect") == true,
                )
            }
        return RemoteQuestionRequest(requestId, questions)
    }

    fun readSessionState(value: JsonElement?): RemoteSessionState {
        val obj = value as? JsonObject ?: return RemoteSessionState(RemoteSessionStatus.Idle)
        val error =
            (obj["error"] as? JsonObject)?.let {
                RemoteSessionError(code = it.string("code") ?: "internal_error", message = it.string("message").orEmpty())
            }
        return RemoteSessionState(
            status = RemoteSessionStatus.parse(obj.string("status")),
            detail = obj.string("detail"),
            model = obj.string("model"),
            modelKey = obj.string("modelKey"),
            thinkingLevel = obj.string("thinkingLevel"),
            contextPercent = obj.double("contextPercent"),
            error = error,
            pendingQuestion = readQuestionRequest(obj["pendingQuestion"]),
            queue = readSessionQueue(obj["queue"]),
            pendingPlanReview = obj.bool("pendingPlanReview") == true,
        )
    }

    fun readToolMedia(value: JsonElement?): List<RemoteToolMedia> =
        (value as? JsonArray).orEmpty().mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val path = obj.text("path") ?: return@mapNotNull null
            val name = obj.text("name") ?: return@mapNotNull null
            val kind = obj.string("kind")?.takeIf { it == "image" || it == "video" } ?: "file"
            RemoteToolMedia(
                kind = kind,
                path = path,
                name = name,
                mimeType = obj.string("mimeType")?.takeIf(String::isNotBlank) ?: "application/octet-stream",
                title = obj.text("title"),
                width = obj.double("width"),
                height = obj.double("height"),
                durationSeconds = obj.double("durationSeconds"),
            )
        }

    fun readToolEvent(value: JsonElement?): RemoteToolEvent? {
        val obj = value as? JsonObject ?: return null
        return RemoteToolEvent(
            toolCallId = obj.text("toolCallId") ?: return null,
            toolName = obj.text("toolName") ?: return null,
            phase = RemoteToolPhase.parse(obj.string("phase")) ?: return null,
            args = obj.string("args"),
            result = obj.string("result"),
            label = obj.string("label"),
            durationMs = obj.double("durationMs"),
            media = readToolMedia(obj["media"]),
        )
    }

    fun readMessageEvent(value: JsonElement?, now: () -> Long): RemoteMessageEvent? {
        val obj = value as? JsonObject ?: return null
        return when (obj.string("kind")) {
            "user" -> RemoteMessageEvent.User(
                obj.string("text") ?: return null,
                obj.long("at") ?: now(),
                obj["materials"]?.let { readMaterials(it) ?: return null },
            )
            "assistant_delta" -> obj.string("text")?.let(RemoteMessageEvent::AssistantDelta)
            "thinking_delta" -> obj.string("text")?.let(RemoteMessageEvent::ThinkingDelta)
            "turn_end" -> RemoteMessageEvent.TurnEnd(obj.long("at") ?: now())
            else -> null
        }
    }

    fun readTranscriptEntries(value: JsonElement?): List<RemoteTranscriptEntry> =
        (value as? JsonObject).array("entries").mapNotNull { element ->
            val entry = element as? JsonObject ?: return@mapNotNull null
            val id = entry.text("id") ?: return@mapNotNull null
            when (entry.string("kind")) {
                "user" -> RemoteTranscriptEntry.User(
                    id,
                    entry.string("text").orEmpty(),
                    entry.long("at"),
                    entry["materials"]?.let { readMaterials(it) ?: return@mapNotNull null },
                )
                "assistant" ->
                    RemoteTranscriptEntry.Assistant(
                        id = id,
                        text = entry.string("text").orEmpty(),
                        thinking = entry.string("thinking"),
                        toolCalls =
                            entry.array("toolCalls").mapNotNull { element ->
                                val call = element as? JsonObject ?: return@mapNotNull null
                                RemoteToolCallSummary(
                                    toolCallId = call.text("toolCallId") ?: return@mapNotNull null,
                                    toolName = call.text("toolName") ?: return@mapNotNull null,
                                    args = call.string("args"),
                                    result = call.string("result"),
                                    isError = call.bool("isError") == true,
                                    durationMs = call.double("durationMs"),
                                    media = readToolMedia(call["media"]),
                                )
                            },
                        at = entry.long("at"),
                        error = entry.string("error"),
                    )
                "marker" -> RemoteTranscriptEntry.Marker(id, entry.string("text").orEmpty(), entry.long("at"))
                else -> null
            }
        }

    fun readDeviceStatus(value: JsonElement?): RemoteDeviceStatus? {
        val obj = value as? JsonObject ?: return null
        return RemoteDeviceStatus(
            deviceName = obj.text("deviceName") ?: return null,
            osLabel = obj.string("osLabel"),
            lanEndpoints = obj.array("lanEndpoints").mapNotNull { (it as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.content },
            relayEnabled = obj.bool("relayEnabled") == true,
            runningSessionCount = obj.double("runningSessionCount")?.toInt() ?: 0,
            desktopControl = obj.bool("desktopControl"),
            relayBaseUrl = normalizeRelayBaseUrl(obj.string("relayBaseUrl")),
            screen = obj.bool("screen") == true,
            fileRead = obj.bool("fileRead") == true,
            toolResult = obj.bool("toolResult") == true,
            pluginViews = obj.bool("pluginViews") == true,
            automations = obj.bool("automations") == true,
            memory = obj.bool("memory") == true,
            resources = obj.bool("resources") == true,
            activity = obj.bool("activity") == true,
            knowledge = obj.bool("knowledge") == true,
            teams = obj.bool("teams") == true,
            batchTasks = obj.bool("batchTasks") == true,
            workspaceAdmin = obj.bool("workspaceAdmin") == true,
            chunkedUploads = obj.bool("chunkedUploads") == true,
            sessionSearch = obj.bool("sessionSearch") == true,
            sessionTags = obj.bool("sessionTags") == true,
            advancedSearch = obj.bool("advancedSearch") == true,
            sessionQueue = obj.bool("sessionQueue") == true,
            fileWrite = obj.bool("fileWrite"),
            projectManagement = obj.bool("projectManagement"),
            fileReferences = obj.bool("fileReferences"),
            goalMode = obj.bool("goalMode"),
            knowledgeBatch = obj.bool("knowledgeBatch"),
            queueAttachments = obj.bool("queueAttachments"),
            automationAbort = obj.bool("automationAbort"),
            knowledgeRecords = obj.bool("knowledgeRecords"),
            knowledgeSettings = obj.bool("knowledgeSettings"),
            automationNotifications = obj.bool("automationNotifications"),
            desktopIntegrations = obj.bool("desktopIntegrations"),
            desktopSsh = obj.bool("desktopSsh"),
            sessionTerminal = obj.bool("sessionTerminal"),
            sessionDiagnostics = obj.bool("sessionDiagnostics"),
            messageDeletion = obj.bool("messageDeletion"),
            sessionTimeline = obj.bool("sessionTimeline"),
            sessionExport = obj.bool("sessionExport"),
            sessionExportHtml = obj.bool("sessionExportHtml"),
            automationBinding = obj.bool("automationBinding"),
            sessionAgents = obj.bool("sessionAgents"),
            automationModels = obj.bool("automationModels"),
            automationCalendar = obj.bool("automationCalendar"),
            automationAgents = obj.bool("automationAgents"),
            automationDedicated = obj.bool("automationDedicated"),
            automationLatest = obj.bool("automationLatest"),
            automationRetarget = obj.bool("automationRetarget"),
            automationEvents = obj.bool("automationEvents"),
            automationProjectHistory = obj.bool("automationProjectHistory"),
            automationCron = obj.bool("automationCron"),
            taskOutput = obj.bool("taskOutput"),
            fileManagement = obj.bool("fileManagement"),
            messageVersions = obj.bool("messageVersions"),
            queueEditing = obj.bool("queueEditing"),
            teamMembers = obj.bool("teamMembers"),
            teamManagement = obj.bool("teamManagement"),
            teamAttachments = obj.bool("teamAttachments"),
            batchCreate = obj.bool("batchCreate"),
            batchConfiguration = obj.bool("batchConfiguration"),
            automationManagement = obj.bool("automationManagement"),
            approvals = obj.bool("approvals"),
            approvalRevision = obj.long("approvalRevision"),
            pushRoute = obj.text("pushRoute")?.takeIf(RemotePush::validRoute),
            pushEnabled = obj.bool("pushEnabled") == true,
            gitDiff = obj.bool("gitDiff") == true,
        )
    }

    /** A state from a newer desktop reads as unavailable or unsupported. */
    private fun readFileEntry(value: JsonElement?): RemoteFileEntry? {
        val obj = value as? JsonObject ?: return null
        val name = obj.text("name") ?: return null
        val path = obj.string("path") ?: return null
        return RemoteFileEntry(name, path, obj.bool("isDirectory") == true, obj.double("size")?.toLong() ?: 0, obj.double("modifiedAt") ?: 0.0)
    }

    fun readFileEntries(value: JsonElement?): List<RemoteFileEntry> =
        ((value as? JsonObject)?.get("entries") as? JsonArray).orEmpty().mapNotNull(::readFileEntry)

    fun readFileInfo(value: JsonElement?): RemoteFileInfo? {
        val file = (value as? JsonObject)?.get("file") as? JsonObject ?: return null
        val entry = readFileEntry(file) ?: return null
        return RemoteFileInfo(
            name = entry.name,
            path = entry.path,
            isDirectory = entry.isDirectory,
            size = entry.size,
            modifiedAt = entry.modifiedAt,
            mimeType = file.string("mimeType") ?: "application/octet-stream",
            displayPath = file.string("displayPath") ?: entry.path,
        )
    }

    fun readFileChunk(value: JsonElement?): RemoteFileChunk? {
        val obj = value as? JsonObject ?: return null
        val data = obj.string("data")?.let { runCatching { java.util.Base64.getDecoder().decode(it) }.getOrNull() } ?: return null
        val offset = obj.double("offset")?.toLong() ?: return null
        val totalSize = obj.double("totalSize")?.toLong() ?: return null
        return RemoteFileChunk(data, offset, totalSize, obj.double("modifiedAt") ?: 0.0, obj.string("mimeType") ?: "application/octet-stream")
    }

    fun readSkillOptions(value: JsonElement?): List<RemoteSkillOption> =
        ((value as? JsonObject)?.get("skills") as? JsonArray).orEmpty().mapNotNull { entry ->
            val obj = entry as? JsonObject ?: return@mapNotNull null
            val name = obj.text("name") ?: return@mapNotNull null
            val kind = RemoteSkillOption.Kind.entries.firstOrNull { it.wire == obj.string("type") } ?: return@mapNotNull null
            RemoteSkillOption(
                name = name,
                alias = obj.text("alias")?.takeIf { it != name },
                description = obj.string("description").orEmpty(),
                kind = kind,
                source = obj.string("source").orEmpty(),
                enabled = (obj["enabled"] as? JsonPrimitive)?.takeUnless { it.isString }?.content?.toBooleanStrictOrNull() ?: true,
            )
        }

    fun readScreenCursor(value: JsonElement?): RemoteScreenCursor? {
        val obj = value as? JsonObject ?: return null
        val image = obj.string("image")?.let { runCatching { java.util.Base64.getDecoder().decode(it) }.getOrNull() } ?: return null
        val width = obj.double("width")?.toFloat()?.takeIf { it > 0f } ?: return null
        val height = obj.double("height")?.toFloat()?.takeIf { it > 0f } ?: return null
        val screenWidth = obj.double("screenWidth")?.toFloat()?.takeIf { it > 0f } ?: return null
        return RemoteScreenCursor(
            image = image,
            width = width,
            height = height,
            hotspotX = (obj.double("hotspotX")?.toFloat() ?: 0f).coerceIn(0f, width),
            hotspotY = (obj.double("hotspotY")?.toFloat() ?: 0f).coerceIn(0f, height),
            screenWidth = screenWidth,
        )
    }

    fun readScreenStatus(value: JsonElement?): RemoteScreenStatus? {
        val obj = value as? JsonObject ?: return null
        val screen = obj.string("screen") ?: return null
        val input = obj.string("input") ?: return null
        return RemoteScreenStatus(
            screen =
                when (screen) {
                    "stopped" -> RemoteScreenState.Stopped
                    "streaming" -> RemoteScreenState.Streaming
                    "permission_denied" -> RemoteScreenState.PermissionDenied
                    else -> RemoteScreenState.Unavailable
                },
            input =
                when (input) {
                    "ready" -> RemoteInputState.Ready
                    "permission_denied" -> RemoteInputState.PermissionDenied
                    else -> RemoteInputState.Unsupported
                },
        )
    }

    fun readDevicePaired(value: JsonElement?): RemoteDevicePaired? {
        val obj = value as? JsonObject ?: return null
        return RemoteDevicePaired(
            pairingId = obj.text("pairingId") ?: return null,
            mobileSecret = obj.text("mobileSecret") ?: return null,
            desktopName = obj.text("desktopName") ?: return null,
            lanEndpoints = obj.array("lanEndpoints").mapNotNull { (it as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.content },
            relayBaseUrl = obj.string("relayBaseUrl"),
        )
    }

    fun readProjectSummaries(value: JsonElement?): List<RemoteProjectSummary> =
        (value as? JsonObject).array("projects").mapNotNull { element ->
            val entry = element as? JsonObject ?: return@mapNotNull null
            val cwd = entry.text("cwd") ?: return@mapNotNull null
            RemoteProjectSummary(
                cwd = cwd,
                name = entry.string("name") ?: cwd,
                kind = if (entry.string("kind") == "conversation") "conversation" else "project",
                sessionCount = entry.double("sessionCount")?.toInt() ?: 0,
                spaceId = entry.text("spaceId") ?: MAIN_SPACE_ID,
            )
        }

    /** The custom workspaces of a `project.list` result; none from a desktop that has no workspaces. */
    fun readSpaces(value: JsonElement?): List<RemoteSpace> =
        (value as? JsonObject).array("spaces").mapNotNull { element ->
            val entry = element as? JsonObject ?: return@mapNotNull null
            val icon = entry["icon"] as? JsonObject ?: return@mapNotNull null
            val kind = icon.string("kind")?.takeIf { it == "solar" || it == "emoji" } ?: return@mapNotNull null
            RemoteSpace(
                id = entry.text("id") ?: return@mapNotNull null,
                name = entry.text("name") ?: return@mapNotNull null,
                icon = RemoteSpaceIcon(kind, icon.text("value") ?: return@mapNotNull null),
            )
        }

    fun readModelOptions(value: JsonElement?): List<RemoteModelOption> =
        (value as? JsonObject).array("models").mapNotNull { element ->
            val entry = element as? JsonObject ?: return@mapNotNull null
            val key = entry.text("key") ?: return@mapNotNull null
            RemoteModelOption(
                key = key,
                name = entry.text("name") ?: key,
                provider = entry.string("provider") ?: key.substringBefore('/'),
                thinkingLevels = entry.array("thinkingLevels").mapNotNull { (it as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.content?.takeIf(String::isNotEmpty) },
                defaultThinkingLevel = entry.string("defaultThinkingLevel"),
                supportsImage = entry.bool("supportsImage") == true,
            )
        }

    fun readAutomationTask(value: JsonElement?, expectingEnabled: Boolean? = null): RemoteAutomationTask? {
        val obj = value as? JsonObject ?: return null
        val id = obj.text("id") ?: return null
        val name = obj.text("name") ?: return null
        val agentId = obj["agentProfileId"]?.let { obj.text("agentProfileId")?.takeIf { id -> id == id.trim() } ?: return null }
        val enabled = obj.bool("enabled")
        if (expectingEnabled != null && enabled != expectingEnabled) return null
        return RemoteAutomationTask(
            agentProfileId = agentId,
            agentName = agentId?.let { obj.text("agentName") },
            model = obj["model"]?.let { RemoteAutomationModel.read(it) ?: return null },
            policy = obj["policy"]?.let { RemoteAutomationPolicy.read(it) ?: return null },
            createdAt = obj.double("createdAt")?.takeIf { it in 0.0..8_640_000_000_000_000.0 && it % 1.0 == 0.0 }?.toLong(),
            id = id,
            name = name,
            prompt = obj.string("prompt").orEmpty(),
            enabled = enabled == true,
            scheduleKind = obj.string("scheduleKind") ?: "custom",
            scheduleSummary = obj.string("scheduleSummary").orEmpty(),
            projectCwd = obj.string("projectCwd").orEmpty(),
            projectName = obj.string("projectName").orEmpty(),
            running = obj.bool("running") == true,
            runId = obj.string("runId")?.takeIf { obj.bool("running") == true && it.isNotBlank() },
            lastRunAt = obj.long("lastRunAt"),
            lastStatus = obj.string("lastStatus"),
            nextRunAt = obj.long("nextRunAt"),
            suspendedReason = obj.string("suspendedReason"),
            updatedAt = obj.long("updatedAt"),
            targetMode = obj.string("targetMode"),
            boundSessionId = obj.string("boundSessionId")?.trim()?.takeIf { it.isNotEmpty() && obj.string("targetMode") == "same-session" },
            timing = RemoteAutomationTiming.read(obj["timing"]),
        )
    }

    fun readAutomationTasks(value: JsonElement?): List<RemoteAutomationTask>? =
        ((value as? JsonObject)?.get("tasks") as? JsonArray)?.mapNotNull { readAutomationTask(it) }

    fun readAutomationHistory(value: JsonElement?, project: Boolean = false): RemoteAutomationHistory? {
        val obj = value as? JsonObject ?: return null
        val more = obj.bool("hasMore") ?: return null
        val records = obj["records"] as? JsonArray ?: return null
        if (more && records.isEmpty()) return null
        if (project && records.size > 20) return null
        val projectIds = mutableSetOf<String>()
        var previous = Long.MAX_VALUE
        return RemoteAutomationHistory(
            records.map { row ->
                val item = row as? JsonObject ?: return null
                val status = item.text("status") ?: return null
                val startedAt = item.long("startedAt") ?: return null
                val id = item.text("id") ?: return null
                val taskName = if (project) {
                    if (!projectIds.add(id) || startedAt > previous) return null
                    if (status !in listOf("running", "success", "failed", "aborted", "skipped", "missed")) return null
                    previous = startedAt
                    item.text("taskName")?.takeIf { it.isNotBlank() } ?: return null
                } else null
                val duration = item["durationMs"]?.let { value ->
                    val ms = (value as? JsonPrimitive)?.takeUnless { it.isString }?.longOrNull ?: return null
                    if (ms !in 0..9_007_199_254_740_991L) return null
                    ms
                }
                val until = item["missedUntil"]?.let { value ->
                    val ms = (value as? JsonPrimitive)?.takeUnless { it.isString }?.longOrNull ?: return null
                    if (status != "missed" || ms < startedAt || ms !in 1..8_640_000_000_000_000L) return null
                    ms
                }
                val notificationFailed = if ("notificationFailed" in item) {
                    if (status != "success" && status != "failed") return null
                    item.bool("notificationFailed") ?: return null
                } else false
                RemoteAutomationRun(
                    id = id,
                    taskName = taskName,
                    status = status,
                    startedAt = startedAt,
                    sessionId = item.text("sessionId"),
                    preview = item.text("preview"),
                    error = item.text("error"),
                    reason = item.text("reason"),
                    missedCount = item.long("missedCount")?.toInt(),
                    durationMs = duration,
                    missedUntil = until,
                    notificationFailed = notificationFailed,
                )
            },
            more,
        )
    }

    private fun readMemoryFile(value: JsonElement?): RemoteMemoryFile? {
        val obj = value as? JsonObject ?: return null
        return RemoteMemoryFile(
            content = obj.string("content").orEmpty(),
            exists = obj.bool("exists") == true,
            label = obj.string("label"),
        )
    }

    fun readMemorySnapshot(value: JsonElement?): RemoteMemorySnapshot? {
        val obj = value as? JsonObject ?: return null
        val user = readMemoryFile(obj["user"]) ?: return null
        val project = readMemoryFile(obj["project"])
        return RemoteMemorySnapshot(user = user, project = project)
    }

    fun readResourceItem(value: JsonElement?): RemoteResourceItem? {
        val obj = value as? JsonObject ?: return null
        val id = obj.text("id") ?: return null
        val sessionId = obj.text("sessionId") ?: return null
        val path = obj.text("path") ?: return null
        val name = obj.text("name") ?: return null
        return RemoteResourceItem(
            id = id,
            sessionId = sessionId,
            sessionTitle = obj.string("sessionTitle").orEmpty(),
            projectCwd = obj.string("projectCwd").orEmpty(),
            projectName = obj.string("projectName").orEmpty(),
            path = path,
            displayPath = obj.text("displayPath") ?: path,
            name = name,
            mimeType = obj.text("mimeType") ?: "application/octet-stream",
            category = obj.text("category") ?: "other",
            origin = obj.text("origin") ?: "tool_file",
            size = obj.double("size")?.toLong() ?: 0L,
            modifiedAt = obj.double("modifiedAt")?.toLong() ?: 0L,
        )
    }

    fun readResourceItems(value: JsonElement?): List<RemoteResourceItem> =
        (value as? JsonObject).array("items").mapNotNull(::readResourceItem)
}

private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

/** JS truthiness for strings: empty strings count as missing. */
private fun JsonObject.text(key: String): String? = string(key)?.takeIf(String::isNotEmpty)

private fun JsonObject.double(key: String): Double? = (this[key] as? JsonPrimitive)?.takeUnless { it.isString }?.doubleOrNull

private fun JsonObject.long(key: String): Long? = double(key)?.toLong()

private fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.takeUnless { it.isString }?.booleanOrNull

private fun JsonObject?.array(key: String): JsonArray = this?.get(key) as? JsonArray ?: JsonArray(emptyList())

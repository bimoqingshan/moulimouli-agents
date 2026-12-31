package org.astravia.android.domain.remote

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class ToolCardStatus {
    @SerialName("generating") Generating,
    @SerialName("running") Running,
    @SerialName("done") Done,
    @SerialName("failed") Failed,
}

@Serializable
data class ToolCard(
    val toolCallId: String,
    val toolName: String,
    val status: ToolCardStatus,
    val args: String? = null,
    val result: String? = null,
    val label: String? = null,
    val durationMs: Double? = null,
    val media: List<RemoteToolMedia> = emptyList(),
)

@Serializable
data class AssistantTurn(
    val id: String,
    val text: String,
    val thinking: String,
    val tools: List<ToolCard>,
    val streaming: Boolean,
    val at: Long?,
    val error: String? = null,
)

/** The first two wire names also occur in transcripts cached before desktop materials. */
@Serializable
enum class TranscriptAttachmentKind {
    @SerialName("image") Image,
    @SerialName("file") File,
    @SerialName("directory") Directory,
    @SerialName("reference") Reference,
}

@Serializable
data class TranscriptAttachment(val kind: TranscriptAttachmentKind, val name: String) {
    constructor(kind: AttachmentKind, name: String) : this(
        when (kind) {
            AttachmentKind.Image -> TranscriptAttachmentKind.Image
            AttachmentKind.File -> TranscriptAttachmentKind.File
        },
        name,
    )
}

private fun List<VersionMaterial>.attachments() = map { TranscriptAttachment(it.kind, it.name.orEmpty()) }

@Serializable
sealed interface TranscriptItem {
    val id: String
    val at: Long?

    @Serializable
    @SerialName("user")
    data class User(
        override val id: String,
        val text: String,
        override val at: Long?,
        val attachments: List<TranscriptAttachment> = emptyList(),
    ) : TranscriptItem

    @Serializable
    @SerialName("assistant")
    data class Assistant(val turn: AssistantTurn) : TranscriptItem {
        override val id: String
            get() = turn.id
        override val at: Long?
            get() = turn.at
    }

    @Serializable
    @SerialName("marker")
    data class Marker(override val id: String, val text: String, override val at: Long?) : TranscriptItem
}

data class TranscriptState(
    val items: List<TranscriptItem>,
    val sessionState: RemoteSessionState,
    val pendingQuestion: RemoteQuestionRequest?,
    /** Set after `session.resync`; the owner must refetch history before trusting `items`. */
    val stale: Boolean,
    val loaded: Boolean,
    /** Only a desktop-supplied entry ID can be used as a history cursor. */
    val olderBefore: String? = null,
    val loadingOlder: Boolean = false,
    /** A search result need not belong to the loaded list pages. */
    val openedSession: RemoteSessionSummary? = null,
    val queueRevision: Long = 0,
    val goalSnapshot: GoalSnapshot? = null,
    val goalRevision: Long = 0,
) {
    companion object {
        val Empty =
            TranscriptState(
                items = emptyList(),
                sessionState = RemoteSessionState(RemoteSessionStatus.Idle),
                pendingQuestion = null,
                stale = false,
                loaded = false,
            )
    }
}

sealed interface TranscriptAction {
    data class History(
        val entries: List<RemoteTranscriptEntry>,
        val state: RemoteSessionState,
        val hasMore: Boolean = false,
        val summary: RemoteSessionSummary? = null,
    ) : TranscriptAction

    data class Queue(val queue: RemoteSessionQueue) : TranscriptAction

    data class Older(val before: String, val entries: List<RemoteTranscriptEntry>, val hasMore: Boolean) : TranscriptAction

    data class Message(val event: RemoteMessageEvent) : TranscriptAction

    data class Tool(val event: RemoteToolEvent) : TranscriptAction

    data class State(val state: RemoteSessionState) : TranscriptAction

    data class Question(val request: RemoteQuestionRequest) : TranscriptAction

    data class QuestionResolved(val requestId: String) : TranscriptAction

    data class LocalUser(
        val text: String,
        val at: Long,
        val attachments: List<TranscriptAttachment> = emptyList(),
    ) : TranscriptAction

    /**
     * Takes back the [LocalUser] bubble sent at `at` whose prompt never reached the
     * desktop, and puts the session back in the state it had before.
     */
    data class WithdrawLocalUser(val text: String, val at: Long, val state: RemoteSessionState) : TranscriptAction

    data object Resync : TranscriptAction
}

/**
 * Pure reducer: history snapshot plus live events → chat view model (port of the
 * iOS `Transcript.swift`). The clock and the local-id counter are the only state,
 * so tests inject a fixed clock.
 */
class TranscriptReducer(private val now: () -> Long) {
    private var localCounter = 0

    private fun nextLocalId(prefix: String): String {
        localCounter += 1
        return "$prefix-${now().toString(36)}-$localCounter"
    }

    fun reduce(state: TranscriptState, action: TranscriptAction): TranscriptState =
        when (action) {
            is TranscriptAction.History -> {
                val window = action.entries.distinctBy { it.id }
                val first = window.firstOrNull()?.id
                // Preserve already paged history only when both snapshots share a boundary.
                val overlap = if (action.hasMore && !state.stale) state.items.indexOfFirst { it.id == first } else -1
                val prefix = if (overlap > 0) state.items.take(overlap) else emptyList()
                val items = (prefix + historyItems(window, state.items.drop(prefix.size))).toMutableList()
                // A snapshot taken mid-turn ends in the partial reply; later deltas must
                // continue that bubble instead of opening a second one below it.
                val last = items.lastOrNull()
                if (action.state.status.isActive && last is TranscriptItem.Assistant) {
                    items[items.lastIndex] = TranscriptItem.Assistant(last.turn.copy(streaming = true))
                }
                TranscriptState(
                    items = items,
                    sessionState = action.state.copy(queue = action.state.queue ?: state.sessionState.queue),
                    openedSession = action.summary ?: state.openedSession,
                    goalSnapshot = state.goalSnapshot,
                    goalRevision = state.goalRevision,
                    queueRevision = if (action.state.queue != null) state.queueRevision + 1 else state.queueRevision,
                    pendingQuestion = action.state.pendingQuestion,
                    stale = false,
                    loaded = true,
                    olderBefore = if (prefix.isNotEmpty()) state.olderBefore else first.takeIf { action.hasMore },
                )
            }
            is TranscriptAction.Older -> {
                if (state.stale || state.olderBefore != action.before) {
                    state
                } else {
                    // A live delta, question or approval can arrive while the page is in flight.
                    // Never replace that state with the older response's snapshot.
                    val seen = state.items.mapTo(HashSet()) { it.id }
                    val older = action.entries.filter { seen.add(it.id) }.map { fromHistoryEntry(it) }
                    state.copy(
                        items = older + state.items,
                        olderBefore = older.firstOrNull()?.id?.takeIf { action.hasMore },
                        loadingOlder = false,
                    )
                }
            }
            is TranscriptAction.LocalUser ->
                state.copy(items = state.items + TranscriptItem.User(nextLocalId("local-user"), action.text, action.at, action.attachments))
            is TranscriptAction.WithdrawLocalUser -> {
                val index =
                    state.items.indexOfLast { it is TranscriptItem.User && it.id.startsWith("local-user") && it.text == action.text && it.at == action.at }
                if (index < 0) state else state.copy(
                    items = state.items.toMutableList().also { it.removeAt(index) },
                    sessionState = action.state.copy(queue = state.sessionState.queue),
                )
            }
            is TranscriptAction.Message -> applyMessage(state, action.event)
            is TranscriptAction.Tool -> applyTool(state, action.event)
            is TranscriptAction.State -> applyState(state, action.state)
            is TranscriptAction.Queue -> state.copy(
                sessionState = state.sessionState.copy(queue = action.queue),
                queueRevision = state.queueRevision + 1,
            )
            is TranscriptAction.Question ->
                state.copy(
                    pendingQuestion = action.request,
                    sessionState = state.sessionState.copy(status = RemoteSessionStatus.WaitingInput, pendingQuestion = action.request),
                )
            is TranscriptAction.QuestionResolved ->
                if (state.pendingQuestion?.requestId != action.requestId) {
                    state
                } else {
                    state.copy(
                        pendingQuestion = null,
                        sessionState = state.sessionState.copy(status = RemoteSessionStatus.Running, pendingQuestion = null),
                    )
                }
            TranscriptAction.Resync -> TranscriptState.Empty.copy(
                sessionState = state.sessionState,
                openedSession = state.openedSession,
                queueRevision = state.queueRevision + 1,
                goalRevision = state.goalRevision + 1,
                stale = true,
            )
        }

    private fun applyState(state: TranscriptState, incoming: RemoteSessionState): TranscriptState {
        val finished = !incoming.status.isActive
        // Only an answer or the end of the turn retires a question: the turn keeps
        // reporting "running" (usage, retries) while it waits, and older desktops
        // send that without the question.
        val question = incoming.pendingQuestion ?: if (finished) null else state.pendingQuestion
        // Most state events (completed, error, usage) leave the model out; keep what is known.
        var sessionState =
            incoming.copy(
                model = incoming.model ?: state.sessionState.model,
                modelKey = incoming.modelKey ?: state.sessionState.modelKey,
                thinkingLevel = incoming.thinkingLevel ?: state.sessionState.thinkingLevel,
                contextPercent = incoming.contextPercent ?: state.sessionState.contextPercent,
                queue = incoming.queue ?: state.sessionState.queue,
            )
        if (question != null) {
            sessionState = sessionState.copy(status = RemoteSessionStatus.WaitingInput, pendingQuestion = question)
        }
        var items = state.items
        if (finished) {
            val streaming = (state.items.lastOrNull() as? TranscriptItem.Assistant)?.turn?.streaming == true
            items = finalizeStreaming(state.items, incoming)
            // The turn failed before it wrote anything: the error is all there is to show.
            val message = incoming.error?.message
            if (!streaming && incoming.status == RemoteSessionStatus.Error && !message.isNullOrEmpty()) {
                items = items + TranscriptItem.Assistant(AssistantTurn(nextLocalId("error"), "", "", emptyList(), false, now(), message))
            }
        }
        return state.copy(
            items = items,
            sessionState = sessionState,
            pendingQuestion = question,
            queueRevision = if (incoming.queue != null) state.queueRevision + 1 else state.queueRevision,
        )
    }

    private fun historyItems(entries: List<RemoteTranscriptEntry>, previous: List<TranscriptItem>): List<TranscriptItem> {
        // A stable ID takes precedence over a text match. Live echoes have temporary
        // IDs, so consume those in order even when the desktop explicitly clears a row.
        val known = previous.filterIsInstance<TranscriptItem.User>().associateBy { it.id }
        val ids = entries.mapTo(hashSetOf()) { it.id }
        val pending = mutableMapOf<String, ArrayDeque<TranscriptItem.User>>()
        for (user in known.values) {
            if (user.id !in ids) pending.getOrPut(user.text) { ArrayDeque() }.addLast(user)
        }
        return entries.map { entry ->
            if (entry !is RemoteTranscriptEntry.User) return@map fromHistoryEntry(entry)
            val match = known[entry.id] ?: pending[entry.text]?.removeFirstOrNull()
            val fallback = match?.takeIf { it.text == entry.text }?.attachments.orEmpty()
            fromHistoryEntry(entry, fallback)
        }
    }

    private fun fromHistoryEntry(
        entry: RemoteTranscriptEntry,
        fallback: List<TranscriptAttachment> = emptyList(),
    ): TranscriptItem =
        when (entry) {
            is RemoteTranscriptEntry.User ->
                TranscriptItem.User(entry.id, entry.text, entry.at, entry.materials?.attachments() ?: fallback)
            is RemoteTranscriptEntry.Assistant ->
                TranscriptItem.Assistant(
                    AssistantTurn(
                        id = entry.id,
                        text = entry.text,
                        thinking = entry.thinking.orEmpty(),
                        tools =
                            entry.toolCalls.map { call ->
                                ToolCard(
                                    toolCallId = call.toolCallId,
                                    toolName = call.toolName,
                                    status = if (call.isError) ToolCardStatus.Failed else ToolCardStatus.Done,
                                    args = call.args,
                                    result = call.result,
                                    durationMs = call.durationMs,
                                    media = call.media,
                                )
                            },
                        streaming = false,
                        at = entry.at,
                        error = entry.error,
                    ),
                )
            is RemoteTranscriptEntry.Marker -> TranscriptItem.Marker(entry.id, entry.text, entry.at)
        }

    private fun applyMessage(state: TranscriptState, event: RemoteMessageEvent): TranscriptState =
        when (event) {
            is RemoteMessageEvent.User -> {
                val (items, local) = dropMatchingLocalUser(state.items, event.text)
                val attachments = event.materials?.attachments() ?: local
                state.copy(items = items + TranscriptItem.User(nextLocalId("user"), event.text, event.at, attachments))
            }
            is RemoteMessageEvent.AssistantDelta -> updateStreaming(state) { it.copy(text = it.text + event.text) }
            is RemoteMessageEvent.ThinkingDelta -> updateStreaming(state) { it.copy(thinking = it.thinking + event.text) }
            is RemoteMessageEvent.TurnEnd -> state.copy(items = finalizeStreaming(state.items, state.sessionState))
        }

    private fun applyTool(state: TranscriptState, event: RemoteToolEvent): TranscriptState =
        updateStreaming(state) { turn ->
            val index = turn.tools.indexOfFirst { it.toolCallId == event.toolCallId }
            val existing = turn.tools.getOrNull(index)
            val merged =
                ToolCard(
                    toolCallId = event.toolCallId,
                    toolName = event.toolName,
                    status = statusForPhase(event.phase, existing?.status),
                    args = event.args ?: existing?.args,
                    result = event.result ?: existing?.result,
                    label = event.label ?: existing?.label,
                    durationMs = event.durationMs ?: existing?.durationMs,
                    media = event.media.ifEmpty { existing?.media.orEmpty() },
                )
            turn.copy(tools = if (index >= 0) turn.tools.toMutableList().also { it[index] = merged } else turn.tools + merged)
        }

    private fun statusForPhase(phase: RemoteToolPhase, previous: ToolCardStatus?): ToolCardStatus =
        when (phase) {
            RemoteToolPhase.Generating -> previous ?: ToolCardStatus.Generating
            RemoteToolPhase.Started, RemoteToolPhase.Updated, RemoteToolPhase.Phase ->
                if (previous == ToolCardStatus.Done || previous == ToolCardStatus.Failed) previous else ToolCardStatus.Running
            RemoteToolPhase.Completed -> ToolCardStatus.Done
            RemoteToolPhase.Failed -> ToolCardStatus.Failed
        }

    private fun updateStreaming(state: TranscriptState, patch: (AssistantTurn) -> AssistantTurn): TranscriptState {
        val last = state.items.lastOrNull()
        if (last is TranscriptItem.Assistant && last.turn.streaming) {
            return state.copy(items = state.items.dropLast(1) + TranscriptItem.Assistant(patch(last.turn)))
        }
        val fresh = AssistantTurn(nextLocalId("assistant"), "", "", emptyList(), true, now(), null)
        return state.copy(items = state.items + TranscriptItem.Assistant(patch(fresh)))
    }

    private fun finalizeStreaming(items: List<TranscriptItem>, sessionState: RemoteSessionState): List<TranscriptItem> {
        val last = items.lastOrNull() as? TranscriptItem.Assistant ?: return items
        if (!last.turn.streaming) return items
        val failed = sessionState.status == RemoteSessionStatus.Error
        val turn =
            last.turn.copy(
                streaming = false,
                tools =
                    last.turn.tools.map { tool ->
                        if (tool.status == ToolCardStatus.Running || tool.status == ToolCardStatus.Generating) {
                            tool.copy(status = if (failed) ToolCardStatus.Failed else ToolCardStatus.Done)
                        } else {
                            tool
                        }
                    },
                error = if (failed && sessionState.error?.message != null) sessionState.error.message else last.turn.error,
            )
        val output = items.dropLast(1)
        if (turn.text.isEmpty() && turn.thinking.isEmpty() && turn.tools.isEmpty() && turn.error == null) return output
        return output + TranscriptItem.Assistant(turn)
    }

    private fun dropMatchingLocalUser(items: List<TranscriptItem>, text: String): Pair<List<TranscriptItem>, List<TranscriptAttachment>> {
        for (index in items.indices.reversed()) {
            when (val item = items[index]) {
                is TranscriptItem.Assistant -> continue
                is TranscriptItem.User ->
                    return if (item.id.startsWith("local-user") && item.text == text) {
                        items.toMutableList().also { it.removeAt(index) } to item.attachments
                    } else {
                        items to emptyList()
                    }
                is TranscriptItem.Marker -> return items to emptyList()
            }
        }
        return items to emptyList()
    }
}

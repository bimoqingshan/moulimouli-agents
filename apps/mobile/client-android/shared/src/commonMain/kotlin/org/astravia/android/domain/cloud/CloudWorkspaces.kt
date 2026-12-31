package org.astravia.android.domain.cloud

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import org.astravia.android.domain.work.PromptDraft

const val CLOUD_CHAT_PAGE_SIZE = 50

@Serializable
data class CloudWorkspace(
    val id: String,
    val name: String,
    val instructions: String,
    val revision: Int,
    @SerialName("created_at") val createdAt: Long,
    @SerialName("updated_at") val updatedAt: Long,
)

data class CloudConversationPage(
    val conversations: List<CloudConversationSummary>,
    /** Omitted by older servers. An empty list still allows creating a workspace. */
    val workspaces: List<CloudWorkspace>?,
    val workspaceFiles: Boolean = false,
    val workspaceGit: Boolean = false,
    val workspaceRun: Boolean = false,
    val workspaceSchedules: Boolean = false,
    val workspaceSchedulePush: Boolean = false,
    val scheduleEnabled: Boolean = false,
    val scheduleUnread: Map<String, Int> = emptyMap(),
)

sealed interface CloudWorkspaceChange {
    data class Save(
        val original: CloudWorkspace?,
        val name: String = original?.name.orEmpty(),
        val instructions: String = original?.instructions.orEmpty(),
    ) : CloudWorkspaceChange {
        val validName get() = name.trim().let { it.codePointCount(0, it.length) in 1..80 && it.none(Char::isISOControl) }
        val instructionLength get() = instructions.trim().let { it.codePointCount(0, it.length) }
        val validInstructions get() = instructionLength <= 8000 && '\u0000' !in instructions
        val valid get() = validName && validInstructions
    }
    data class Delete(val workspace: CloudWorkspace) : CloudWorkspaceChange
    data class Move(val chat: CloudConversationSummary, val workspaceId: String) : CloudWorkspaceChange
}

enum class CloudWorkspaceResult { Applied, Conflict, Missing, Busy, HasSchedules, Failed }

/** A filtered page may not contain the open chat, even when it belongs to the filter. */
internal fun CloudState.withChat(row: CloudConversationSummary, insert: Boolean): CloudState {
    val visible = workspaceFilterId.isEmpty() || row.workspaceId == workspaceFilterId
    val rows = if (!visible) conversations.filterNot { it.id == row.id }
        else if (insert || conversations.any { it.id == row.id }) {
            (listOf(row) + conversations.filterNot { it.id == row.id })
                .sortedWith(compareByDescending<CloudConversationSummary> { it.pinned }.thenByDescending { it.updatedAt })
        } else conversations
    return copy(conversations = rows, activeDetails = if (activeConversationId == row.id) row else activeDetails)
}

/** Workspace drafts never become the ungrouped persisted draft. Attachments stay in memory. */
internal class CloudWorkspaceDrafts {
    private data class Saved(val draft: PromptDraft, val files: Map<String, CloudAttachment>)
    private val drafts = mutableMapOf<String, Saved>()

    fun switching(from: CloudState, to: CloudState): CloudState {
        if (from.activeWorkspaceId == to.activeWorkspaceId) return to
        if (from.draftText.isEmpty() && from.draftAttachments.isEmpty()) drafts.remove(from.activeWorkspaceId)
        else drafts[from.activeWorkspaceId] = Saved(PromptDraft(from.draftText, from.draftAttachments), from.workspaceAttachments)
        val draft = drafts.remove(to.activeWorkspaceId)
        return to.copy(
            draftText = draft?.draft?.text.orEmpty(), draftAttachments = draft?.draft?.attachments.orEmpty(),
            workspaceAttachments = draft?.files.orEmpty(),
        )
    }

    fun forget(workspaceId: String) { drafts.remove(workspaceId) }
    fun clear() { drafts.clear() }
}

@Serializable
internal data class CloudChatCache(val server: String, val userId: Int, val rows: List<CloudConversationSummary>)


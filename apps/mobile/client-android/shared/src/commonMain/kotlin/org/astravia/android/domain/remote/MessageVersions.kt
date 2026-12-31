package org.astravia.android.domain.remote

import org.astravia.android.domain.work.PromptAttachment
import org.astravia.android.domain.work.PromptDraft
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

data class VersionMaterial(val kind: TranscriptAttachmentKind, val name: String?)

data class MessageVersion(
    val id: String, val text: String, val canEdit: Boolean, val index: Int, val count: Int,
    // Older desktops omit the field. An explicit empty list allows adding the first attachment.
    private val materialOptions: List<VersionMaterial>? = null,
) {
    val materials: List<VersionMaterial> get() = materialOptions.orEmpty()
    val canEditMaterials: Boolean get() = materialOptions != null
    val canRevise: Boolean get() = canEdit || canEditMaterials
}

data class MessageVersions(val version: String, val messages: List<MessageVersion>, val hasMore: Boolean) {
    fun cursor(): JsonObject? {
        if (!hasMore) return null
        val last = messages.lastOrNull() ?: return null
        return buildJsonObject {
            put("before", last.id)
            put("version", version)
        }
    }
}

sealed interface MessageVersionAction {
    data class Edit(val text: String) : MessageVersionAction
    data class Revise(val text: String, val keep: Set<Int>, val adding: List<PromptAttachment>) : MessageVersionAction
    data object Previous : MessageVersionAction
    data object Next : MessageVersionAction
    data object Fork : MessageVersionAction
    data object Delete : MessageVersionAction

    fun request(item: MessageVersion, page: MessageVersions): JsonObject? {
        if (item !in page.messages) return null
        val action = when (this) {
            is Edit -> if (item.canEdit && text.isNotBlank() && text.length <= 100_000) "edit" else return null
            is Revise -> {
                if (!item.canEditMaterials || (item.materials.isEmpty() && adding.isEmpty()) ||
                    keep.any { it !in item.materials.indices } || adding.size > PromptDraft.MAX_ATTACHMENTS ||
                    text.length > 100_000 || (text.isBlank() && keep.isEmpty() && adding.isEmpty())
                ) return null
                "editWithMaterials"
            }
            Previous -> if (item.index > 0) "previous" else return null
            Next -> if (item.index + 1 < item.count) "next" else return null
            Fork -> "fork"
            Delete -> if (item.canEdit) "delete" else return null
        }
        return buildJsonObject {
            put("entryId", item.id)
            put("version", page.version)
            put("action", action)
            if (this@MessageVersionAction is Edit) put("text", text)
            if (this@MessageVersionAction is Revise) {
                put("text", text)
                put("keep", JsonArray(keep.sorted().map(::JsonPrimitive)))
            }
        }
    }
}

sealed interface MessageVersionResult {
    data class Ready(val page: MessageVersions) : MessageVersionResult
    data class Forked(val session: RemoteSessionSummary) : MessageVersionResult
    data object Changed : MessageVersionResult
    data object Busy : MessageVersionResult
    data object Conflict : MessageVersionResult
    data object Failed : MessageVersionResult
}

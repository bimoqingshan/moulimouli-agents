package org.astravia.android.domain.remote

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

data class MessageVersion(val id: String, val text: String, val canEdit: Boolean, val index: Int, val count: Int)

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
    data object Previous : MessageVersionAction
    data object Next : MessageVersionAction
    data object Fork : MessageVersionAction
    data object Delete : MessageVersionAction

    fun request(item: MessageVersion, page: MessageVersions): JsonObject? {
        if (item !in page.messages) return null
        val action = when (this) {
            is Edit -> if (item.canEdit && text.isNotBlank() && text.length <= 100_000) "edit" else return null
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

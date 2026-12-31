package org.astravia.android.domain.remote

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

data class TimelineHit(val id: String, val kind: Kind, val snippet: String, val at: Long? = null) {
    enum class Kind { User, Assistant }

    fun matches(item: TranscriptItem): Boolean = item.id == id && when (item) {
        is TranscriptItem.User -> kind == Kind.User
        is TranscriptItem.Assistant -> kind == Kind.Assistant && item.turn.text.isNotBlank()
        is TranscriptItem.Marker -> false
    }
}

data class TimelinePage(val query: String, val hits: List<TimelineHit>, val hasMore: Boolean)

data class RemoteSessionHit(val session: RemoteSessionSummary, val snippet: String)

data class RemoteSessionSearch(val results: List<RemoteSessionHit>, val hasMore: Boolean) {
    companion object {
        const val LIMIT = 50
        const val QUERY_LIMIT = 200

        fun request(text: String, filters: SearchFilters = SearchFilters(), before: String? = null): JsonObject? {
            val query = text.trim()
            if ((query.isEmpty() && !filters.active) || query.length > QUERY_LIMIT || !filters.valid) return null
            return buildJsonObject {
                put("query", query)
                put("limit", LIMIT)
                filters.sourceKind?.let { put("sourceKind", it) }
                filters.projectCwd?.let { put("projectCwd", it) }
                filters.modifiedFrom?.let { put("modifiedFrom", it) }
                filters.modifiedBefore?.let { put("modifiedBefore", it) }
                filters.tagId?.let { put("tagId", it) }
                before?.let { put("before", it) }
            }
        }
    }
}

@Serializable
data class RemoteQueueEntry(val id: String, val displayText: String, val behavior: Behavior, val kind: Kind) {
    @Serializable
    enum class Behavior {
        @SerialName("followUp") FollowUp,
        @SerialName("steer") Steer,
    }

    @Serializable
    enum class Kind {
        @SerialName("message") Message,
        @SerialName("context_compaction") Compaction,
    }

    val steering: Boolean get() = behavior == Behavior.Steer
    val compaction: Boolean get() = kind == Kind.Compaction
}

@Serializable
data class RemoteSessionQueue(
    val paused: Boolean,
    val entries: List<RemoteQueueEntry>,
    val hasMore: Boolean = false,
) {
    val visible: Boolean get() = paused || entries.isNotEmpty() || hasMore

    fun canGuide(item: RemoteQueueEntry): Boolean = !paused && !item.steering && !item.compaction

    fun canSwap(first: String, second: String): Boolean {
        val i = entries.indexOfFirst { it.id == first }
        if (i < 0 || entries.getOrNull(i + 1)?.id != second) return false
        return !entries[i].steering && !entries[i].compaction && !entries[i + 1].steering && !entries[i + 1].compaction
    }
}

/** String.length counts UTF-16 code units, matching the desktop wire limit. */
internal fun validQueueId(id: String): Boolean = id.isNotBlank() && id.length <= 256

enum class QueueRecall { Restored, Occupied, DesktopOnly, Uncertain, Failed }

enum class QueueAction(private val wire: String) {
    List("list"),
    Remove("remove"),
    Guide("guide"),
    Resume("resume"),
    ;

    fun request(queue: RemoteSessionQueue?, itemId: String? = null): JsonObject? {
        when (this) {
            List -> if (itemId != null) return null
            Resume -> if (itemId != null || queue?.paused != true) return null
            Remove, Guide -> {
                if (queue == null || itemId == null || !validQueueId(itemId)) return null
                val entry = queue.entries.firstOrNull { it.id == itemId } ?: return null
                if (this == Guide && !queue.canGuide(entry)) return null
            }
        }
        return buildJsonObject {
            put("action", wire)
            if (itemId != null) put("itemId", itemId)
        }
    }
}

package org.astravia.android.domain.work

import kotlinx.serialization.json.JsonElement
import org.astravia.android.domain.remote.RemoteApi
import org.astravia.android.domain.remote.RemoteSessionSummary

internal data class SessionWindow(val rows: List<RemoteSessionSummary>, val hasMore: Boolean)

/** Pull-to-refresh replaces the loaded range in one pass. A stale response aborts the whole read. */
internal suspend fun readSessionWindow(
    minimumCount: Int,
    request: suspend (before: String?) -> JsonElement?,
): SessionWindow? {
    val rows = mutableListOf<RemoteSessionSummary>()
    val seen = mutableSetOf<String>()
    var before: String? = null
    do {
        val result = request(before) ?: return null
        val page = RemoteApi.readSessionSummaries(result)
        val next = page.lastOrNull()?.id
        val advances = next != null && next !in seen
        rows += page.filter { seen.add(it.id) }
        if (!advances || !RemoteApi.hasMore(result)) return SessionWindow(rows, false)
        before = next
    } while (rows.size < minimumCount)
    return SessionWindow(rows, true)
}

/** Desktop events replace the visible head. Keep the older suffix, including rows displaced by a new pin. */
internal fun MirrorState.withSessionHead(
    rows: List<RemoteSessionSummary>,
    hasMore: Boolean,
    preserveOlder: Boolean = true,
): MirrorState {
    val head = rows.distinctBy { it.id }
    val boundary = head.lastOrNull()?.id
    if (!preserveOlder) return copy(sessions = head, sessionsLoaded = true, nextSessionsBefore = boundary.takeIf { hasMore })
    val overlap = if (hasMore && boundary != null) sessions.indexOfFirst { it.id == boundary } else -1
    val tail = when {
        !hasMore -> emptyList()
        overlap >= 0 -> sessions.drop(overlap + 1)
        // A completely new head may have skipped a page. Keep older rows visible until the gap is filled.
        else -> sessions
    }
    val combined = (head + tail).distinctBy { it.id }
    val cursor = when {
        !hasMore -> null
        overlap < 0 || sessions.size < head.size || combined.size == head.size -> boundary
        // An earlier refresh might have left a gap before the cached suffix.
        nextSessionsBefore == null -> null
        combined.drop(head.size).any { it.id == nextSessionsBefore } -> nextSessionsBefore
        else -> boundary
    }
    return copy(sessions = combined, sessionsLoaded = true, nextSessionsBefore = cursor)
}

internal fun MirrorState.withSessionTail(rows: List<RemoteSessionSummary>, hasMore: Boolean): MirrorState {
    val cursor = nextSessionsBefore ?: return this
    val index = sessions.indexOfFirst { it.id == cursor }
    if (index < 0) return this
    val head = sessions.take(index + 1)
    val seen = head.mapTo(HashSet()) { it.id }
    val older = rows.filter { seen.add(it.id) }
    if (older.isEmpty()) return copy(nextSessionsBefore = null)
    val tail = if (hasMore) sessions.drop(index + 1).filter { seen.add(it.id) } else emptyList()
    return copy(
        sessions = head + older + tail,
        nextSessionsBefore = older.last().id.takeIf { hasMore },
    )
}

internal fun MirrorState.withoutSession(id: String): MirrorState {
    val kept = sessions.filterNot { it.id == id }
    val cursor = if (nextSessionsBefore == id) sessions.takeWhile { it.id != id }.lastOrNull()?.id else nextSessionsBefore
    return copy(sessions = kept, nextSessionsBefore = cursor)
}

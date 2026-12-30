package org.astravia.android.domain.work

import org.astravia.android.domain.remote.RemoteSessionHit
import org.astravia.android.domain.remote.RemoteSessionSearch
import org.astravia.android.domain.remote.RemoteSessionStatus
import org.astravia.android.domain.remote.RemoteSessionSummary

val MirrorState.searchDesktopId: String?
    get() = desktop?.desktopIdentityKey?.takeIf { paired && online && link.desktop?.sessionSearch == true }

/** Include matches beyond the loaded pages without changing the drawer's pagination cursor. */
fun desktopSearchHits(query: String, sessions: List<RemoteSessionSummary>, remote: RemoteSessionSearch?): List<RemoteSessionHit> {
    val term = query.trim()
    if (term.isEmpty()) return emptyList()
    val hits = linkedMapOf<String, RemoteSessionHit>()
    remote?.results?.forEach { hits[it.session.id] = it }
    for (session in sessions) {
        if (session.title.contains(term, ignoreCase = true) || session.preview.orEmpty().contains(term, ignoreCase = true) ||
            session.projectName.contains(term, ignoreCase = true)
        ) {
            hits.getOrPut(session.id) { RemoteSessionHit(session, session.preview.orEmpty()) }
        }
    }
    return hits.values.toList()
}

fun MirrorState.canManageQueue(sessionId: String): Boolean {
    if (!online || !paired || link.desktop?.sessionQueue != true) return false
    val chat = transcript(sessionId)
    val summary = session(sessionId)
    return !chat.stale && chat.pendingQuestion == null && !chat.sessionState.pendingPlanReview && summary?.pendingPlanReview != true &&
        chat.sessionState.status != RemoteSessionStatus.WaitingInput && summary?.status != RemoteSessionStatus.WaitingInput
}

/** A natural end during upload may start a new turn. A stop or error must never restart it. */
internal fun MirrorState.canSubmitFollowUp(sessionId: String): Boolean {
    val current = transcript(sessionId).sessionState
    return canManageQueue(sessionId) && current.queue?.paused != true &&
        current.status != RemoteSessionStatus.Aborted && current.status != RemoteSessionStatus.Error
}

fun MirrorState.canFollowUp(sessionId: String): Boolean {
    val status = transcript(sessionId).sessionState.status
    return canSubmitFollowUp(sessionId) && (status == RemoteSessionStatus.Running || status == RemoteSessionStatus.Thinking)
}

package org.astravia.android.domain.work

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.astravia.android.domain.remote.RemoteApproval
import org.astravia.android.domain.remote.connection.RemoteRequestException
import org.astravia.android.domain.remote.link.DesktopLink
import org.astravia.android.domain.remote.link.LinkSnapshot
import org.astravia.android.domain.remote.protocol.RemoteErrorCode
import org.astravia.android.domain.remote.protocol.RemoteRequestMethod
import org.astravia.android.domain.remote.readApprovalPage

enum class ApprovalResult { Accepted, Invalid, Failed, Unavailable }

data class ApprovalState(
    val items: List<RemoteApproval> = emptyList(),
    val loading: Boolean = false,
    val sending: String? = null,
    val failed: Boolean = false,
)

/** Confined to the mirror's main scope. No approval or answer is written to disk. */
class ApprovalInbox(private val scope: CoroutineScope) {
    private val current = MutableStateFlow(ApprovalState())
    val state = current.asStateFlow()
    private var owner: DesktopLink? = null
    private var revision: Long? = null
    private var generation = 0L

    internal fun connect(link: DesktopLink, snapshot: LinkSnapshot) {
        val status = snapshot.desktop
        if (!snapshot.isUsable || status?.approvals != true) return reset()
        if (owner === link && revision == status.approvalRevision) return
        owner = link
        revision = status.approvalRevision
        refresh()
    }

    internal fun reset() {
        owner = null
        revision = null
        generation++
        current.value = ApprovalState()
    }

    fun refresh() {
        val link = owner ?: return
        val ticket = ++generation
        current.update { it.copy(loading = true) }
        scope.launch {
            try {
                val all = mutableListOf<RemoteApproval>()
                var offset = 0
                while (true) {
                    val response = link.request(RemoteRequestMethod.ApprovalList, buildJsonObject { put("offset", offset) })
                    if (ticket != generation) return@launch
                    val page = readApprovalPage(response)
                    all += page.items
                    val next = page.nextOffset ?: break
                    require(next > offset && next == all.size)
                    offset = next
                }
                require(all.distinctBy { it.id }.size == all.size)
                current.update { it.copy(items = all, loading = false, failed = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (generation == ticket) current.update { it.copy(items = emptyList(), failed = true, loading = false) }
            }
        }
    }

    suspend fun respond(item: RemoteApproval, allow: Boolean, values: Map<String, JsonElement> = emptyMap()): ApprovalResult {
        val link = owner ?: return ApprovalResult.Unavailable
        val state = current.value
        if (state.loading || state.sending != null || item !in state.items || item.desktopOnly) return ApprovalResult.Unavailable
        val answer = item.answer(allow, values) ?: return ApprovalResult.Invalid
        current.update { it.copy(sending = item.id) }
        return try {
            val response = link.request(RemoteRequestMethod.ApprovalRespond, answer, item.sessionId)
            if (owner !== link) return ApprovalResult.Unavailable
            check(response?.jsonObject?.get("responded") == JsonPrimitive(true))
            current.update { s -> s.copy(items = s.items.filterNot { it.id == item.id }) }
            ApprovalResult.Accepted
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (owner !== link) return ApprovalResult.Unavailable
            val code = (e as? RemoteRequestException)?.remoteError?.code
            if (code == RemoteErrorCode.InvalidFrame) return ApprovalResult.Invalid
            refresh()
            if (code == RemoteErrorCode.NotFound) ApprovalResult.Unavailable else ApprovalResult.Failed
        } finally {
            if (owner === link) current.update { it.copy(sending = null) }
        }
    }
}

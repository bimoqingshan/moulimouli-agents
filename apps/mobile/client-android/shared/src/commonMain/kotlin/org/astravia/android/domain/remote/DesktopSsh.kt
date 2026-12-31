package org.astravia.android.domain.remote

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

@Serializable
data class SshHost(
    val id: String,
    val label: String,
    val target: String,
    val port: Int? = null,
    val status: String,
    val projectCount: Int,
    val targetEditable: Boolean,
)

@Serializable
data class SshForward(
    val hostId: String,
    val remotePort: Int,
    val localPort: Int,
    val label: String? = null,
    val source: String,
    val status: String,
) {
    val editable get() = source != "plugin" && status != "reconnecting"
}

@Serializable
data class SshCatalog(val revision: String, val hosts: List<SshHost>, val forwards: List<SshForward>) {
    fun inUse(host: SshHost) = host.projectCount > 0 || forwards.any { it.hostId == host.id }

    val valid: Boolean get() {
        val ids = hosts.map { it.id }.toSet()
        if (revision.isBlank() || revision.length > 128 || ids.size != hosts.size) return false
        if (hosts.any { !Regex("[A-Za-z0-9._-]{1,128}").matches(it.id) || it.label.isBlank() || it.target.isBlank() ||
                it.port != null && it.port !in 1..65535 || it.projectCount < 0 ||
                it.status !in listOf("disconnected", "connecting", "connected", "unverifiable") }) return false
        return forwards.distinctBy { it.hostId to it.remotePort }.size == forwards.size && forwards.all {
            it.hostId in ids && it.remotePort in 1..65535 && it.localPort in 1..65535 &&
                it.source in listOf("manual", "detected", "plugin") && it.status in listOf("active", "failed", "reconnecting")
        }
    }
}

private val targetPattern = Regex("[A-Za-z0-9._][A-Za-z0-9._-]*(?:@[A-Za-z0-9._][A-Za-z0-9._-]*)?")
private val invalidText = Regex("""[\p{Cc}\p{Cf}\p{Zl}\p{Zp}]""")
private fun String.validText(limit: Int = 128) = length in 1..limit && !invalidText.containsMatchIn(this)
private fun String.portOrNull() = takeIf { value -> value.all { it in '0'..'9' } }?.toIntOrNull()?.takeIf { it in 1..65535 }

sealed interface SshAction {
    val host: SshHost?

    sealed interface Edit : SshAction
    data class SaveHost(
        override val host: SshHost? = null,
        val label: String = host?.label.orEmpty(),
        val target: String = host?.target.orEmpty(),
        val port: String = host?.port?.toString().orEmpty(),
    ) : Edit
    data class Project(override val host: SshHost, val path: String = "", val name: String = "") : Edit
    data class Forward(override val host: SshHost, val remote: String = "", val local: String = "", val label: String = "") : Edit
    data class Test(override val host: SshHost) : SshAction
    data class Remove(override val host: SshHost) : SshAction
    data class ChangeForward(override val host: SshHost, val forward: SshForward, val retry: Boolean) : SshAction

    fun payload(catalog: SshCatalog): JsonObject? {
        val current = host
        if (current != null && current !in catalog.hosts) return null
        return buildJsonObject {
            put("revision", catalog.revision)
            if (current != null) put("hostId", current.id)
            when (val change = this@SshAction) {
                is SaveHost -> {
                    val target = change.target.trim()
                    val label = change.label.trim()
                    val port = change.port.portOrNull()
                    if (!label.validText() || target.length > 255 || !targetPattern.matches(target) ||
                        change.port.isNotBlank() && port == null) return null
                    if (current != null && (!current.targetEditable || catalog.inUse(current)) &&
                        (target != current.target || port != current.port)) return null
                    put("action", "saveHost")
                    put("target", target)
                    put("label", label)
                    if (port != null) put("port", port)
                }
                is Project -> {
                    val path = change.path.trim()
                    val name = change.name.trim()
                    if (!path.validText(2048) || !path.startsWith('/') || path.split('/').any { it == "." || it == ".." } ||
                        name.isNotEmpty() && !name.validText()) return null
                    put("action", "addProject")
                    put("remotePath", path)
                    if (name.isNotEmpty()) put("name", name)
                }
                is Forward -> {
                    val remote = change.remote.portOrNull() ?: return null
                    val local = change.local.portOrNull()
                    val label = change.label.trim()
                    if (change.local.isNotBlank() && local == null || label.isNotEmpty() && !label.validText()) return null
                    put("action", "openForward")
                    put("remotePort", remote)
                    if (local != null) put("localPort", local)
                    if (label.isNotEmpty()) put("label", label)
                }
                is ChangeForward -> {
                    val row = change.forward
                    if (row !in catalog.forwards || row.hostId != change.host.id || !row.editable ||
                        change.retry && row.status != "failed") return null
                    put("action", if (change.retry) "retryForward" else "closeForward")
                    put("remotePort", row.remotePort)
                }
                is Test -> put("action", "testHost")
                is Remove -> {
                    if (catalog.inUse(change.host)) return null
                    put("action", "removeHost")
                }
            }
        }
    }
}

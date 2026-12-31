package org.astravia.android.domain.remote

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import org.astravia.android.domain.remote.protocol.RemoteRequestMethod

sealed interface SettingsReply<out T> {
    data class Loaded<T>(val value: T) : SettingsReply<T>
    data class Tested(val ok: Boolean, val tools: Int? = null) : SettingsReply<Nothing>
    data object Changed : SettingsReply<Nothing>
    data object Conflict : SettingsReply<Nothing>
    data object Duplicate : SettingsReply<Nothing>
    data object InUse : SettingsReply<Nothing>
    data object Cancelled : SettingsReply<Nothing>
    data object Failed : SettingsReply<Nothing>
}

@Serializable
data class KnowledgeSettings(
    val revision: String,
    val enabled: Boolean,
    val intervalMinutes: Int,
    val concurrency: Int,
    val modelKey: String,
    val reasoningLevel: String,
    val models: List<RemoteModelOption>,
) {
    companion object {
        val intervals = listOf(0, 3, 5, 10, 30)
        val workers = listOf(1, 2, 3, 4, 6, 8)
    }

    val model get() = models.find { it.key == modelKey }
    val validSelection get() = (modelKey.isEmpty() || model != null) &&
        (reasoningLevel.isEmpty() || reasoningLevel in model?.thinkingLevels.orEmpty())
    val valid get() = revision.isNotBlank() && intervalMinutes in intervals && concurrency in workers &&
        models.all { it.key.isNotBlank() } && models.distinctBy { it.key }.size == models.size
}

@Serializable
data class SavedWebhook(val id: String, val name: String, val enabled: Boolean)

@Serializable
data class WebhookNotification(val webhookIds: List<String>, val `when`: String, val template: String) {
    val valid get() = webhookIds.isNotEmpty() && webhookIds.none { it.isBlank() } &&
        webhookIds.distinct().size == webhookIds.size && `when` in listOf("always", "success", "failure") &&
        template.isNotBlank() && template.length <= 8192
}

@Serializable
data class TaskNotifications(
    val id: String,
    val updatedAt: Long,
    val notifyClaw: Boolean,
    val notification: WebhookNotification?,
    val webhooks: List<SavedWebhook>,
) {
    val valid get() = id.isNotBlank() && updatedAt >= 0 && notification?.valid != false &&
        webhooks.all { it.id.isNotBlank() && it.name.isNotBlank() } && webhooks.distinctBy { it.id }.size == webhooks.size

    fun allows(next: WebhookNotification?): Boolean = next == null || next.valid && next.webhookIds.all { id ->
        webhooks.any { it.id == id && (it.enabled || id in notification?.webhookIds.orEmpty()) }
    }
}

/** A client belongs to the desktop that opened these settings. The transport rechecks the pairing and capability. */
class DesktopSettingsClient internal constructor(
    private val send: suspend (RemoteRequestMethod, JsonObject) -> JsonElement?,
) {
    private val json = Json { ignoreUnknownKeys = true }

    private suspend fun <T> request(
        method: RemoteRequestMethod,
        payload: JsonObject,
        expected: String,
        read: (JsonObject) -> SettingsReply<T>,
    ): SettingsReply<T> {
        return try {
            val response = send(method, payload) as? JsonObject ?: return SettingsReply.Failed
            when ((response["status"] as? JsonPrimitive)?.takeIf { it.isString }?.content) {
                expected -> read(response)
                "cancelled" -> SettingsReply.Cancelled
                "conflict" -> SettingsReply.Conflict
                "duplicate" -> if (method == RemoteRequestMethod.DesktopSsh) SettingsReply.Duplicate else SettingsReply.Failed
                "inUse" -> if (method == RemoteRequestMethod.DesktopSsh) SettingsReply.InUse else SettingsReply.Failed
                else -> SettingsReply.Failed
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            SettingsReply.Failed
        }
    }

    private fun tested(result: JsonObject): SettingsReply<Nothing> {
        val ok = (result["ok"] as? JsonPrimitive)?.takeUnless { it.isString }?.booleanOrNull ?: return SettingsReply.Failed
        val count = result["toolCount"]?.let {
            (it as? JsonPrimitive)?.takeUnless { number -> number.isString }?.intOrNull?.takeIf { n -> n >= 0 } ?: return SettingsReply.Failed
        }
        return SettingsReply.Tested(ok, count)
    }

    suspend fun knowledge(save: KnowledgeSettings? = null): SettingsReply<KnowledgeSettings> {
        if (save != null && (!save.valid || !save.validSelection)) return SettingsReply.Failed
        val payload = buildJsonObject {
            put("action", if (save == null) "get" else "save")
            if (save != null) {
                put("revision", save.revision)
                put("enabled", save.enabled)
                put("intervalMinutes", save.intervalMinutes)
                put("concurrency", save.concurrency)
                put("modelKey", save.modelKey)
                put("reasoningLevel", save.reasoningLevel)
            }
        }
        return request(RemoteRequestMethod.KnowledgeSettings, payload, if (save == null) "ready" else "saved") { response ->
            val result = json.decodeFromJsonElement<KnowledgeSettings>(response.getValue("settings"))
            if (!result.valid || save != null && result.copy(revision = save.revision, models = save.models) != save) SettingsReply.Failed
            else SettingsReply.Loaded(result)
        }
    }

    suspend fun testKnowledge(modelKey: String): SettingsReply<Nothing> {
        if (modelKey.isBlank()) return SettingsReply.Failed
        return request(RemoteRequestMethod.KnowledgeSettings, buildJsonObject {
            put("action", "test")
            put("modelKey", modelKey)
        }, "tested", ::tested)
    }

    suspend fun notifications(id: String): SettingsReply<TaskNotifications> =
        request(RemoteRequestMethod.AutomationNotifications, buildJsonObject {
            put("action", "get")
            put("id", id)
        }, "ready") { response -> readTask(response, id) }

    private fun readTask(response: JsonObject, id: String): SettingsReply<TaskNotifications> {
        val result = json.decodeFromJsonElement<TaskNotifications>(response.getValue("settings"))
        return if (result.id == id && result.valid) SettingsReply.Loaded(result) else SettingsReply.Failed
    }

    suspend fun saveNotifications(
        original: TaskNotifications, notifyClaw: Boolean, notification: WebhookNotification?,
    ): SettingsReply<TaskNotifications> {
        if (!original.valid || !original.allows(notification)) return SettingsReply.Failed
        return request(RemoteRequestMethod.AutomationNotifications, buildJsonObject {
            put("action", "save")
            put("id", original.id)
            put("updatedAt", original.updatedAt)
            put("notifyClaw", notifyClaw)
            put("notification", json.encodeToJsonElement(notification))
        }, "saved") { response ->
            val result = readTask(response, original.id)
            if (result !is SettingsReply.Loaded || result.value.updatedAt < original.updatedAt ||
                result.value.notifyClaw != notifyClaw || result.value.notification != notification
            ) SettingsReply.Failed else result
        }
    }

    suspend fun ssh(): SettingsReply<SshCatalog> =
        request(RemoteRequestMethod.DesktopSsh, buildJsonObject { put("action", "list") }, "ready") { response ->
            val catalog = json.decodeFromJsonElement<SshCatalog>(response)
            if (catalog.valid) SettingsReply.Loaded(catalog) else SettingsReply.Failed
        }

    suspend fun changeSsh(catalog: SshCatalog, action: SshAction): SettingsReply<Nothing> {
        val payload = action.payload(catalog) ?: return SettingsReply.Failed
        val test = action is SshAction.Test
        return request(RemoteRequestMethod.DesktopSsh, payload, if (test) "tested" else "changed") { response ->
            if (test) tested(response) else SettingsReply.Changed
        }
    }

    suspend fun integrations(): SettingsReply<IntegrationCatalog> =
        request(RemoteRequestMethod.DesktopIntegrations, buildJsonObject { put("action", "list") }, "ready") { response ->
            val catalog = json.decodeFromJsonElement<IntegrationCatalog>(response)
            if (catalog.valid) SettingsReply.Loaded(catalog) else SettingsReply.Failed
        }

    suspend fun changeIntegration(catalog: IntegrationCatalog, action: IntegrationAction): SettingsReply<Nothing> {
        val payload = action.payload(catalog) ?: return SettingsReply.Failed
        val test = action is IntegrationAction.Test
        return request(RemoteRequestMethod.DesktopIntegrations, payload, if (test) "tested" else "changed") { response ->
            if (test) tested(response) else SettingsReply.Changed
        }
    }
}

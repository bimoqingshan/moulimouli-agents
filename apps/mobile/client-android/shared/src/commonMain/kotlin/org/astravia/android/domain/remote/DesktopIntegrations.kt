package org.astravia.android.domain.remote

import io.ktor.http.Url
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

private val reservedIds = setOf(
    "prototype", "constructor", "__proto__", "hasOwnProperty", "toString", "toLocaleString",
    "valueOf", "isPrototypeOf", "propertyIsEnumerable", "__defineGetter__", "__defineSetter__",
    "__lookupGetter__", "__lookupSetter__",
)
private val controls = Regex("""[\p{Cc}\p{Cf}]""")
private fun validId(id: String) = id.length in 1..128 && id == id.trim() && id !in reservedIds &&
    '/' !in id && '\\' !in id && !controls.containsMatchIn(id)

@Serializable
enum class IntegrationKind(val wire: String) {
    @SerialName("plugin") Plugin("plugin"),
    @SerialName("mcp") Mcp("mcp"),
    @SerialName("provider") Provider("provider"),
}

@Serializable
data class IntegrationItem(
    val kind: IntegrationKind,
    val id: String,
    val name: String,
    val enabled: Boolean,
    val editable: Boolean,
    val removable: Boolean,
    val toggleable: Boolean,
    val urlEditable: Boolean = false,
    val type: String? = null,
    val version: String? = null,
    val startupTimeout: Int? = null,
    val models: List<String> = emptyList(),
    val defaultModel: String? = null,
) {
    val canTest get() = kind == IntegrationKind.Plugin || enabled
    val canEdit get() = editable && type in IntegrationDraft.options(kind)
}

@Serializable
data class IntegrationCatalog(val revision: String, val items: List<IntegrationItem>) {
    val valid get() = revision.isNotBlank() && revision.length <= 128 && items.distinctBy { it.kind to it.id }.size == items.size &&
        items.all { validId(it.id) && it.name.isNotBlank() }
}

data class IntegrationDraft(
    val kind: IntegrationKind,
    val original: IntegrationItem? = null,
    val id: String = original?.id.orEmpty(),
    val type: String = original?.type ?: options(kind).firstOrNull().orEmpty(),
    val url: String = "",
    val timeout: String = (original?.startupTimeout ?: 10000).toString(),
    val name: String = original?.name.orEmpty(),
    val models: String = original?.models?.joinToString("\n").orEmpty(),
) {
    companion object {
        fun options(kind: IntegrationKind) = when (kind) {
            IntegrationKind.Plugin -> emptyList()
            IntegrationKind.Mcp -> listOf("http", "sse")
            IntegrationKind.Provider -> listOf("openai-completions", "openai-responses", "anthropic-messages")
        }
    }
    val urlEditable get() = original == null || original.urlEditable
    val ids get() = models.lines().map { it.trim() }.filter { it.isNotEmpty() }

    fun valid(catalog: IntegrationCatalog): Boolean {
        if (type !in options(kind)) return false
        if (original == null) {
            val pattern = if (kind == IntegrationKind.Mcp) "[A-Za-z0-9][A-Za-z0-9_.-]{0,63}" else "[a-z0-9][a-z0-9_-]{0,63}"
            if (!validId(id) || !Regex(pattern).matches(id) || catalog.items.any { it.kind == kind && it.id == id }) return false
        } else if (original !in catalog.items || !original.canEdit || original.kind != kind || original.id != id) return false
        val endpoint = url.trim()
        if (endpoint.isEmpty()) {
            if (original == null) return false
        } else {
            if (!urlEditable || controls.containsMatchIn(endpoint) || endpoint.length > 2048 || !endpoint.startsWith("https://", ignoreCase = true) ||
                endpoint.any { it.isWhitespace() || it in "?#\\" } || '@' in endpoint.substringAfter("://").substringBefore('/')
            ) return false
            val parsed = runCatching { Url(endpoint) }.getOrNull() ?: return false
            if (parsed.host.isBlank() || parsed.user != null || parsed.password != null) return false
        }
        if (kind == IntegrationKind.Mcp) {
            val millis = timeout.toIntOrNull() ?: return false
            return millis in 1..300000 && (original == null || original.type == type)
        }
        val list = ids
        return name.trim().length in 1..128 && !controls.containsMatchIn(name.trim()) && list.size in 1..128 && list.distinct().size == list.size &&
            list.all { it.length <= 128 && !controls.containsMatchIn(it) && it.none(Char::isWhitespace) }
    }
}

sealed interface IntegrationAction {
    data class Configure(val kind: IntegrationKind, val item: IntegrationItem? = null) : IntegrationAction
    data object InstallPlugin : IntegrationAction
    data class Save(val draft: IntegrationDraft) : IntegrationAction
    data class Toggle(val item: IntegrationItem) : IntegrationAction
    data class Test(val item: IntegrationItem) : IntegrationAction
    data class Remove(val item: IntegrationItem) : IntegrationAction
    data class Default(val item: IntegrationItem, val model: String) : IntegrationAction

    fun payload(catalog: IntegrationCatalog): JsonObject? {
        if (!catalog.valid) return null
        val target = when (this) {
            is Toggle -> item.takeIf { it.toggleable } ?: return null
            is Remove -> item.takeIf { it.removable } ?: return null
            is Test -> item.takeIf { it.canTest } ?: return null
            is Default -> item.takeIf { it.kind == IntegrationKind.Provider && it.enabled && model in it.models } ?: return null
            is Configure -> {
                if (item != null && item.kind != kind) return null
                item
            }
            is Save -> {
                if (!draft.valid(catalog)) return null
                null
            }
            InstallPlugin -> null
        }
        if (target != null && target !in catalog.items) return null
        return buildJsonObject {
            if (this@IntegrationAction !is Configure) put("revision", catalog.revision)
            if (target != null) {
                put("id", target.id)
                if (this@IntegrationAction !is Default) put("kind", target.kind.wire)
            }
            when (val action = this@IntegrationAction) {
                is Configure -> {
                    put("action", "configure")
                    put("kind", action.kind.wire)
                }
                InstallPlugin -> put("action", "installPlugin")
                is Toggle -> {
                    put("action", "setEnabled")
                    put("enabled", !action.item.enabled)
                }
                is Remove -> put("action", "remove")
                is Test -> put("action", "test")
                is Default -> {
                    put("action", "setDefault")
                    put("model", action.model)
                }
                is Save -> with(action.draft) {
                    put("id", id)
                    put("create", original == null)
                    if (url.isNotBlank()) put("url", url.trim())
                    if (kind == IntegrationKind.Mcp) {
                        put("action", "saveMcp")
                        put("type", type)
                        put("startupTimeout", timeout.toInt())
                    } else {
                        put("action", "saveProvider")
                        put("name", name.trim())
                        put("api", type)
                        put("models", JsonArray(ids.map(::JsonPrimitive)))
                    }
                }
            }
        }
    }
}

package org.astravia.android.domain.remote

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

data class SearchFilters(
    val sourceKind: String? = null,
    val projectCwd: String? = null,
    val modifiedFrom: Long? = null,
    val modifiedBefore: Long? = null,
    val tagId: String? = null,
) {
    val active get() = sourceKind != null || projectCwd != null || modifiedFrom != null || modifiedBefore != null || tagId != null
    val valid get() = modifiedFrom == null || modifiedBefore == null || modifiedFrom < modifiedBefore
}

data class SessionTag(val id: String, val name: String, val color: String, val assigned: Boolean)

data class TagCatalog(val version: String, val tags: List<SessionTag>) {
    companion object {
        fun read(value: JsonElement?): TagCatalog? {
            fun JsonObject.text(key: String) = (get(key) as? JsonPrimitive)?.takeIf { it.isString && it.content.isNotBlank() }?.content
            val body = value as? JsonObject ?: return null
            val version = body.text("version") ?: return null
            val ids = mutableSetOf<String>()
            val tags = (body["tags"] as? JsonArray)?.map { item ->
                val tag = item as? JsonObject ?: return null
                val id = tag.text("id")?.takeIf(ids::add) ?: return null
                val name = tag.text("name")?.takeIf { it.length <= 64 } ?: return null
                val color = tag.text("color")?.takeIf { it.matches(Regex("#[0-9a-fA-F]{6}")) } ?: return null
                val assigned = (tag["assigned"] as? JsonPrimitive)?.takeUnless { it.isString }?.booleanOrNull ?: return null
                SessionTag(id, name, color, assigned)
            } ?: return null
            return TagCatalog(version, tags)
        }
    }
}

sealed interface TagChange {
    data object List : TagChange
    data class Save(val version: String, val id: String?, val name: String, val color: String) : TagChange
    data class Delete(val version: String, val id: String) : TagChange
    data class Assign(val version: String, val id: String, val assigned: Boolean) : TagChange

    fun payload(): JsonObject = buildJsonObject {
        when (val change = this@TagChange) {
            List -> put("action", "list")
            is Save -> {
                put("action", if (change.id == null) "create" else "update")
                put("version", change.version)
                change.id?.let { put("id", it) }
                put("name", change.name.trim())
                put("color", change.color)
            }
            is Delete -> {
                put("action", "delete")
                put("version", change.version)
                put("id", change.id)
            }
            is Assign -> {
                put("action", "assign")
                put("version", change.version)
                put("id", change.id)
                put("assigned", change.assigned)
            }
        }
    }
}

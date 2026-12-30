package org.astravia.android.domain.work

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

sealed interface ProjectReferenceScope {
    data class Session(val id: String) : ProjectReferenceScope
    data class Project(val cwd: String) : ProjectReferenceScope
}

data class ProjectReference(val id: String, val path: String, val isDirectory: Boolean) {
    fun payload() = buildJsonObject {
        put("id", id)
        put("path", path)
        put("isDirectory", isDirectory)
    }
}

data class ProjectReferencePage(val entries: List<ProjectReference>, val hasMore: Boolean)

internal fun readProjectReferences(value: JsonElement?): ProjectReferencePage? {
    fun JsonObject.string(key: String) = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
    fun JsonObject.flag(key: String) = (this[key] as? JsonPrimitive)?.takeUnless { it.isString }?.booleanOrNull
    val page = value as? JsonObject ?: return null
    val rows = page["entries"] as? JsonArray ?: return null
    if (rows.size > 50) return null
    val ids = mutableSetOf<String>()
    val entries = rows.map {
        val item = it as? JsonObject ?: return null
        val id = item.string("id")?.takeIf { name -> name.isNotEmpty() && ids.add(name) } ?: return null
        val path = item.string("path")?.takeIf(FileChanges::editablePath) ?: return null
        ProjectReference(id, path, item.flag("isDirectory") ?: return null)
    }
    return ProjectReferencePage(entries, page.flag("hasMore") ?: return null)
}

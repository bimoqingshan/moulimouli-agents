package org.astravia.android.domain.remote

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

data class RemoteBatchConfiguration(
    val modelKey: String?,
    val skills: List<String>,
    val timeoutMinutes: Int,
    val artifactPatterns: List<String>,
    val notifyEnabled: Boolean,
) {
    val valid: Boolean
        get() = timeoutMinutes in 1..10_080 && skills.size <= 8 && skills.distinct().size == skills.size &&
            artifactPatterns.distinct().size == artifactPatterns.size && (skills + artifactPatterns).none { it.isBlank() }

    fun toJson() = buildJsonObject {
        modelKey?.let { put("modelKey", it) }
        put("skills", JsonArray(skills.map(::JsonPrimitive)))
        put("timeoutMinutes", timeoutMinutes)
        put("artifactPatterns", JsonArray(artifactPatterns.map(::JsonPrimitive)))
        put("notifyEnabled", notifyEnabled)
    }
}

private fun JsonElement?.text() = (this as? JsonPrimitive)?.takeIf { it.isString && it.content.isNotBlank() }?.content

private fun JsonElement?.strings(): List<String>? =
    (this as? JsonArray)?.map { it.text() ?: return null }

data class BatchOptions(
    val models: Map<String, String>,
    val skills: Map<String, String>,
    val sources: Set<String>,
    val configuration: RemoteBatchConfiguration,
) {
    companion object {
        fun read(payload: JsonElement?): BatchOptions? {
            val obj = payload as? JsonObject ?: return null
            val config = obj["configuration"] as? JsonObject ?: return null
            val options = RemoteBatchConfiguration(
                modelKey = config["modelKey"]?.let { it.text() ?: return null },
                skills = config["skills"].strings() ?: return null,
                timeoutMinutes = (config["timeoutMinutes"] as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull ?: return null,
                artifactPatterns = config["artifactPatterns"].strings() ?: return null,
                notifyEnabled = (config["notifyEnabled"] as? JsonPrimitive)?.takeUnless { it.isString }?.booleanOrNull ?: return null,
            )
            if (!options.valid) return null
            val models = mutableMapOf<String, String>()
            for (row in obj["models"] as? JsonArray ?: return null) {
                if (row !is JsonObject) return null
                models[row["key"].text() ?: return null] = row["name"].text() ?: return null
            }
            val skills = mutableMapOf<String, String>()
            for (row in obj["skills"] as? JsonArray ?: return null) {
                if (row !is JsonObject) return null
                val key = row["name"].text() ?: return null
                skills[key] = row["alias"].text() ?: key
            }
            options.modelKey?.let { if (it !in models) models[it] = it }
            options.skills.forEach { if (it !in skills) skills[it] = it }
            return BatchOptions(models, skills, obj["sources"].strings()?.toSet() ?: return null, options)
        }
    }
}

sealed interface BatchRecovery {
    data class Resume(val task: RemoteBatchTaskItem, val text: String) : BatchRecovery
    data object Retry : BatchRecovery
    data object Reset : BatchRecovery

    fun targets(project: RemoteBatchProjectSummary): List<String> = when (this) {
        is Resume -> if (text.isNotBlank() && task.status == "paused" && task in project.tasks) listOf(task.id) else emptyList()
        Retry, Reset -> project.tasks.filter { it.status == "failed" }.map { it.id }
    }

    fun toJson(project: RemoteBatchProjectSummary, targets: List<String>) = buildJsonObject {
        put("projectId", project.id)
        put("updatedAt", project.updatedAt)
        when (val command = this@BatchRecovery) {
            is Resume -> {
                put("action", "resume")
                put("taskId", command.task.id)
                put("text", command.text.trim())
            }
            Retry, Reset -> {
                put("action", if (command == Retry) "retry" else "reset")
                put("taskIds", JsonArray(targets.map(::JsonPrimitive)))
            }
        }
    }

    fun accepts(result: JsonElement?, expected: List<String>): Boolean {
        val ids = (result as? JsonObject)?.get("affectedTaskIds").strings() ?: return false
        return ids.size == expected.size && ids.toSet() == expected.toSet()
    }
}

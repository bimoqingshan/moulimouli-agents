package org.astravia.android.domain.work

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.astravia.android.domain.remote.RemoteKnowledgeEntry

enum class KnowledgeChange(val wire: String) {
    DeleteEntries("deleteEntries"),
    DeleteWiki("deleteWiki"),
}

data class KnowledgeBatch(
    val pairingId: String,
    val kbId: String,
    val relPath: String,
    val action: KnowledgeChange,
    val entries: List<RemoteKnowledgeEntry>,
) {
    internal fun payload(): JsonObject? {
        if (entries.size !in 1..LIMIT || entries.map { it.id }.toSet().size != entries.size) return null
        val items = entries.map { entry ->
            val revision = entry.revision ?: return null
            buildJsonObject {
                put("id", entry.id)
                put("revision", revision)
            }
        }
        return buildJsonObject {
            put("kbId", kbId)
            put("relPath", relPath)
            put("action", action.wire)
            put("items", JsonArray(items))
        }
    }

    internal fun receipt(value: JsonElement?): KnowledgeBatchResult {
        val response = value as? JsonObject ?: return KnowledgeBatchResult.Uncertain
        fun ids(key: String): List<String>? = (response[key] as? JsonArray)?.map {
            (it as? JsonPrimitive)?.takeIf { id -> id.isString }?.content ?: return null
        }
        val applied = ids("applied") ?: return KnowledgeBatchResult.Uncertain
        val failed = ids("failed") ?: return KnowledgeBatchResult.Uncertain
        if (applied.size + failed.size != entries.size || (applied + failed).toSet() != entries.map { it.id }.toSet()) {
            return KnowledgeBatchResult.Uncertain
        }
        return KnowledgeBatchResult.Confirmed(failed.toSet())
    }

    companion object {
        const val LIMIT = 50
    }
}

sealed interface KnowledgeBatchResult {
    data class Confirmed(val failed: Set<String>) : KnowledgeBatchResult
    data object Busy : KnowledgeBatchResult
    data object Uncertain : KnowledgeBatchResult
}

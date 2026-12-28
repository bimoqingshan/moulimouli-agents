package org.astravia.android.domain.cloud

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** Parsed delta from one OpenAI-compatible SSE `data:` line. */
data class CloudStreamChunk(
    val contentDelta: String = "",
    val reasoningDelta: String = "",
    val done: Boolean = false,
) {
    val isEmpty: Boolean
        get() = !done && contentDelta.isEmpty() && reasoningDelta.isEmpty()
}

/**
 * Pure parser for OpenAI Chat Completions SSE lines (`data: {...}` / `data: [DONE]`).
 * Returns null for comments, blank lines, non-data lines, or malformed payloads.
 */
object CloudSseParser {
    private val json = Json { ignoreUnknownKeys = true }

    fun parseOpenAiSseDataLine(rawLine: String): CloudStreamChunk? {
        val line = rawLine.trim()
        if (line.isEmpty() || line.startsWith(':')) return null
        if (!line.startsWith("data:")) return null
        val payload = line.removePrefix("data:").trim()
        if (payload.isEmpty()) return null
        if (payload == "[DONE]") return CloudStreamChunk(done = true)
        val root = runCatching { json.parseToJsonElement(payload) as? JsonObject }.getOrNull() ?: return null
        val choices = root["choices"] as? JsonArray ?: return null
        val first = choices.firstOrNull() as? JsonObject ?: return null
        val delta = first["delta"] as? JsonObject ?: return null
        val content = extractText(delta["content"])
        val reasoning = extractText(delta["reasoning_content"]).ifEmpty { extractText(delta["reasoning"]) }
        val chunk = CloudStreamChunk(contentDelta = content, reasoningDelta = reasoning)
        return chunk.takeUnless { it.isEmpty }
    }

    private fun extractText(element: kotlinx.serialization.json.JsonElement?): String =
        when (element) {
            is JsonPrimitive -> if (element.isString) element.contentOrNull.orEmpty() else ""
            is JsonArray ->
                element.joinToString("") { item ->
                    val obj = item as? JsonObject
                    (obj?.get("text") as? JsonPrimitive)?.contentOrNull.orEmpty()
                }
            else -> ""
        }
}

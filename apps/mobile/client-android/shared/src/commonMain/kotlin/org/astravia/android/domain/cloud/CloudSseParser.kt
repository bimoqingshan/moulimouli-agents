package org.astravia.android.domain.cloud

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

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

    /** Pure parser for Cloud Agent SSE (`event:` + `data:`) frames. */
    fun parseCloudAgentSseEvent(eventName: String, rawDataLine: String): CloudAgentEvent? {
        val line = rawDataLine.trim()
        if (!line.startsWith("data:")) return null
        val payload = line.removePrefix("data:").trim()
        if (payload.isEmpty()) return null
        val root = runCatching { json.parseToJsonElement(payload) as? JsonObject }.getOrNull() ?: return null
        return when (eventName.trim().lowercase()) {
            "thinking" -> root.str("delta").takeIf { it.isNotEmpty() }?.let(CloudAgentEvent::Thinking)
            "text" -> root.str("delta").takeIf { it.isNotEmpty() }?.let(CloudAgentEvent::Text)
            "tool_call" -> {
                val name = root.str("name")
                if (name.isBlank()) return null
                val id = root.str("id").ifBlank { name }
                CloudAgentEvent.ToolCall(id = id, name = name, label = root.str("label").ifBlank { name })
            }
            "tool_progress" ->
                CloudAgentEvent.ToolProgress(
                    id = root.str("id"),
                    name = root.str("name"),
                    status = root.str("status").ifBlank { "running" },
                    progress = root.double("progress"),
                    taskId = root.str("task_id"),
                    detail = root.str("detail"),
                )
            "tool_result" ->
                CloudAgentEvent.ToolResult(
                    id = root.str("id"),
                    name = root.str("name"),
                    ok = root.bool("ok", true),
                    summary = root.str("summary"),
                    error = root.str("error"),
                )
            "artifact" -> {
                val kind = root.str("kind").ifBlank { "file" }
                val name = root.str("name").ifBlank { kind }
                CloudAgentEvent.Artifact(
                    CloudAttachment(
                        kind = kind,
                        name = name,
                        mimeType = root.str("mime_type").ifBlank { "application/octet-stream" },
                        dataUrl = root.str("data_url"),
                        textContent = root.str("text_content"),
                        assetId = root.str("asset_id"),
                        assetUrl = root.str("asset_url"),
                        title = root.str("title"),
                        taskId = root.str("task_id"),
                        protocol = root.str("protocol"),
                        status = root.str("status"),
                        durationSeconds = root.int("duration_seconds"),
                        pageCount = root.int("page_count"),
                        previewAssetId = root.str("preview_asset_id"),
                        previewUrl = root.str("preview_url"),
                        sizeBytes = root.long("size_bytes"),
                    ),
                )
            }
            "done" -> CloudAgentEvent.Done(finishReason = root.str("finish_reason").ifBlank { "stop" })
            "error" -> CloudAgentEvent.Error(code = root.int("code").takeIf { it != 0 } ?: 50000, message = root.str("message").ifBlank { "Agent error" })
            else -> null
        }
    }

    private fun JsonObject.str(key: String): String = (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()
    private fun JsonObject.int(key: String): Int = (this[key] as? JsonPrimitive)?.intOrNull ?: 0
    private fun JsonObject.long(key: String): Long = (this[key] as? JsonPrimitive)?.longOrNull ?: 0L
    private fun JsonObject.double(key: String): Double = (this[key] as? JsonPrimitive)?.doubleOrNull ?: 0.0
    private fun JsonObject.bool(key: String, default: Boolean): Boolean = (this[key] as? JsonPrimitive)?.booleanOrNull ?: default
}

package org.astravia.android.domain.work

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.astravia.android.domain.remote.ToolCard

enum class ToolOutputProblem { Unavailable, Missing, TooLarge }

class ToolOutputException(val problem: ToolOutputProblem) : Exception()

/** The original stays intact for Copy, including newlines and whitespace. */
data class ToolOutput(val text: String, val isError: Boolean) {
    fun rows(query: String): List<String> {
        if (query.isNotEmpty()) {
            return text.lineSequence().mapNotNull { line ->
                val index = line.indexOf(query, ignoreCase = true)
                if (index < 0) return@mapNotNull null
                val start = line.codePointBoundary((index - 160).coerceAtLeast(0))
                val end = line.codePointBoundary((index + query.length + 360).coerceAtMost(line.length))
                (if (start == 0) "" else "…") + line.substring(start, end) + (if (end == line.length) "" else "…")
            }.toList()
        }
        return textPreview(text)
    }

    companion object {
        internal suspend fun command(id: String, load: suspend (JsonObject) -> JsonElement?): ToolOutput =
            ToolOutput(readPagedText(buildJsonObject { put("taskId", id) }, load), false)

        fun read(value: JsonElement?, tool: ToolCard): ToolOutput? {
            val obj = value as? JsonObject ?: return null
            if (obj["toolCallId"] != JsonPrimitive(tool.toolCallId) || obj["toolName"] != JsonPrimitive(tool.toolName)) return null
            val text = (obj["result"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return null
            val failed = (obj["isError"] as? JsonPrimitive)?.takeUnless { it.isString }?.booleanOrNull ?: return null
            return ToolOutput(text, failed)
        }
    }
}

package org.astravia.android.domain.work

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

internal suspend fun readPagedText(
    identity: JsonObject = buildJsonObject {},
    load: suspend (JsonObject) -> JsonElement?,
): String {
    fun invalid(): Nothing = throw ToolOutputException(ToolOutputProblem.Unavailable)
    val text = StringBuilder()
    var snapshot: String? = null
    var total: Int? = null
    while (true) {
        val payload = buildJsonObject {
            identity.forEach { (key, value) -> put(key, value) }
            snapshot?.let { token ->
                put("snapshot", token)
                put("offset", text.length)
            }
        }
        val page = load(payload) as? JsonObject ?: invalid()
        val token = (page["snapshot"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: invalid()
        val size = (page["total"] as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull ?: invalid()
        val part = (page["text"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: invalid()
        if (identity.any { (key, value) -> page[key] != value } || page["offset"] != JsonPrimitive(text.length) ||
            token.isEmpty() || snapshot != null && token != snapshot ||
            size !in 0..(4 * 1024 * 1024) || total != null && size != total ||
            part.isEmpty() && size != 0 || part.length > size - text.length
        ) invalid()
        text.append(part)
        if (text.length == size) return text.toString()
        snapshot = token
        total = size
    }
}

internal fun textPreview(text: String): List<String> {
    return buildList {
        var offset = 0
        while (offset < text.length) {
            var end = text.codePointBoundary((offset + 2048).coerceAtMost(text.length))
            if (end < text.length) {
                val newline = text.substring(offset, end).lastIndexOf('\n')
                if (newline >= 0) end = offset + newline + 1
            }
            add(text.substring(offset, end))
            offset = end
        }
    }
}

internal fun String.codePointBoundary(at: Int): Int = if (at in 1 until length && this[at].isLowSurrogate()) at - 1 else at

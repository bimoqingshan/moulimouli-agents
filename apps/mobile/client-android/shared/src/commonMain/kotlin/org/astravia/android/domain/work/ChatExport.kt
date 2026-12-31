package org.astravia.android.domain.work

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class ExportMessage(val kind: Kind, val text: String) {
    @Serializable
    enum class Kind {
        @SerialName("user") User,
        @SerialName("assistant") Assistant,
    }
}

class HtmlChatExport(val source: String) {
    private val main = source.indexOf("<main>")
    private val end = source.indexOf("</main>")

    init {
        if (source.isNotEmpty() && (!source.startsWith("<!doctype html>") || !source.endsWith("</html>") ||
                main < 0 || end <= main + "<main>".length)
        ) throw ToolOutputException(ToolOutputProblem.Unavailable)
    }

    /** Strip the desktop template before decoding escaped message text. Never load HTML or images. */
    fun preview(imageLabel: String): String {
        if (source.isEmpty()) return ""
        val text = buildString {
            var cursor = main + "<main>".length
            while (cursor < end) {
                val tag = source.indexOf('<', cursor)
                if (tag !in cursor until end) {
                    append(source, cursor, end)
                    break
                }
                append(source, cursor, tag)
                val close = source.indexOf('>', tag)
                if (close !in tag until end) throw ToolOutputException(ToolOutputProblem.Unavailable)
                when {
                    source.startsWith("<img ", tag) -> append('[').append(imageLabel).appendLine(']')
                    source.startsWith("</p>", tag) || source.startsWith("</h2>", tag) -> appendLine()
                }
                cursor = close + 1
            }
        }
        return text.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&amp;", "&")
    }
}

class ChatExport(private val messages: List<ExportMessage>) {
    fun markdown(title: String, question: String, answer: String): String {
        if (messages.isEmpty()) return ""
        return buildString {
            append("# ").appendLine(title.lineSequence().joinToString(" "))
            for (message in messages) {
                val role = if (message.kind == ExportMessage.Kind.User) question else answer
                append("\n## ").appendLine(role)
                appendLine().appendLine(message.text)
            }
        }
    }

    companion object {
        internal fun read(source: String): ChatExport {
            val messages = try {
                Json.decodeFromString<List<ExportMessage>>(source)
            } catch (_: IllegalArgumentException) {
                throw ToolOutputException(ToolOutputProblem.Unavailable)
            }
            if (messages.any { it.text.isBlank() }) throw ToolOutputException(ToolOutputProblem.Unavailable)
            return ChatExport(messages)
        }
    }
}

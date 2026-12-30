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

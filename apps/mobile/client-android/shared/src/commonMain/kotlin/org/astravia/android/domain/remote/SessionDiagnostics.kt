package org.astravia.android.domain.remote

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.decodeFromJsonElement

@Serializable
data class ModelRequestSummary(
    val at: Long,
    val model: String,
    val provider: String,
    val inputTokens: Long,
    val outputTokens: Long,
    val cacheRead: Long,
    val cacheWrite: Long,
    val stopReason: String,
)

@Serializable
data class ToolRunSummary(
    val id: String,
    val name: String,
    val at: Long,
    val status: String,
    val durationMs: Long? = null,
)

@Serializable
data class WorkflowSummary(
    val id: String,
    val title: String,
    val status: String,
    val done: Int? = null,
    val total: Int? = null,
)

@Serializable
data class SessionDiagnostics(
    val requests: List<ModelRequestSummary>,
    val tools: List<ToolRunSummary>,
    val workflows: List<WorkflowSummary>,
    val requestCount: Int,
    val toolCount: Int,
    val workflowCount: Int,
    val workflowsAvailable: Boolean,
) {
    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        internal fun read(value: JsonElement?): SessionDiagnostics? {
            if (value == null) return null
            val data = json.decodeFromJsonElement<SessionDiagnostics>(value)
            fun valid(size: Int, total: Int) = size <= 100 && size <= total
            if (!valid(data.requests.size, data.requestCount) || !valid(data.tools.size, data.toolCount) ||
                !valid(data.workflows.size, data.workflowCount)) return null
            if (data.requests.any { it.at < 0 || it.inputTokens < 0 || it.outputTokens < 0 || it.cacheRead < 0 || it.cacheWrite < 0 }) return null
            if (data.tools.any { it.id.isBlank() || it.at < 0 || it.status !in listOf("pending", "ok", "error") ||
                    (it.durationMs ?: 0) < 0 }) return null
            if (data.workflows.any { it.id.isBlank() || it.status.isBlank() || (it.done ?: 0) < 0 || (it.total ?: 0) < 0 }) return null
            return data
        }
    }
}

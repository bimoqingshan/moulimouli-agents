package org.astravia.android.domain.cloud

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

const val WORKSPACE_STDIN_LIMIT = 16_384
const val WORKSPACE_MAX_INPUTS = 4

val CloudWorkspaceFile.runnable: Boolean
    get() = isText && (path.endsWith(".js", ignoreCase = true) ||
        path.endsWith(".ts", ignoreCase = true) && !path.endsWith(".d.ts", ignoreCase = true))

fun validWorkspaceStdin(value: String) = '\u0000' !in value && value.encodeToByteArray().size <= WORKSPACE_STDIN_LIMIT

data class CloudRunInput(val id: String, val revision: Int) {
    init { require(id.isNotBlank() && id.encodeToByteArray().size <= 64 && revision >= 1) }
}

internal val scriptStatuses = setOf("ok", "compile_error", "runtime_error", "timeout", "memory_limit")

@Serializable
data class CloudRunResult(
    @SerialName("file_id") val fileId: String,
    val revision: Int,
    val status: String,
    val stdout: String,
    val stderr: String,
    val truncated: Boolean,
    @SerialName("duration_ms") val durationMs: Long,
) {
    init {
        require(fileId.isNotBlank() && revision >= 1 && durationMs >= 0)
        require(status in scriptStatuses)
        require(stdout.encodeToByteArray().size + stderr.encodeToByteArray().size <= 64 * 1024)
    }
}

fun interface CloudWorkspaceRunner {
    suspend fun run(script: CloudWorkspaceFile, stdin: String, inputs: List<CloudWorkspaceFile>): CloudRunResult
}

package org.astravia.android.domain.cloud

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import org.astravia.android.domain.work.PromptAttachment

const val WORKSPACE_TEXT_BYTES = 120_000
const val WORKSPACE_IMPORT_BYTES = 30 * 1024 * 1024

fun validWorkspacePath(path: String): Boolean =
    path.encodeToByteArray().size in 1..240 && '\\' !in path && path.none(Char::isISOControl) &&
        path.split('/').all { part ->
            part.isNotEmpty() && part != "." && part != ".." && part.trim() == part && part.encodeToByteArray().size <= 120
        }

fun validWorkspaceText(text: String) = '\u0000' !in text && text.encodeToByteArray().size <= WORKSPACE_TEXT_BYTES

/** An explicit text import is independent of the filename and MIME type supplied by the provider. */
fun PromptAttachment.workspaceText(): String? {
    if (data.size > WORKSPACE_TEXT_BYTES || 0.toByte() in data) return null
    return runCatching { data.decodeToString(throwOnInvalidSequence = true) }.getOrNull()
}

@Serializable
data class CloudWorkspaceFile(
    val id: String,
    @SerialName("workspace_id") val workspaceId: String,
    val path: String,
    val kind: String,
    @SerialName("size_bytes") val sizeBytes: Long,
    val revision: Int,
    @SerialName("created_at") val createdAt: Long,
    @SerialName("updated_at") val updatedAt: Long,
    @SerialName("mime_type") val mimeType: String,
    @SerialName("asset_id") val assetId: String = "",
) {
    val isText get() = kind == "text"
    val name get() = path.substringAfterLast('/')
    val directory get() = path.substringBeforeLast('/', "")
}

data class CloudWorkspaceFileDetail(
    val file: CloudWorkspaceFile,
    val content: String? = null,
    val attachment: CloudAttachment? = null,
)

data class CloudFileSave(
    val path: String,
    val content: String? = null,
    val assetId: String? = null,
    val original: CloudWorkspaceFile? = null,
) {
    val valid get() = validWorkspacePath(path) && (content == null || validWorkspaceText(content)) && when {
        original == null -> (content != null && assetId == null) || (content == null && !assetId.isNullOrBlank())
        else -> assetId == null && (content == null || original.isText) && (content != null || path != original.path)
    }
}

enum class FileDraftResult { Added, Full, Unavailable, Empty }

/** Bound to one authenticated workspace. The picker never receives credentials or starts a run. */
interface CloudWorkspaceFiles {
    val workspaceId: String
    val git: CloudWorkspaceGit? get() = null
    val runner: CloudWorkspaceRunner? get() = null
    val schedules: CloudSchedules? get() = null
    suspend fun list(): List<CloudWorkspaceFile>
    suspend fun read(id: String): CloudWorkspaceFileDetail
    suspend fun save(change: CloudFileSave): CloudWorkspaceFile
    suspend fun delete(file: CloudWorkspaceFile)
    suspend fun resources(query: String, offset: Int): CloudResourceListResult
    suspend fun upload(file: PromptAttachment): CloudAttachment
    suspend fun download(file: CloudWorkspaceFile): ByteArray
    fun attach(detail: CloudWorkspaceFileDetail): FileDraftResult
}

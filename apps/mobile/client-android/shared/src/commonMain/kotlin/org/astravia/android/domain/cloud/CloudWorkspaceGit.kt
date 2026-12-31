package org.astravia.android.domain.cloud

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

const val CLOUD_GIT_BUNDLE_TYPE = "application/x-git-bundle"
const val CLOUD_GIT_BUNDLE_NAME = "workspace.bundle"
internal const val CLOUD_GIT_BUNDLE_LIMIT = 30 * 1024 * 1024
internal val gitOid = Regex("[0-9a-f]{40}")

fun validCloudCommitMessage(message: String) = message.trim().let {
    it.codePointCount(0, it.length) in 1..200 && it.none(Char::isISOControl)
}

@Serializable
data class CloudGitChange(val path: String, val status: String) {
    init {
        require(validWorkspacePath(path) && status in setOf("added", "modified", "deleted"))
    }
}

@Serializable
data class CloudGitCommit(
    val oid: String,
    val parent: String,
    val sequence: Int,
    val message: String,
    @SerialName("created_at") val createdAt: Long,
    val changed: Int,
) {
    init {
        require(gitOid.matches(oid) && (parent.isEmpty() || gitOid.matches(parent)))
        require(sequence >= 1 && changed > 0 && validCloudCommitMessage(message))
    }
}

@Serializable
data class CloudGitStatus(
    val head: String,
    val snapshot: String,
    val changes: List<CloudGitChange>,
    @SerialName("excluded_assets") val excludedAssets: Int,
    val history: List<CloudGitCommit>,
    @SerialName("blocked_reason") val blockedReason: String? = null,
    @SerialName("blocked_path") val blockedPath: String? = null,
) {
    init {
        require(when (blockedReason) {
            null -> snapshot.isNotEmpty() && blockedPath == null
            "invalid_path" -> snapshot.isEmpty() && changes.isEmpty() && blockedPath != null && validWorkspacePath(blockedPath)
            "too_large" -> snapshot.isEmpty() && changes.isEmpty() && blockedPath == null
            else -> false
        })
        require(excludedAssets >= 0)
        require(head == history.firstOrNull()?.oid.orEmpty() && history.size <= 1000)
        require(changes.distinctBy { it.path }.size == changes.size)
    }
}

@Serializable
data class CloudGitCommitDetail(val commit: CloudGitCommit, val changes: List<CloudGitChange>) {
    init { require(changes.distinctBy { it.path }.size == commit.changed && changes.size == commit.changed) }
}

@Serializable
data class CloudGitChangeDetail(
    val path: String,
    val status: String,
    val before: String? = null,
    val after: String? = null,
) {
    init {
        require(validWorkspacePath(path))
        require(when (status) {
            "added" -> before == null && after != null
            "modified" -> before != null && after != null
            "deleted" -> before != null && after == null
            else -> false
        })
        require((before == null || validWorkspaceText(before)) && (after == null || validWorkspaceText(after)))
    }
}

/** All operations are scoped to a single workspace and the snapshot or commit the user reviewed. */
interface CloudWorkspaceGit {
    suspend fun status(): CloudGitStatus
    suspend fun history(oid: String): CloudGitCommitDetail
    suspend fun change(path: String, snapshot: String? = null, oid: String? = null): CloudGitChangeDetail
    suspend fun commit(snapshot: String, message: String): CloudGitCommit
    suspend fun bundle(head: String): ByteArray
}

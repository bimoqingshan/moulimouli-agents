package org.astravia.android.domain.work

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.astravia.android.domain.remote.RemoteApi
import org.astravia.android.domain.remote.RemoteSessionSummary
import org.astravia.android.domain.remote.protocol.RemoteRequestMethod

@Serializable
data class ManagedProject(val id: String, val name: String, val folder: String, val archived: Boolean)

@Serializable
enum class ProjectJobStatus {
    @SerialName("confirming") Confirming,
    @SerialName("running") Running,
    @SerialName("done") Done,
    @SerialName("declined") Declined,
    @SerialName("failed") Failed,
    @SerialName("cancelled") Cancelled,
}

@Serializable
enum class ProjectJobKind {
    @SerialName("clone") Clone,
    @SerialName("choose") Choose,
    @SerialName("import") Import,
    @SerialName("export") Export,
    @SerialName("pullRequest") PullRequest,
}

@Serializable
data class ProjectJob(
    val id: String,
    val kind: ProjectJobKind,
    val status: ProjectJobStatus,
    val name: String? = null,
    val missingSources: Int? = null,
) {
    val active: Boolean get() = status == ProjectJobStatus.Confirming || status == ProjectJobStatus.Running
}

@Serializable
data class ProjectCatalog(val version: String, val projects: List<ManagedProject>, val job: ProjectJob? = null)

@Serializable
data class GitFileChange(val path: String, val status: String, val canStage: Boolean, val canUnstage: Boolean)

@Serializable
data class ManagedWorktree(val id: String, val name: String, val snapshot: Boolean, val undoable: Boolean)

@Serializable
data class GitWorkspace(
    val version: String,
    val current: String?,
    val branches: List<String>,
    val dirty: Boolean,
    val hasHead: Boolean,
    val canCommit: Boolean,
    val truncated: Boolean,
    val changes: List<GitFileChange>,
    val worktrees: List<ManagedWorktree>,
    val job: ProjectJob? = null,
)

@Serializable
sealed interface ProjectChange {
    @Serializable @SerialName("create") data class Create(val name: String) : ProjectChange
    @Serializable @SerialName("open") data class Open(val name: String) : ProjectChange
    @Serializable @SerialName("clone") data class Clone(val url: String) : ProjectChange
    @Serializable @SerialName("cancelClone") data class CancelClone(val jobId: String) : ProjectChange
    @Serializable @SerialName("choose") data object Choose : ProjectChange
    @Serializable @SerialName("import") data object Import : ProjectChange
    @Serializable @SerialName("export") data class Export(val projectId: String) : ProjectChange
    @Serializable @SerialName("rename") data class Rename(val projectId: String, val name: String) : ProjectChange
    @Serializable @SerialName("archive") data class Archive(val projectId: String) : ProjectChange
    @Serializable @SerialName("unarchive") data class Unarchive(val projectId: String) : ProjectChange
    @Serializable @SerialName("remove") data class Remove(val projectId: String) : ProjectChange
    @Serializable @SerialName("chat") data class Chat(val projectId: String) : ProjectChange
}

@Serializable
sealed interface GitChange {
    @Serializable @SerialName("checkout") data class Checkout(val branch: String) : GitChange
    @Serializable @SerialName("branch") data class Branch(val branch: String) : GitChange
    @Serializable @SerialName("worktree") data class Worktree(val branch: String) : GitChange
    @Serializable @SerialName("pullRequest") data class PullRequest(val number: Int) : GitChange
    @Serializable @SerialName("stage") data class Stage(val path: String) : GitChange
    @Serializable @SerialName("unstage") data class Unstage(val path: String) : GitChange
    @Serializable @SerialName("preview") data class Preview(val path: String) : GitChange
    @Serializable @SerialName("commit") data class Commit(val message: String) : GitChange
    @Serializable @SerialName("chat") data class Chat(val worktreeId: String) : GitChange
    @Serializable @SerialName("apply") data class Apply(val worktreeId: String) : GitChange
    @Serializable @SerialName("undo") data class Undo(val worktreeId: String) : GitChange
    @Serializable @SerialName("restore") data class Restore(val worktreeId: String) : GitChange
}

enum class ProjectIssue(val code: String) {
    Busy("busy"), Conflict("conflict"), Dirty("dirty"), Exists("exists"), Missing("missing"),
    Invalid("invalid"), NotRepo("notRepo"), Unavailable("unavailable"), Failed("failed"),
}

sealed interface ProjectResult {
    data class Catalog(val value: ProjectCatalog) : ProjectResult
    data class Git(val value: GitWorkspace) : ProjectResult
    data class Preview(val diff: GitFileDiff) : ProjectResult
    data class Session(val value: RemoteSessionSummary) : ProjectResult
    data class Applied(val applied: Int, val unresolved: Int) : ProjectResult
    data object Saved : ProjectResult
    data object Pending : ProjectResult
    data class Problem(val issue: ProjectIssue) : ProjectResult
}

private val projectJson = Json { classDiscriminator = "action"; ignoreUnknownKeys = true }

sealed class ProjectRequest(val method: RemoteRequestMethod) {
    data object Catalog : ProjectRequest(RemoteRequestMethod.ProjectCatalog)
    data class Manage(val version: String, val action: ProjectChange) : ProjectRequest(RemoteRequestMethod.ProjectManage)
    data class Git(val projectId: String) : ProjectRequest(RemoteRequestMethod.ProjectGitBranches)
    data class Change(val projectId: String, val version: String, val action: GitChange) : ProjectRequest(RemoteRequestMethod.ProjectGitChange)

    internal fun payload(): JsonObject? = when (this) {
        Catalog -> null
        is Git -> buildJsonObject { put("projectId", projectId) }
        is Manage -> buildJsonObject {
            put("version", version)
            projectJson.encodeToJsonElement(action).jsonObject.forEach { (key, value) -> put(key, value) }
        }
        is Change -> buildJsonObject {
            put("projectId", projectId)
            put("version", version)
            projectJson.encodeToJsonElement(action).jsonObject.forEach { (key, value) -> put(key, value) }
        }
    }

    internal fun read(value: JsonElement?): ProjectResult {
        val failed = ProjectResult.Problem(ProjectIssue.Failed)
        val body = value as? JsonObject ?: return failed
        val status = (body["status"] as? JsonPrimitive)?.takeIf { it.isString }?.content
        ProjectIssue.entries.find { it.code == status }?.let { return ProjectResult.Problem(it) }
        when (this) {
            Catalog -> {
                val data = projectJson.decodeFromJsonElement<ProjectCatalog>(body)
                if (data.version.isEmpty() || data.projects.any { it.id.isEmpty() || it.name.isEmpty() } ||
                    data.projects.distinctBy { it.id }.size != data.projects.size
                ) return failed
                return ProjectResult.Catalog(data)
            }
            is Git -> {
                if (status != "ready") return failed
                val data = projectJson.decodeFromJsonElement<GitWorkspace>(body["git"] ?: return failed)
                if (data.version.isEmpty() || data.worktrees.distinctBy { it.id }.size != data.worktrees.size ||
                    data.changes.distinctBy { it.path }.size != data.changes.size || data.branches.distinct().size != data.branches.size
                ) return failed
                return ProjectResult.Git(data)
            }
            is Manage -> when (action) {
                is ProjectChange.Chat -> Unit
                is ProjectChange.Clone, ProjectChange.Choose, ProjectChange.Import, is ProjectChange.Export ->
                    return if (status == "pending") ProjectResult.Pending else failed
                else -> return if (status == "saved") ProjectResult.Saved else failed
            }
            is Change -> when (action) {
                is GitChange.Chat -> Unit
                is GitChange.PullRequest -> return if (status == "pending") ProjectResult.Pending else failed
                is GitChange.Preview -> {
                    if (status != "preview") return failed
                    return ProjectResult.Preview(FileChanges.diff(body["diff"], action.path))
                }
                is GitChange.Apply -> {
                    if (status != "applied") return failed
                    fun count(key: String) = (body[key] as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull?.takeIf { it >= 0 }
                    return ProjectResult.Applied(count("applied") ?: return failed, count("unresolved") ?: return failed)
                }
                else -> return if (status == "saved") ProjectResult.Saved else failed
            }
        }
        if (status != "session") return failed
        return ProjectResult.Session(RemoteApi.readSessionSummary(body["session"]) ?: return failed)
    }
}

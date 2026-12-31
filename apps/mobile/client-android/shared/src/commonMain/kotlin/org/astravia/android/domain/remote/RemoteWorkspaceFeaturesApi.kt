package org.astravia.android.domain.remote

import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.doubleOrNull

// ---- Session Activity ----

data class RemotePlanSnapshot(
    val content: String,
    val status: String = "pending-review",
    val pendingRequestId: String? = null,
    val permissionMode: String? = null,
)

data class RemoteGitStatusEntry(
    val path: String,
    val status: String,
)

data class RemoteGitStatusResponse(
    val isRepo: Boolean = false,
    val branch: String? = null,
    val entries: List<RemoteGitStatusEntry> = emptyList(),
    val truncated: Boolean = false,
)

data class RemoteTodoItem(
    val id: String,
    val content: String,
    val status: String = "pending",
    val activeForm: String? = null,
)

data class RemoteBackgroundTask(
    val id: String,
    val kind: String = "bash",
    val title: String,
    val status: String = "running",
    val detail: String? = null,
)

data class RemoteSessionActivitySnapshot(
    val plan: RemotePlanSnapshot? = null,
    val permissionMode: String? = null,
    val todos: List<RemoteTodoItem> = emptyList(),
    val backgroundTasks: List<RemoteBackgroundTask> = emptyList(),
)

// ---- Knowledge Base ----

sealed interface KnowledgeRecordResult {
    data object Empty : KnowledgeRecordResult
    data object Failed : KnowledgeRecordResult

    data class Record(
        val id: String,
        val updatedAt: Long,
        val newerId: String?,
        val olderId: String?,
        val truncated: Boolean,
        val items: List<Item>,
    ) : KnowledgeRecordResult

    enum class Kind { Reply, Tool, Auth, Billing, Rate, Context, Model, Network, Timeout, Aborted, Error }
    data class Item(val kind: Kind, val text: String)
}

data class RemoteKnowledgeBase(
    val id: String,
    val name: String,
    val isDefault: Boolean = false,
    val updatedAt: Long = 0L,
    val fileCount: Int = 0,
)

data class RemoteKnowledgeEntry(
    val id: String,
    val name: String,
    val type: String = "file",
    val size: Long = 0L,
    val childCount: Int = 0,
    val status: String? = null,
    val hasWiki: Boolean = false,
    val revision: String? = null,
) {
    val isDirectory: Boolean
        get() = type == "directory"
}

data class RemoteKnowledgeListResponse(
    val processing: Boolean = false,
    val bases: List<RemoteKnowledgeBase> = emptyList(),
)

data class RemoteKnowledgeReadResponse(
    val name: String,
    val mimeType: String = "application/octet-stream",
    val dataBase64: String = "",
    val size: Int = 0,
    val isWiki: Boolean = false,
) {
    @OptIn(ExperimentalEncodingApi::class)
    fun decodeBytes(): ByteArray? =
        if (dataBase64.isEmpty()) ByteArray(0) else runCatching { Base64.decode(dataBase64) }.getOrNull()
}

// ---- Agent Teams ----

data class TeamDeleteImpact(
    val teamId: String,
    val teamRevision: Long,
    val teamName: String,
    val deletesTeam: Boolean,
    val nextLeaderName: String?,
)

data class RemoteAgentProfileSummary(
    val id: String,
    val name: String,
    val role: String = "",
    val description: String = "",
    val modelKey: String? = null,
    val libraryHandle: String? = null,
    val editableRevision: Long? = null,
    val deleteImpact: List<TeamDeleteImpact>? = null,
)

data class RemoteTeamMemberSummary(
    val id: String,
    val handle: String,
    val name: String,
    val role: String = "",
    val isLeader: Boolean = false,
    val bindingKind: String? = null,
    val responsibility: String? = null,
)

data class RemoteTeamSummary(
    val id: String,
    val name: String,
    val description: String = "",
    val leaderMemberId: String = "",
    val members: List<RemoteTeamMemberSummary> = emptyList(),
    val maxAutomaticRetries: Int? = null,
    val editableRevision: Long? = null,
)

data class RemoteTeamSessionSummary(
    val id: String,
    val teamId: String,
    val teamName: String = "",
    val title: String = "",
    val coordinationSessionPath: String = "",
    val updatedAt: Long = 0L,
)

data class RemoteTeamMessage(
    val id: String,
    val role: String = "assistant",
    val senderId: String? = null,
    val senderName: String? = null,
    val attachmentNames: List<String> = emptyList(),
    val content: String = "",
    val timestamp: Long = 0L,
)

data class RemoteTeamActivity(
    val memberId: String,
    val memberName: String,
    val status: String = "idle",
    val detail: String? = null,
)

data class RemoteTeamSessionSnapshot(
    val session: RemoteTeamSessionSummary,
    val messages: List<RemoteTeamMessage> = emptyList(),
    val activities: List<RemoteTeamActivity> = emptyList(),
)

data class RemoteTeamCatalogResponse(
    val agents: List<RemoteAgentProfileSummary> = emptyList(),
    val teams: List<RemoteTeamSummary> = emptyList(),
    val sessions: List<RemoteTeamSessionSummary> = emptyList(),
)

// ---- Batch Tasks ----

enum class BatchCreationResult { Created, NameTaken, Failed }

val RemoteProjectSummary.canBeBatchSource: Boolean
    get() = !isConversation && !cwd.startsWith("ssh://", ignoreCase = true)

data class RemoteBatchCreateRequest(
    val name: String,
    val prompt: String,
    val folders: List<String>,
    val concurrency: Int,
    val fullAccess: Boolean,
    val configuration: RemoteBatchConfiguration? = null,
    val inheritAccess: Boolean = false,
) {
    val nameIsValid: Boolean
        get() = name.isNotBlank() && name.trim() !in listOf(".", "..") &&
            name.trim().none { it.isISOControl() || it in "/\\:" }

    fun isValid(projects: List<RemoteProjectSummary>, editing: Boolean = false): Boolean {
        val available = projects.filter { it.canBeBatchSource }.mapTo(mutableSetOf()) { it.cwd }
        val fieldsValid = if (editing) configuration != null else nameIsValid && folders.isNotEmpty() && !inheritAccess
        return fieldsValid && configuration?.valid != false && prompt.isNotBlank() && concurrency in 1..64 &&
            folders.distinct().size == folders.size && folders.all { it in available }
    }

    fun toJson(editing: RemoteBatchProjectSummary? = null) = buildJsonObject {
        if (editing == null) {
            put("name", name.trim())
        } else {
            put("projectId", editing.id)
            put("updatedAt", editing.updatedAt)
        }
        put("prompt", prompt.trim())
        put("folders", JsonArray(folders.map(::JsonPrimitive)))
        put("concurrency", concurrency)
        put("executionMode", if (inheritAccess) "inherit" else if (fullAccess) "full-access" else "sandbox")
        configuration?.let { put("configuration", it.toJson()) }
    }
}

data class RemoteBatchTaskItem(
    val id: String,
    val name: String,
    val status: String = "pending",
    val error: String? = null,
    val sessionId: String? = null,
    val updatedAt: Long = 0L,
)

data class RemoteBatchProjectSummary(
    val id: String,
    val name: String,
    val prompt: String = "",
    val concurrency: Int = 1,
    val executionMode: String? = null,
    val total: Int = 0,
    val completed: Int = 0,
    val running: Int = 0,
    val failed: Int = 0,
    val pending: Int = 0,
    val paused: Int = 0,
    val updatedAt: Long = 0L,
    val tasks: List<RemoteBatchTaskItem> = emptyList(),
)

// ---- Archived Sessions ----

data class RemoteArchivedSession(
    val id: String,
    val path: String,
    val title: String,
    val projectCwd: String = "",
    val projectName: String = "",
    val archivedAt: Long = 0L,
)

// ---- Parsers ----

object RemoteWorkspaceFeaturesApi {
    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotEmpty() }

    private fun JsonObject.rawStr(key: String): String =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty()

    private fun JsonObject.num(key: String): Double? =
        (this[key] as? JsonPrimitive)?.takeUnless { it.isString }?.doubleOrNull

    private fun JsonObject.flag(key: String): Boolean =
        (this[key] as? JsonPrimitive)?.takeUnless { it.isString }?.booleanOrNull == true

    private fun JsonObject?.arr(key: String): JsonArray =
        this?.get(key) as? JsonArray ?: JsonArray(emptyList())

    fun readSessionActivity(value: JsonElement?): RemoteSessionActivitySnapshot {
        val obj = value as? JsonObject ?: return RemoteSessionActivitySnapshot()
        val planObj = obj["plan"] as? JsonObject
        val plan =
            planObj?.let { p ->
                val content = p.rawStr("content")
                val reqId = p.str("pendingRequestId")
                if (content.isEmpty() && reqId == null) {
                    null
                } else {
                    RemotePlanSnapshot(
                        content = content,
                        status = p.str("status") ?: "pending-review",
                        pendingRequestId = reqId,
                        permissionMode = p.str("permissionMode"),
                    )
                }
            }
        val todos =
            obj.arr("todos").mapNotNull { el ->
                val t = el as? JsonObject ?: return@mapNotNull null
                val content = t.str("content") ?: return@mapNotNull null
                RemoteTodoItem(
                    id = t.str("id") ?: content,
                    content = content,
                    status = t.str("status") ?: "pending",
                    activeForm = t.str("activeForm"),
                )
            }
        val tasks =
            obj.arr("backgroundTasks").mapNotNull { el ->
                val b = el as? JsonObject ?: return@mapNotNull null
                val id = b.str("id") ?: return@mapNotNull null
                val title = b.str("title") ?: return@mapNotNull null
                RemoteBackgroundTask(
                    id = id,
                    kind = b.str("kind") ?: "bash",
                    title = title,
                    status = b.str("status") ?: "running",
                    detail = b.str("detail"),
                )
            }
        return RemoteSessionActivitySnapshot(
            plan = plan,
            permissionMode = obj.str("permissionMode"),
            todos = todos,
            backgroundTasks = tasks,
        )
    }

    fun readGitStatus(value: JsonElement?): RemoteGitStatusResponse {
        val obj = value as? JsonObject ?: return RemoteGitStatusResponse()
        val entries =
            obj.arr("entries").mapNotNull { el ->
                val e = el as? JsonObject ?: return@mapNotNull null
                val path = e.str("path") ?: return@mapNotNull null
                val status = e.str("status") ?: return@mapNotNull null
                RemoteGitStatusEntry(path = path, status = status)
            }
        return RemoteGitStatusResponse(
            isRepo = obj.flag("isRepo"),
            truncated = obj.flag("truncated"),
            branch = obj.str("branch"),
            entries = entries,
        )
    }

    private val recordId = Regex("[a-f0-9]{24}")

    fun readKnowledgeRecord(value: JsonElement?, requested: String?): KnowledgeRecordResult {
        val invalid = KnowledgeRecordResult.Failed
        val raw = (value as? JsonObject)?.get("record") ?: return invalid
        if (raw === JsonNull && requested == null) return KnowledgeRecordResult.Empty
        val row = raw as? JsonObject ?: return invalid
        val id = row.str("id")?.takeIf(recordId::matches) ?: return invalid
        if (requested != null && id != requested) return invalid
        for (key in listOf("olderId", "newerId")) {
            if (key in row && row.str(key)?.matches(recordId) != true) return invalid
        }
        val time = (row["updatedAt"] as? JsonPrimitive)?.takeUnless { it.isString }?.longOrNull
            ?.takeIf { it in 0..8_640_000_000_000_000L } ?: return invalid
        val truncated = (row["truncated"] as? JsonPrimitive)?.takeUnless { it.isString }?.booleanOrNull ?: return invalid
        val entries = row["items"] as? JsonArray ?: return invalid
        if (entries.size > 64) return invalid
        val items = entries.map { item ->
            val obj = item as? JsonObject ?: return invalid
            val kind = KnowledgeRecordResult.Kind.entries.find { it.name.lowercase() == obj.str("kind") } ?: return invalid
            val text = (obj["text"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return invalid
            if (text.length > 2001) return invalid
            KnowledgeRecordResult.Item(kind, text)
        }
        return KnowledgeRecordResult.Record(id, time, row.str("newerId"), row.str("olderId"), truncated, items)
    }

    fun readKnowledgeList(value: JsonElement?): RemoteKnowledgeListResponse {
        val obj = value as? JsonObject ?: return RemoteKnowledgeListResponse()
        val bases =
            obj.arr("bases").mapNotNull { el ->
                val b = el as? JsonObject ?: return@mapNotNull null
                val id = b.str("id") ?: return@mapNotNull null
                RemoteKnowledgeBase(
                    id = id,
                    name = b.str("name") ?: id,
                    isDefault = b.flag("isDefault"),
                    updatedAt = b.num("updatedAt")?.toLong() ?: 0L,
                    fileCount = b.num("fileCount")?.toInt() ?: 0,
                )
            }
        return RemoteKnowledgeListResponse(processing = obj.flag("processing"), bases = bases)
    }

    fun readKnowledgeDir(value: JsonElement?): List<RemoteKnowledgeEntry> =
        (value as? JsonObject).arr("entries").mapNotNull { el ->
            val e = el as? JsonObject ?: return@mapNotNull null
            val id = e.str("id") ?: return@mapNotNull null
            RemoteKnowledgeEntry(
                id = id,
                name = e.str("name") ?: id,
                type = e.str("type") ?: "file",
                size = e.num("size")?.toLong() ?: 0L,
                childCount = e.num("childCount")?.toInt() ?: 0,
                status = e.str("status"),
                hasWiki = e.flag("hasWiki"),
                revision = e.str("revision")?.takeIf { it.length == 64 && it.all { c -> c in '0'..'9' || c in 'a'..'f' } },
            )
        }

    fun readKnowledgeDirectory(value: JsonElement?, kbId: String, relPath: String): List<RemoteKnowledgeEntry>? {
        val response = value as? JsonObject ?: return null
        if (response["kbId"] != JsonPrimitive(kbId) || response["relPath"] != JsonPrimitive(relPath)) return null
        val entries = response["entries"] as? JsonArray ?: return null
        return readKnowledgeDir(response).takeIf { rows -> rows.map { it.id }.toSet().size == entries.size }
    }

    fun readKnowledgeFile(value: JsonElement?): RemoteKnowledgeReadResponse? {
        val obj = value as? JsonObject ?: return null
        val name = obj.str("name") ?: return null
        return RemoteKnowledgeReadResponse(
            name = name,
            mimeType = obj.str("mimeType") ?: "application/octet-stream",
            dataBase64 = obj.rawStr("dataBase64"),
            size = obj.num("size")?.toInt() ?: 0,
            isWiki = obj.flag("isWiki"),
        )
    }

    fun readSessionAgents(value: JsonElement?): List<RemoteAgentProfileSummary>? {
        val raw = (value as? JsonObject)?.get("agents") as? JsonArray ?: return null
        val agents = readTeamCatalog(value).agents
        if (agents.size != raw.size || agents.map { it.id }.toSet().size != agents.size ||
            agents.any { it.libraryHandle.isNullOrBlank() || it.name.isBlank() }
        ) return null
        return agents
    }

    private fun deleteImpact(value: JsonElement?): List<TeamDeleteImpact>? {
        val rows = value as? JsonArray ?: return null
        return rows.map { element ->
            val row = element as? JsonObject ?: return null
            TeamDeleteImpact(
                teamId = row.str("teamId") ?: return null,
                teamRevision = (row["teamRevision"] as? JsonPrimitive)?.longOrNull ?: return null,
                teamName = row.str("teamName") ?: return null,
                deletesTeam = (row["deletesTeam"] as? JsonPrimitive)?.booleanOrNull ?: return null,
                nextLeaderName = row.str("nextLeaderName"),
            )
        }
    }

    fun readTeamCatalog(value: JsonElement?): RemoteTeamCatalogResponse {
        val obj = value as? JsonObject ?: return RemoteTeamCatalogResponse()
        val agents =
            obj.arr("agents").mapNotNull { el ->
                val a = el as? JsonObject ?: return@mapNotNull null
                val id = a.str("id") ?: return@mapNotNull null
                RemoteAgentProfileSummary(
                    id = id,
                    name = a.str("name") ?: id,
                    role = a.rawStr("role"),
                    description = a.rawStr("description"),
                    modelKey = a.str("modelKey"),
                    libraryHandle = a.str("libraryHandle"),
                    editableRevision = (a["editableRevision"] as? JsonPrimitive)?.longOrNull,
                    deleteImpact = deleteImpact(a["deleteImpact"]),
                )
            }
        val teams =
            obj.arr("teams").mapNotNull { el ->
                val t = el as? JsonObject ?: return@mapNotNull null
                val id = t.str("id") ?: return@mapNotNull null
                val members =
                    t.arr("members").mapNotNull { mEl ->
                        val m = mEl as? JsonObject ?: return@mapNotNull null
                        val mid = m.str("id") ?: return@mapNotNull null
                        RemoteTeamMemberSummary(
                            id = mid,
                            handle = m.str("handle") ?: mid,
                            name = m.str("name") ?: mid,
                            role = m.rawStr("role"),
                            isLeader = m.flag("isLeader"),
                            bindingKind = m.str("bindingKind"),
                            responsibility = (m["responsibility"] as? JsonPrimitive)?.takeIf { it.isString }?.content,
                        )
                    }
                RemoteTeamSummary(
                    id = id,
                    name = t.str("name") ?: id,
                    description = t.rawStr("description"),
                    leaderMemberId = t.rawStr("leaderMemberId"),
                    maxAutomaticRetries = (t["maxAutomaticRetries"] as? JsonPrimitive)?.longOrNull?.takeIf { it in 0L..10L }?.toInt(),
                    members = members,
                    editableRevision = t.num("editableRevision")
                        ?.takeIf { it.isFinite() && it % 1 == 0.0 && members.size == t.arr("members").size }
                        ?.toLong(),
                )
            }
        val sessions =
            obj.arr("sessions").mapNotNull { el ->
                val s = el as? JsonObject ?: return@mapNotNull null
                val id = s.str("id") ?: return@mapNotNull null
                val teamId = s.str("teamId") ?: return@mapNotNull null
                RemoteTeamSessionSummary(
                    id = id,
                    teamId = teamId,
                    teamName = s.rawStr("teamName"),
                    title = s.rawStr("title"),
                    coordinationSessionPath = s.rawStr("coordinationSessionPath"),
                    updatedAt = s.num("updatedAt")?.toLong() ?: 0L,
                )
            }
        return RemoteTeamCatalogResponse(agents = agents, teams = teams, sessions = sessions)
    }

    fun readTeamSessionSnapshot(value: JsonElement?): RemoteTeamSessionSnapshot? {
        val obj = value as? JsonObject ?: return null
        val s = obj["session"] as? JsonObject ?: return null
        val id = s.str("id") ?: return null
        val teamId = s.str("teamId") ?: return null
        val session =
            RemoteTeamSessionSummary(
                id = id,
                teamId = teamId,
                teamName = s.rawStr("teamName"),
                title = s.rawStr("title"),
                coordinationSessionPath = s.rawStr("coordinationSessionPath"),
                updatedAt = s.num("updatedAt")?.toLong() ?: 0L,
            )
        val messages =
            obj.arr("messages").mapNotNull { el ->
                val m = el as? JsonObject ?: return@mapNotNull null
                val mid = m.str("id") ?: return@mapNotNull null
                RemoteTeamMessage(
                    id = mid,
                    role = m.str("role") ?: "assistant",
                    senderId = m.str("senderId"),
                    senderName = m.str("senderName"),
                    attachmentNames = m.arr("attachmentNames").mapNotNull { (it as? JsonPrimitive)?.takeIf { name -> name.isString }?.content },
                    content = m.rawStr("content"),
                    timestamp = m.num("timestamp")?.toLong() ?: 0L,
                )
            }
        val activities =
            obj.arr("activities").mapNotNull { el ->
                val a = el as? JsonObject ?: return@mapNotNull null
                val mid = a.str("memberId") ?: return@mapNotNull null
                RemoteTeamActivity(
                    memberId = mid,
                    memberName = a.str("memberName") ?: mid,
                    status = a.str("status") ?: "idle",
                    detail = a.str("detail"),
                )
            }
        return RemoteTeamSessionSnapshot(session = session, messages = messages, activities = activities)
    }

    fun readBatchProjects(value: JsonElement?): List<RemoteBatchProjectSummary> =
        (value as? JsonObject).arr("projects").mapNotNull { el ->
            val p = el as? JsonObject ?: return@mapNotNull null
            val id = p.str("id") ?: return@mapNotNull null
            val tasks =
                p.arr("tasks").mapNotNull { tEl ->
                    val t = tEl as? JsonObject ?: return@mapNotNull null
                    val tid = t.str("id") ?: return@mapNotNull null
                    RemoteBatchTaskItem(
                        id = tid,
                        name = t.str("name") ?: tid,
                        status = t.str("status") ?: "pending",
                        error = t.str("error"),
                        sessionId = t.str("sessionId"),
                        updatedAt = t.num("updatedAt")?.toLong() ?: 0L,
                    )
                }
            RemoteBatchProjectSummary(
                id = id,
                name = p.str("name") ?: id,
                prompt = p.rawStr("prompt"),
                concurrency = p.num("concurrency")?.toInt() ?: 1,
                executionMode = p.str("executionMode"),
                total = p.num("total")?.toInt() ?: tasks.size,
                completed = p.num("completed")?.toInt() ?: 0,
                running = p.num("running")?.toInt() ?: 0,
                failed = p.num("failed")?.toInt() ?: 0,
                pending = p.num("pending")?.toInt() ?: 0,
                paused = p.num("paused")?.toInt() ?: 0,
                updatedAt = p.num("updatedAt")?.toLong() ?: 0L,
                tasks = tasks,
            )
        }

    fun readArchivedSessions(value: JsonElement?): List<RemoteArchivedSession> =
        (value as? JsonObject).arr("sessions").mapNotNull { el ->
            val a = el as? JsonObject ?: return@mapNotNull null
            val path = a.str("path") ?: return@mapNotNull null
            RemoteArchivedSession(
                id = a.str("id") ?: path,
                path = path,
                title = a.str("title") ?: path,
                projectCwd = a.rawStr("projectCwd"),
                projectName = a.rawStr("projectName"),
                archivedAt = a.num("archivedAt")?.toLong() ?: 0L,
            )
        }
}

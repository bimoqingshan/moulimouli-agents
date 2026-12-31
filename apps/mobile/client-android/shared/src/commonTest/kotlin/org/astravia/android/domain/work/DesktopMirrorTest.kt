package org.astravia.android.domain.work

import com.russhwolf.settings.MapSettings
import kotlin.io.encoding.Base64
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import org.astravia.android.domain.remote.KnowledgeRecordResult
import org.astravia.android.domain.remote.RemoteFileEntry
import org.astravia.android.domain.remote.GoalAction
import org.astravia.android.domain.remote.GoalResult
import org.astravia.android.domain.remote.GoalStatus
import org.astravia.android.domain.remote.readGoalSnapshot
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import org.astravia.android.app.DesktopPush
import org.astravia.android.data.remote.MemorySessionCache
import org.astravia.android.domain.cloud.CloudChatStore
import org.astravia.android.domain.cloud.FakeCloudApi
import org.astravia.android.domain.remote.AttachmentKind
import org.astravia.android.domain.remote.BatchCreationResult
import org.astravia.android.domain.remote.BatchRecovery
import org.astravia.android.domain.remote.SearchFilters
import org.astravia.android.domain.remote.TagChange
import org.astravia.android.domain.remote.QueueAction
import org.astravia.android.domain.remote.RemoteApi
import org.astravia.android.domain.remote.AutomationChatResult
import org.astravia.android.domain.remote.AutomationStopResult
import org.astravia.android.domain.remote.RemoteAutomationModel
import org.astravia.android.domain.remote.RemoteAutomationPolicy
import org.astravia.android.domain.remote.AutomationPreview
import org.astravia.android.domain.remote.AutomationPreviewResult
import org.astravia.android.domain.remote.RemoteAutomationTiming
import org.astravia.android.domain.remote.RemoteSessionWorktree
import org.astravia.android.domain.remote.RemoteAutomationCreateRequest
import org.astravia.android.domain.remote.RemoteAutomationTask
import org.astravia.android.domain.remote.RemoteProjectSummary
import org.astravia.android.domain.remote.RemoteBatchCreateRequest
import org.astravia.android.domain.remote.RemoteInputState
import org.astravia.android.domain.remote.RemotePush
import org.astravia.android.domain.remote.RemoteQuestionAnswer
import org.astravia.android.domain.remote.RemoteSessionStatus
import org.astravia.android.domain.remote.TeamMembersDraft
import org.astravia.android.domain.remote.TeamChange
import org.astravia.android.domain.remote.AgentProfileDraft
import org.astravia.android.domain.remote.ToolCard
import org.astravia.android.domain.remote.ToolCardStatus
import org.astravia.android.domain.remote.TranscriptAttachment
import org.astravia.android.domain.remote.TranscriptAttachmentKind
import org.astravia.android.domain.remote.TranscriptItem
import org.astravia.android.domain.remote.WorkspaceSaveResult
import org.astravia.android.domain.remote.RemoteTeamMessageMention
import org.astravia.android.domain.remote.canEditMembers
import org.astravia.android.domain.remote.link.DesktopLink
import org.astravia.android.domain.remote.link.LinkSnapshot
import org.astravia.android.domain.remote.link.LinkStatus
import org.astravia.android.domain.remote.pairing.PairingStore
import org.astravia.android.domain.remote.pairing.SettingsSecretStore
import org.astravia.android.domain.remote.protocol.RemoteCrypto
import org.astravia.android.domain.remote.protocol.RemoteErrorCode
import org.astravia.android.domain.remote.protocol.RemoteEventName
import org.astravia.android.domain.remote.protocol.RemoteRequestMethod

/**
 * End to end over the fake desktop: pairing, the session list, prompting with
 * streamed replies, answering a question, and what survives a relaunch.
 */
class DesktopMirrorTest {
    private class Device(
        val settings: MapSettings = MapSettings(),
        val secrets: MapSettings = MapSettings(),
        val cache: MemorySessionCache = MemorySessionCache(),
        var turnEnds: Int = 0,
    )

    private fun TestScope.mirror(desktop: FakeDesktop, device: Device = Device(), legacyIdentity: String? = null): DesktopMirror =
        DesktopMirror(
            MirrorPlatform(
                settings = device.settings,
                secrets = SettingsSecretStore(device.secrets),
                cache = device.cache,
                createTransport = desktop.createTransport,
                deviceName = "Pixel",
                now = { testScheduler.currentTime },
                onTurnEnd = { device.turnEnds += 1 },
                legacyIdentitySecret = legacyIdentity,
            ),
            backgroundScope,
        ).also { it.start() }

    private fun session(id: String, title: String, updatedAt: Long, cwd: String = "/conv", live: Boolean = false): JsonObject =
        buildJsonObject {
            put("id", id)
            put("projectCwd", cwd)
            put("projectName", if (cwd == "/conv") "对话" else "astravia")
            put("title", title)
            put("preview", "上周的")
            put("updatedAt", updatedAt)
            put("status", "completed")
            put("live", live)
        }

    /** Answers like the real desktop for the requests these tests make. */
    private fun TestScope.scriptedDesktop(moreSessions: List<JsonObject> = emptyList()): FakeDesktop {
        val desktop = FakeDesktop(backgroundScope)
        val sessions = (listOf(session("s1", "整理周报", 1_000)) + moreSessions).toMutableList()
        var uploads = 0
        var modelKey = "anthropic/claude-fable-5-1"
        var thinkingLevel = "off"
        desktop.handler = { request ->
            val payload = request.payload as? JsonObject
            val sid = request.sessionId
            when (request.method) {
                RemoteRequestMethod.SessionUpload -> {
                    uploads += 1
                    respond(request.requestId, buildJsonObject { put("uploadId", "up-$uploads") })
                }
                RemoteRequestMethod.ModelList ->
                    if (sid == "old-desktop") {
                        fail(request.requestId, RemoteErrorCode.InvalidFrame, "unknown method")
                    } else {
                        respond(
                            request.requestId,
                            buildJsonObject {
                                putJsonArray("models") {
                                    add(model("anthropic/claude-fable-5-1", "Claude Fable 5.1", "anthropic", listOf("off", "low", "medium", "high")))
                                    add(model("zai/glm-5", "GLM 5", "zai", listOf("none", "high", "max")))
                                }
                            },
                        )
                    }
                RemoteRequestMethod.SessionConfigure -> {
                    modelKey = payload?.get("modelKey")?.jsonPrimitive?.content ?: modelKey
                    thinkingLevel = payload?.get("thinkingLevel")?.jsonPrimitive?.content ?: thinkingLevel
                    respond(
                        request.requestId,
                        buildJsonObject {
                            putJsonObject("state") {
                                put("status", "idle")
                                put("modelKey", modelKey)
                                put("thinkingLevel", thinkingLevel)
                            }
                        },
                    )
                }
                RemoteRequestMethod.SessionList -> respond(request.requestId, buildJsonObject { put("sessions", JsonArray(sessions)) })
                RemoteRequestMethod.SessionRename, RemoteRequestMethod.SessionPin -> {
                    val index = sessions.indexOfFirst { it["id"]?.jsonPrimitive?.content == sid }
                    if (index < 0) {
                        fail(request.requestId, RemoteErrorCode.NotFound, "Desktop session was not found")
                    } else {
                        val fields = sessions[index].toMutableMap()
                        payload?.get("title")?.let { fields["title"] = it }
                        payload?.get("pinned")?.jsonPrimitive?.booleanOrNull?.let { fields["pinnedAt"] = if (it) JsonPrimitive(9_000) else JsonNull }
                        sessions[index] = JsonObject(fields)
                        respond(request.requestId, buildJsonObject { put("session", sessions[index]) })
                    }
                }
                RemoteRequestMethod.SessionDelete -> {
                    sessions.removeAll { it["id"]?.jsonPrimitive?.content == sid }
                    respond(request.requestId, buildJsonObject { put("deleted", true) })
                }
                RemoteRequestMethod.ProjectList ->
                    respond(
                        request.requestId,
                        buildJsonObject {
                            putJsonArray("projects") {
                                add(project("/conv", "对话", "conversation"))
                                add(project("/code/astravia", "astravia", "project"))
                            }
                        },
                    )
                RemoteRequestMethod.SessionCreate -> {
                    val cwd = payload?.get("projectCwd")?.jsonPrimitive?.content ?: "/conv"
                    val created = session("s2", "", 2_000, cwd, live = true)
                    sessions.add(0, created)
                    respond(request.requestId, buildJsonObject { put("session", created) })
                }
                RemoteRequestMethod.SessionOpen ->
                    respond(request.requestId, buildJsonObject { putJsonObject("state") { put("status", "idle") } })
                RemoteRequestMethod.SessionHistory ->
                    respond(
                        request.requestId,
                        buildJsonObject {
                            putJsonArray("entries") {
                                add(
                                    buildJsonObject {
                                        put("kind", "user")
                                        put("id", "u1")
                                        put("text", "旧问题")
                                        put("at", 1)
                                    },
                                )
                            }
                            putJsonObject("state") { put("status", "idle") }
                        },
                    )
                RemoteRequestMethod.SessionPrompt -> {
                    respond(request.requestId, buildJsonObject { put("accepted", true) })
                    val text = payload?.get("text")?.jsonPrimitive?.content.orEmpty()
                    emit(RemoteEventName.SessionMessage, buildJsonObject { put("kind", "user"); put("text", text); put("at", 5) }, sid)
                    emit(
                        RemoteEventName.SessionTool,
                        buildJsonObject {
                            put("toolCallId", "t1")
                            put("toolName", "web_search")
                            put("phase", "completed")
                            put("args", """{"q":"周报"}""")
                        },
                        sid,
                    )
                    emit(RemoteEventName.SessionMessage, buildJsonObject { put("kind", "assistant_delta"); put("text", "好的，") }, sid)
                    emit(RemoteEventName.SessionMessage, buildJsonObject { put("kind", "assistant_delta"); put("text", "已完成") }, sid)
                    emit(
                        RemoteEventName.SessionInput,
                        buildJsonObject {
                            put("kind", "question")
                            putJsonObject("request") {
                                put("requestId", "q1")
                                putJsonArray("questions") {
                                    add(
                                        buildJsonObject {
                                            put("question", "要发邮件吗？")
                                            put("header", "确认")
                                            putJsonArray("options") {
                                                add(buildJsonObject { put("label", "发"); put("description", "") })
                                                add(buildJsonObject { put("label", "不发"); put("description", "") })
                                            }
                                        },
                                    )
                                }
                            }
                        },
                        sid,
                    )
                }
                RemoteRequestMethod.SessionRespond -> {
                    // The turn can end before the answer's own reply reaches the phone.
                    emit(RemoteEventName.SessionMessage, buildJsonObject { put("kind", "turn_end"); put("at", 9) }, sid)
                    emit(RemoteEventName.SessionState, buildJsonObject { put("status", "completed") }, sid)
                    delay(50)
                    respond(request.requestId, buildJsonObject { put("responded", true) })
                }
                else -> respond(request.requestId, buildJsonObject {})
            }
        }
        return desktop
    }

    private fun model(key: String, name: String, provider: String, levels: List<String>): JsonElement =
        buildJsonObject {
            put("key", key)
            put("name", name)
            put("provider", provider)
            put("thinkingLevels", buildJsonArray { levels.forEach { add(JsonPrimitive(it)) } })
            put("supportsImage", provider == "anthropic")
        }

    @Test
    fun createsInspectsAndMovesAFileThenRejectsStaleAndUnconfirmedChanges() = runTest {
        val desktop = scriptedDesktop()
        val scripted = desktop.handler
        val version = "c".repeat(64)
        val entry = RemoteFileEntry("notes.md", "notes.md", false, 0, 1.5)
        desktop.handler = { request ->
            if (request.method != RemoteRequestMethod.FileManage) {
                scripted(request)
            } else {
                val args = request.payload as JsonObject
                val reply = when (args["action"]?.jsonPrimitive?.content) {
                    "createFile" -> buildJsonObject { put("status", "changed"); put("path", "notes.md") }
                    "inspect" -> buildJsonObject { put("status", "ready"); put("version", version); put("count", 1); put("bytes", 0) }
                    "move" -> buildJsonObject { put("status", "changed"); put("path", "docs/notes.md") }
                    "copy" -> buildJsonObject { put("status", "exists") }
                    "trash" -> buildJsonObject { put("status", "conflict") }
                    else -> error("Unexpected change")
                }
                respond(request.requestId, reply)
            }
        }
        val mirror = mirror(desktop)
        assertTrue(mirror.pairWithCode(desktop.invite()))
        assertTrue(eventually { mirror.state.value.online })
        fun permissions(manage: Boolean) = buildJsonObject {
            put("deviceName", "PC")
            put("fileRead", true)
            put("fileWrite", true)
            put("fileManagement", manage)
        }
        fun calls() = desktop.requests.filter { it.method == RemoteRequestMethod.FileManage }
        val create = FileCommand.Create("", "notes.md", false)
        assertEquals(FileManagementResult.Problem.Permission, mirror.manageFile("s1", create))
        desktop.emit(RemoteEventName.DeviceStatus, permissions(true))
        assertTrue(eventually { mirror.state.value.link.desktop?.fileManagement == true })
        assertEquals(FileManagementResult.Problem.Unavailable, mirror.manageFile("s1", create.copy(name = "../x")))
        assertTrue(calls().isEmpty())
        assertEquals(FileManagementResult.Changed("notes.md"), mirror.manageFile("s1", create))
        assertEquals(buildJsonObject { put("action", "createFile"); put("directory", ""); put("name", "notes.md") }, calls().last().payload)
        val checked = mirror.manageFile("s1", FileCommand.Inspect(entry)) as FileManagementResult.Ready
        assertEquals(1L, checked.count)
        assertEquals(buildJsonObject {
            put("action", "inspect"); put("path", "notes.md"); put("isDirectory", false); put("size", 0); put("modifiedAt", 1.5)
        }, calls().last().payload)
        val move = FileCommand.Move(checked, "docs")
        assertEquals(FileManagementResult.Problem.Unavailable, mirror.manageFile("s2", move))
        assertEquals(FileManagementResult.Problem.Unavailable, mirror.manageFile("s1", FileCommand.Trash(checked, false)))
        assertEquals(2, calls().size)
        assertEquals(FileManagementResult.Problem.Exists, mirror.manageFile("s1", FileCommand.Copy(checked, "docs", "taken.md")))
        assertEquals(FileManagementResult.Changed("docs/notes.md"), mirror.manageFile("s1", move))
        assertEquals(buildJsonObject {
            put("action", "move"); put("path", "notes.md"); put("isDirectory", false); put("version", version); put("directory", "docs")
        }, calls().last().payload)
        assertEquals(FileManagementResult.Problem.Conflict, mirror.manageFile("s1", FileCommand.Trash(checked, true)))
        assertEquals(JsonPrimitive(true), (calls().last().payload as JsonObject)["confirmed"])
        desktop.emit(RemoteEventName.DeviceStatus, permissions(false))
        assertTrue(eventually { mirror.state.value.link.desktop?.fileManagement == false })
        assertEquals(FileManagementResult.Problem.Permission, mirror.manageFile("s1", create))
        assertEquals(5, calls().size)
        mirror.unpair()
    }

    @Test
    fun setsAndResumesAGoalOnANewSessionAndKeepsTheLatestDesktopUpdate() = runTest {
        val desktop = scriptedDesktop()
        val scripted = desktop.handler
        fun goal(status: String) = buildJsonObject {
            put("goalId", "g")
            put("objective", "Ship docs")
            put("status", status)
            put("tokensUsed", 15)
            put("timeUsedSeconds", 2.5)
            put("continuationCount", 1)
        }
        desktop.handler = { request ->
            if (request.method == RemoteRequestMethod.SessionGoal) {
                val action = (request.payload as JsonObject)["action"]?.jsonPrimitive?.content
                val next = when (action) {
                    "read" -> JsonNull
                    "start" -> goal("active")
                    "pause" -> goal("paused")
                    "resume" -> {
                        emit(RemoteEventName.SessionState, buildJsonObject { put("status", "idle"); put("goal", goal("blocked")) }, "s2")
                        goal("active")
                    }
                    "clear" -> goal("complete")
                    else -> error("Unexpected action")
                }
                respond(request.requestId, buildJsonObject {
                    put("status", if (action == "clear") "conflict" else "ok")
                    put("goal", next)
                })
            } else scripted(request)
        }
        val mirror = mirror(desktop)
        assertTrue(mirror.pairWithCode(desktop.invite()))
        assertTrue(eventually { mirror.state.value.online })
        assertNull(mirror.startSession("Ship docs", asGoal = true))
        assertEquals(GoalResult.Failed, mirror.sessionGoal("s1", GoalAction.Read))
        assertTrue(desktop.requests.none { it.method == RemoteRequestMethod.SessionGoal })
        desktop.emit(RemoteEventName.DeviceStatus, buildJsonObject { put("deviceName", "Desk"); put("goalMode", true) })
        assertTrue(eventually { mirror.state.value.link.desktop?.goalMode == true })
        mirror.openSession("s1")
        assertTrue(eventually { mirror.state.value.transcript("s1").goalSnapshot != null })
        val local = assertNotNull(mirror.startSession("  Ship docs ", asGoal = true))
        assertTrue(eventually { mirror.state.value.resolve(local) == "s2" && local !in mirror.state.value.startingSessions })
        fun current() = mirror.state.value.transcript("s2")
        fun lastRequest() = desktop.requests.last { it.method == RemoteRequestMethod.SessionGoal }.payload
        assertTrue(current().items.isEmpty())
        assertTrue(desktop.requests.none { it.method == RemoteRequestMethod.SessionPrompt })
        assertEquals(buildJsonObject { put("action", "start"); put("objective", "Ship docs") }, lastRequest())
        val active = assertNotNull(current().goalSnapshot?.goal)
        assertEquals(15L, active.tokensUsed)
        assertEquals(2.5, active.timeUsedSeconds)
        assertEquals(GoalResult.Ok, mirror.sessionGoal(local, GoalAction.Pause(active)))
        assertEquals(buildJsonObject { put("action", "pause"); put("goalId", "g"); put("status", "active") }, lastRequest())
        val paused = assertNotNull(current().goalSnapshot?.goal)
        assertEquals(GoalStatus.Paused, paused.status)
        assertEquals(GoalResult.Ok, mirror.sessionGoal(local, GoalAction.Resume(paused)))
        assertTrue(eventually { current().goalSnapshot?.goal?.status == GoalStatus.Blocked })
        val blocked = assertNotNull(current().goalSnapshot?.goal)
        assertEquals(GoalResult.Conflict, mirror.sessionGoal(local, GoalAction.Clear(blocked)))
        assertEquals(GoalStatus.Complete, current().goalSnapshot?.goal?.status)
        desktop.emit(RemoteEventName.SessionState, buildJsonObject { put("status", "running") }, "s2")
        assertTrue(eventually { current().sessionState.status == RemoteSessionStatus.Running })
        assertEquals(GoalStatus.Complete, current().goalSnapshot?.goal?.status)
        desktop.emit(RemoteEventName.SessionState, buildJsonObject { put("status", "idle"); put("goal", JsonNull) }, "s2")
        assertTrue(eventually { current().goalSnapshot?.goal == null })
        assertNull(readGoalSnapshot(goal("unknown")))
        assertFalse(PromptDraft(text = "中".repeat(16001)).canStartGoal)
        mirror.unpair()
    }

    @Test
    fun picksLocalProjectReferencesAndKeepsARejectedPromptOutOfTheTranscript() = runTest {
        val desktop = scriptedDesktop()
        val scripted = desktop.handler
        val folder = buildJsonObject { put("id", "dir"); put("path", "Docs"); put("isDirectory", true) }
        val file = buildJsonObject { put("id", "file"); put("path", "Docs/A b.md"); put("isDirectory", false) }
        val page = buildJsonObject { put("entries", JsonArray(listOf(folder, file))); put("hasMore", true) }
        desktop.handler = { request ->
            when (request.method) {
                RemoteRequestMethod.FileReferences -> respond(request.requestId, page)
                RemoteRequestMethod.SessionPrompt -> {
                    if ((request.payload as? JsonObject)?.get("text") == JsonPrimitive("stale")) {
                        fail(request.requestId, RemoteErrorCode.FileChanged, "changed")
                    } else {
                        respond(request.requestId, buildJsonObject { put("accepted", true) })
                    }
                }
                else -> scripted(request)
            }
        }
        val mirror = mirror(desktop)
        assertTrue(mirror.pairWithCode(desktop.invite()))
        assertTrue(eventually { mirror.state.value.online })
        val project = ProjectReferenceScope.Project("/work")
        assertNull(mirror.fileReferences(project, ""))
        assertTrue(desktop.requests.none { it.method == RemoteRequestMethod.FileReferences })
        desktop.emit(RemoteEventName.DeviceStatus, buildJsonObject {
            put("deviceName", "Desk")
            put("fileReferences", true)
            put("sessionQueue", true)
        })
        assertTrue(eventually { mirror.state.value.link.desktop?.fileReferences == true })
        val preview = mirror.fileReferences(project, "")
        val selection = assertNotNull(mirror.fileReferences(ProjectReferenceScope.Session("s1"), "Docs"))
        assertEquals(preview, selection)
        val queries = desktop.requests.filter { it.method == RemoteRequestMethod.FileReferences }
        assertEquals(buildJsonObject { put("query", ""); put("projectCwd", "/work") }, queries.first().payload)
        assertEquals("s1", queries.last().sessionId)
        assertEquals(buildJsonObject { put("query", "Docs") }, queries.last().payload)
        val draft = PromptDraft(text = "review").toggleReference(selection.entries[0]).toggleReference(selection.entries[1]).toggleReference(selection.entries[0])
        val before = mirror.state.value.transcript("s1")
        assertNull(mirror.sendPrompt("s1", "stale", references = draft.references))
        assertEquals(MirrorError.StaleReference, mirror.state.value.lastError)
        assertEquals(before.items, mirror.state.value.transcript("s1").items)
        assertEquals(before.sessionState.status, mirror.state.value.transcript("s1").sessionState.status)
        assertEquals("s1", mirror.sendPrompt("s1", draft.promptText, references = draft.references))
        fun lastPrompt() = desktop.requests.last { it.method == RemoteRequestMethod.SessionPrompt }.payload as JsonObject
        assertEquals(JsonArray(listOf(file)), lastPrompt()["references"])
        assertNull(lastPrompt()["attachments"])
        assertTrue(mirror.followUp("s1", draft.copy(text = "later").toggleReference(selection.entries[0])))
        assertEquals(JsonPrimitive("followUp"), lastPrompt()["streamingBehavior"])
        assertEquals(JsonArray(listOf(file, folder)), lastPrompt()["references"])
        assertNull(readProjectReferences(Json.parseToJsonElement(page.toString().replace("Docs/A", "../A"))))
        mirror.unpair()
    }

    private fun project(cwd: String, name: String, kind: String): JsonElement =
        buildJsonObject {
            put("cwd", cwd)
            put("name", name)
            put("kind", kind)
            put("sessionCount", 1)
        }

    private fun methods(desktop: FakeDesktop, vararg of: RemoteRequestMethod): List<RemoteRequestMethod> =
        desktop.requests.map { it.method }.filter { it in of }

    @Test
    fun workspacesComeWithTheProjectListSurviveARelaunchAndSteerWhereASessionStarts() =
        runTest {
            val desktop = scriptedDesktop()
            val answerProjects = desktop.handler
            desktop.handler = { request ->
                if (request.method == RemoteRequestMethod.ProjectList) {
                    respond(
                        request.requestId,
                        buildJsonObject {
                            putJsonArray("projects") {
                                add(project("/conv", "对话", "conversation"))
                                add(project("/code/astravia", "astravia", "project"))
                            }
                            putJsonArray("spaces") {
                                add(
                                    buildJsonObject {
                                        put("id", "work")
                                        put("name", "Work")
                                        putJsonObject("icon") {
                                            put("kind", "solar")
                                            put("value", "code")
                                        }
                                    },
                                )
                            }
                        },
                    )
                } else {
                    answerProjects(request)
                }
            }
            val device = Device()
            val mirror = mirror(desktop, device)
            assertTrue(mirror.pairWithCode(desktop.invite()))
            assertTrue(eventually { mirror.state.value.projects.isNotEmpty() })
            assertEquals(listOf("work"), mirror.state.value.spaces.map { it.id })
            assertTrue(mirror.state.value.workspaces.hasCustom)

            assertEquals("s2", mirror.sendPrompt(null, "写日报", place = ProjectScope.Conversations("work")))
            val create = desktop.requests.last { it.method == RemoteRequestMethod.SessionCreate }
            assertEquals("work", (create.payload as JsonObject)["spaceId"]?.jsonPrimitive?.content)

            mirror.setActive(false)
            val relaunched = mirror(desktop, device)
            assertEquals(listOf("work"), relaunched.state.value.spaces.map { it.id }, "the workspaces survive a relaunch before the link is up")
        }

    @Test
    fun aSessionInTheMainWorkspaceSendsNoSpaceId() =
        runTest {
            val desktop = scriptedDesktop()
            val mirror = mirror(desktop, Device())
            assertTrue(mirror.pairWithCode(desktop.invite()))
            assertTrue(eventually { mirror.state.value.online })
            assertEquals("s2", mirror.sendPrompt(null, "你好"))
            assertNull(desktop.requests.last { it.method == RemoteRequestMethod.SessionCreate }.payload)
        }

    @Test
    fun opensAndRefreshesMaterialsOnlyMessagesWithoutRestoringReplacedOrRemovedFiles() =
        runTest {
            val desktop = scriptedDesktop()
            val fallback = desktop.handler
            var entries = """{"kind":"user","id":"u1","text":"","at":1,"materials":[{"kind":"image"},{"kind":"directory","name":"docs"}]}"""
            desktop.handler = { request ->
                if (request.method == RemoteRequestMethod.SessionHistory && request.sessionId == "s1") {
                    respond(request.requestId, Json.parseToJsonElement("""{"entries":[$entries],"state":{"status":"idle"}}"""))
                } else fallback(this, request)
            }
            val mirror = mirror(desktop)
            assertTrue(mirror.pairWithCode(desktop.invite()))
            assertTrue(eventually { mirror.state.value.sessions.isNotEmpty() })
            fun users() = ChatTurns.build(mirror.state.value.transcript("s1").items).filterIsInstance<ChatBlock.User>()

            mirror.openSession("s1")
            assertEquals("", users().single().text)
            assertEquals(
                listOf(TranscriptAttachment(TranscriptAttachmentKind.Image, ""), TranscriptAttachment(TranscriptAttachmentKind.Directory, "docs")),
                users().single().attachments,
            )
            desktop.emit(RemoteEventName.SessionMessage, Json.parseToJsonElement(
                """{"kind":"user","text":"review","at":2,"materials":[{"kind":"reference","name":"app.kt"}]}""",
            ) as JsonObject, "s1")
            assertTrue(eventually { users().size == 2 })
            assertEquals(listOf(TranscriptAttachment(TranscriptAttachmentKind.Reference, "app.kt")), users().last().attachments)

            entries = """
                {"kind":"user","id":"u1","text":"","at":1,"materials":[{"kind":"file","name":"replacement.md"}]},
                {"kind":"user","id":"u2","text":"review","at":2,"materials":[]}
            """
            mirror.openSession("s1")
            assertEquals(listOf(TranscriptAttachment(AttachmentKind.File, "replacement.md")), users().first().attachments)
            assertTrue(users().last().attachments.isEmpty())
        }

    @Test
    fun pagesTheListAndChatWithoutLosingLiveUpdatesOrDuplicatingTheBoundary() =
        runTest {
            val desktop = scriptedDesktop()
            val fallback = desktop.handler
            val paused = CompletableDeferred<Unit>()
            fun head(id: String) = buildJsonObject {
                put("sessions", JsonArray(listOf(session(id, id, 2000), session("s1", "Current", 1000))))
                put("hasMore", true)
            }
            fun entry(id: String) = buildJsonObject { put("id", id); put("kind", "user"); put("text", id) }
            desktop.handler = { request ->
                val before = (request.payload as? JsonObject)?.get("before")?.jsonPrimitive?.content
                when (request.method) {
                    RemoteRequestMethod.SessionList -> {
                        if (before == null) respond(request.requestId, head("new"))
                        else {
                            assertEquals("s1", before)
                            respond(request.requestId, buildJsonObject {
                                put("sessions", JsonArray(listOf(session("s1", "Old title", 1000), session("s2", "Older", 10))))
                                put("hasMore", false)
                            })
                        }
                    }
                    RemoteRequestMethod.SessionHistory -> {
                        if (before != null) {
                            assertEquals("m2", before)
                            paused.await()
                        }
                        respond(request.requestId, buildJsonObject {
                            put("entries", JsonArray(if (before == null) listOf(entry("m2")) else listOf(entry("m1"), entry("m2"))))
                            put("hasMore", before == null)
                            putJsonObject("state") { put("status", "idle") }
                        })
                    }
                    RemoteRequestMethod.SessionPlanRespond -> {
                        assertEquals("s1", request.sessionId)
                        val data = request.payload as JsonObject
                        assertEquals(JsonPrimitive("review-1"), data["requestId"])
                        assertEquals(JsonPrimitive("revise"), data["decision"])
                        assertEquals(JsonPrimitive("Add tests"), data["feedback"])
                        respond(request.requestId, buildJsonObject { put("responded", true) })
                        emit(RemoteEventName.SessionState, buildJsonObject { put("status", "running") }, "s1")
                    }
                    else -> fallback(this, request)
                }
            }
            val mirror = mirror(desktop)
            assertTrue(mirror.pairWithCode(desktop.invite()))
            assertTrue(eventually { mirror.state.value.nextSessionsBefore == "s1" })
            mirror.loadMoreSessions()
            assertEquals("Current", mirror.state.value.session("s1")?.title)
            assertNull(mirror.state.value.nextSessionsBefore)
            desktop.emit(RemoteEventName.SessionList, head("latest"))
            assertTrue(eventually { mirror.state.value.sessions.map { it.id } == listOf("latest", "s1", "s2") })
            assertNull(mirror.state.value.nextSessionsBefore)
            desktop.emit(RemoteEventName.SessionList, buildJsonObject {
                put("sessions", JsonArray(listOf(session("unseen", "Pinned", 3000))))
                put("hasMore", true)
            })
            assertTrue(eventually { mirror.state.value.nextSessionsBefore == "unseen" })
            assertEquals(listOf("unseen", "latest", "s1", "s2"), mirror.state.value.sessions.map { it.id })
            mirror.openSession("s1")
            assertEquals("m2", mirror.state.value.transcript("s1").olderBefore)
            val loading = async { mirror.loadOlderHistory("s1") }
            assertTrue(eventually { mirror.state.value.transcript("s1").loadingOlder })
            mirror.loadOlderHistory("s1")
            desktop.emit(RemoteEventName.SessionMessage, buildJsonObject { put("kind", "assistant_delta"); put("text", "live") }, "s1")
            desktop.emit(RemoteEventName.SessionState, buildJsonObject { put("status", "waiting_input"); put("pendingPlanReview", true) }, "s1")
            assertTrue(eventually { mirror.state.value.session("s1")?.pendingPlanReview == true })
            paused.complete(Unit)
            loading.await()
            val chat = mirror.state.value.transcript("s1")
            assertEquals(listOf("m1", "m2"), chat.items.filterIsInstance<TranscriptItem.User>().map { it.id })
            assertEquals("live", (chat.items.last() as TranscriptItem.Assistant).turn.text)
            assertTrue(chat.sessionState.pendingPlanReview)
            assertNull(chat.olderBefore)
            assertFalse(chat.loadingOlder)
            desktop.emit(RemoteEventName.DeviceStatus, buildJsonObject { put("deviceName", "Desk"); put("activity", true) })
            assertTrue(eventually { mirror.state.value.link.desktop?.activity == true })
            assertTrue(mirror.respondToPlanReview("s1", "review-1", "revise", "Add tests"))
            assertTrue(eventually { mirror.state.value.session("s1")?.pendingPlanReview == false })
        }

    @Test
    fun manualRefreshRechecksOlderRowsAtomicallyAndYieldsToNewerDesktopEvents() =
        runTest {
            val desktop = scriptedDesktop()
            val fallback = desktop.handler
            var older = listOf("removed", "keep")
            var pause = false
            val waiting = CompletableDeferred<Unit>()
            val resume = CompletableDeferred<Unit>()
            val cursors = mutableListOf<String?>()
            fun page(ids: List<String>, more: Boolean) = buildJsonObject {
                put("sessions", JsonArray(ids.map { session(it, it, 100) }))
                put("hasMore", more)
            }
            desktop.handler = { request ->
                if (request.method != RemoteRequestMethod.SessionList) {
                    fallback(this, request)
                } else {
                    val cursor = (request.payload as JsonObject)["before"]?.jsonPrimitive?.content
                    cursors += cursor
                    if (cursor == null) {
                        respond(request.requestId, page(listOf("head"), true))
                    } else {
                        assertEquals("head", cursor)
                        if (pause) {
                            waiting.complete(Unit)
                            resume.await()
                        }
                        respond(request.requestId, page(older, false))
                    }
                }
            }
            val mirror = mirror(desktop)
            assertTrue(mirror.pairWithCode(desktop.invite()))
            assertTrue(eventually { mirror.state.value.nextSessionsBefore == "head" })
            mirror.loadMoreSessions()
            older = listOf("head", "keep")
            cursors.clear()
            mirror.refreshSessions()
            assertEquals(listOf<String?>(null), cursors)
            assertEquals(listOf("head", "removed", "keep"), mirror.state.value.sessions.map { it.id })
            mirror.refreshSessions(reloadOlder = true)
            assertEquals(listOf(null, null, "head"), cursors)
            assertEquals(listOf("head", "keep"), mirror.state.value.sessions.map { it.id })
            assertNull(mirror.state.value.nextSessionsBefore)

            pause = true
            older = listOf("stale")
            val refreshing = async { mirror.refreshSessions(reloadOlder = true) }
            assertTrue(eventually { waiting.isCompleted })
            assertEquals(listOf("head", "keep"), mirror.state.value.sessions.map { it.id })
            desktop.emit(RemoteEventName.SessionList, page(listOf("pushed"), true))
            assertTrue(eventually { mirror.state.value.sessions.first().id == "pushed" })
            resume.complete(Unit)
            refreshing.await()
            assertEquals(listOf("pushed", "head", "keep"), mirror.state.value.sessions.map { it.id })
        }

    @Test
    fun labelsAChatThenFiltersAndPagesOnTheSameComputer() = runTest {
        val desktop = scriptedDesktop()
        val fallback = desktop.handler
        val requests = mutableListOf<JsonObject>()
        desktop.handler = { request ->
            when (request.method) {
                RemoteRequestMethod.SessionTags -> {
                    assertEquals("s1", request.sessionId)
                    val change = request.payload as JsonObject
                    requests.add(change)
                    respond(request.requestId, buildJsonObject {
                        put("version", "catalog")
                        putJsonArray("tags") {
                            if (change["action"] != JsonPrimitive("list")) add(buildJsonObject {
                                put("id", "tag")
                                put("name", "Review")
                                put("color", "#ff5f57")
                                put("assigned", true)
                            })
                        }
                    })
                }
                RemoteRequestMethod.SessionSearch -> {
                    val payload = request.payload as JsonObject
                    requests.add(payload)
                    val first = payload["before"] == null
                    respond(request.requestId, buildJsonObject {
                        putJsonArray("results") { add(buildJsonObject {
                            put("session", session(if (first) "first" else "older", "Match", 12))
                            put("snippet", "")
                        }) }
                        put("hasMore", first)
                    })
                }
                else -> fallback(this, request)
            }
        }
        val mirror = mirror(desktop)
        assertTrue(mirror.pairWithCode(desktop.invite()))
        val key = assertNotNull(mirror.state.value.desktop?.desktopIdentityKey)
        assertNull(mirror.sessionTags(key, "s1", TagChange.List))
        desktop.emit(RemoteEventName.DeviceStatus, buildJsonObject {
            put("deviceName", "Desk")
            put("sessionSearch", true)
            put("sessionTags", true)
            put("advancedSearch", true)
        })
        assertTrue(eventually { mirror.state.value.link.desktop?.advancedSearch == true })
        assertNull(mirror.sessionTags("previous", "s1", TagChange.List))
        val catalog = assertNotNull(mirror.sessionTags(key, "s1", TagChange.List))
        val save = TagChange.Save(catalog.version, null, " Review ", "#ff5f57")
        val tag = assertNotNull(mirror.sessionTags(key, "s1", save)).tags.single()
        assertTrue(tag.assigned)
        assertEquals(JsonPrimitive("Review"), requests.last()["name"])
        val filters = SearchFilters("project", "/work", 10, 20, tag.id)
        assertNull(mirror.searchSessions("", key, filters.copy(modifiedBefore = 10)))
        val first = assertNotNull(mirror.searchSessions("", key, filters))
        assertTrue(first.hasMore)
        val page = assertNotNull(mirror.searchSessions("", key, filters, first.results.single().session.id))
        assertEquals("older", page.results.single().session.id)
        assertEquals(buildJsonObject {
            put("query", "")
            put("limit", 50)
            put("sourceKind", "project")
            put("projectCwd", "/work")
            put("modifiedFrom", 10)
            put("modifiedBefore", 20)
            put("tagId", "tag")
            put("before", "first")
        }, requests.last())
        assertEquals(4, requests.size)
    }

    @Test
    fun desktopSearchFindsAnUnpagedChatWithoutChangingTheDrawerOrLeakingAcrossConnections() =
        runTest {
            val desktop = scriptedDesktop()
            val fallback = desktop.handler
            val older = session("old", "Older discussion", 10)
            val waiting = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            desktop.handler = { request ->
                when (request.method) {
                    RemoteRequestMethod.SessionSearch -> {
                        val payload = request.payload as JsonObject
                        assertEquals(JsonPrimitive(50), payload["limit"])
                        if (payload["query"] == JsonPrimitive("pending")) {
                            waiting.complete(Unit)
                            release.await()
                        } else {
                            assertEquals(JsonPrimitive("report"), payload["query"])
                        }
                        respond(request.requestId, buildJsonObject {
                            putJsonArray("results") {
                                add(buildJsonObject { put("session", older); put("snippet", "report body") })
                                add(buildJsonObject { put("session", older); put("snippet", "duplicate") })
                            }
                            put("hasMore", true)
                        })
                    }
                    RemoteRequestMethod.SessionOpen -> respond(request.requestId, buildJsonObject { put("session", older) })
                    else -> fallback(this, request)
                }
            }
            val mirror = mirror(desktop)
            assertTrue(mirror.pairWithCode(desktop.invite()))
            assertTrue(eventually { mirror.state.value.sessions.isNotEmpty() })
            val key = assertNotNull(mirror.state.value.desktop?.desktopIdentityKey)
            assertNull(mirror.searchSessions("report", key))
            assertFalse(mirror.changeQueue("s1", QueueAction.List))
            desktop.emit(RemoteEventName.DeviceStatus, buildJsonObject { put("deviceName", "Desk"); put("sessionSearch", true) })
            assertTrue(eventually { mirror.state.value.searchDesktopId == key })
            assertNull(mirror.searchSessions("  ", key))
            assertNull(mirror.searchSessions("x".repeat(201), key))
            assertNull(mirror.searchSessions("report", "previous-device"))
            assertTrue(methods(desktop, RemoteRequestMethod.SessionSearch, RemoteRequestMethod.SessionQueue).isEmpty())
            val result = assertNotNull(mirror.searchSessions(" report ", key))
            assertEquals("report body", result.results.single().snippet)
            assertTrue(result.hasMore)
            val local = result.results.single().session.copy(title = "report")
            val merged = desktopSearchHits("report", listOf(local, local.copy(id = "other")), result)
            assertEquals(listOf("old", "other"), merged.map { it.session.id })
            assertEquals("report body", merged.first().snippet)
            val page = mirror.state.value.sessions
            mirror.openSession(merged.first().session.id)
            assertEquals("Older discussion", mirror.state.value.session("old")?.title)
            assertTrue(mirror.state.value.transcript("old").loaded)
            assertEquals(page, mirror.state.value.sessions)

            val stale = async { mirror.searchSessions("pending", key) }
            assertTrue(eventually { waiting.isCompleted })
            mirror.unpair()
            release.complete(Unit)
            assertNull(stale.await())
        }

    @Test
    fun checksHistoryDetailsWithoutRequiringThemOnOlderComputers() {
        fun read(status: String, details: String) = RemoteApi.readAutomationHistory(Json.parseToJsonElement(
            """{"records":[{"id":"run","startedAt":2,"status":"$status"$details}],"hasMore":false}""",
        ))?.records?.single()
        val old = checkNotNull(read("success", ""))
        assertNull(old.durationMs)
        assertNull(old.missedUntil)
        assertFalse(old.notificationFailed)
        for (v in listOf("-1", "2.5", "\"10\"", "9007199254740992")) {
            assertNull(read("success", ""","durationMs":$v"""))
        }
        assertNull(read("success", ""","notificationFailed":"true""""))
        assertNull(read("missed", ""","notificationFailed":true"""))
        assertNull(read("missed", ""","missedUntil":1"""))
        assertNull(read("failed", ""","missedUntil":3"""))
    }

    @Test
    fun changesTheRunTargetOnlyAfterNegotiationAndChecksProjectChatAndRevision() = runTest {
        val project = "/code/astravia"
        val eligible = JsonObject(session("docs", "Report", 4, project) + ("canBindAutomation" to JsonPrimitive(true)))
        val desktop = scriptedDesktop(listOf(eligible))
        val fallback = desktop.handler
        val sent = mutableListOf<JsonObject>()
        var bound = "wrong"
        var mode = "same-session"
        var revision = 10
        var receiptProject = project
        desktop.handler = { request ->
            when (request.method) {
                RemoteRequestMethod.AutomationRetarget -> {
                    val payload = request.payload as JsonObject
                    sent.add(payload)
                    assertEquals(if (payload["target"] == JsonPrimitive("existing")) "docs" else null, request.sessionId)
                    respond(request.requestId, buildJsonObject {
                        if (sent.size == 1) put("conflict", true)
                        else putJsonObject("task") {
                            put("id", "job"); put("name", "Daily"); put("updatedAt", revision)
                            put("targetMode", mode); put("projectCwd", receiptProject); put("agentProfileId", "writer")
                            if (bound.isNotEmpty()) put("boundSessionId", bound)
                        }
                    })
                }
                RemoteRequestMethod.AutomationUpdate -> error("must not silently fall back")
                else -> fallback(this, request)
            }
        }
        val mirror = mirror(desktop)
        assertTrue(mirror.pairWithCode(desktop.invite()))
        assertTrue(eventually { mirror.state.value.sessions.size == 2 })
        val task = RemoteAutomationTask("job", "Check", projectCwd = "/conv", scheduleKind = "daily",
            updatedAt = 9, targetMode = "new-session", agentProfileId = "writer")
        val draft = RemoteAutomationCreateRequest("Daily", "Update", projectCwd = project, boundSessionId = "docs", retarget = true)
        suspend fun advertise(enabled: Boolean) {
            desktop.emit(RemoteEventName.DeviceStatus, buildJsonObject {
                put("deviceName", "Desk"); put("automations", true); put("automationManagement", true)
                put("automationBinding", true); put("automationRetarget", enabled)
            })
        }
        advertise(false)
        assertTrue(eventually { mirror.state.value.link.desktop?.automationRetarget == false })
        assertFalse(mirror.createAutomation(draft))
        assertEquals(WorkspaceSaveResult.Failed, mirror.updateAutomation(task, draft))
        advertise(true)
        assertTrue(eventually { mirror.state.value.link.desktop?.automationRetarget == true })
        assertEquals(WorkspaceSaveResult.Failed, mirror.updateAutomation(task, draft.copy(boundSessionId = "gone")))
        assertTrue(sent.isEmpty())
        assertEquals(WorkspaceSaveResult.Conflict, mirror.updateAutomation(task, draft))
        assertEquals(JsonPrimitive("existing"), sent.first()["target"])
        assertNull(sent.first()["agentProfileId"])
        assertEquals(WorkspaceSaveResult.Failed, mirror.updateAutomation(task, draft))
        bound = "docs"
        receiptProject = "/other"
        assertEquals(WorkspaceSaveResult.Failed, mirror.updateAutomation(task, draft))
        receiptProject = project
        revision = 9
        assertEquals(WorkspaceSaveResult.Failed, mirror.updateAutomation(task, draft))
        revision = 10
        assertEquals(WorkspaceSaveResult.Saved, mirror.updateAutomation(task, draft))
        val fixed = task.copy(targetMode = "same-session", boundSessionId = "docs", updatedAt = 10)
        val createNew = draft.copy(boundSessionId = null, agentProfileId = "writer")
        bound = ""
        revision = 11
        assertEquals(WorkspaceSaveResult.Saved, mirror.updateAutomation(fixed, createNew.copy(dedicated = true)))
        assertEquals(JsonPrimitive("dedicated"), sent.last()["target"])
        mode = "new-session"
        assertEquals(WorkspaceSaveResult.Saved, mirror.updateAutomation(fixed, createNew))
        assertEquals(JsonPrimitive("fresh"), sent.last()["target"])
        mirror.unpair()
    }

    @Test
    fun readsOnlyTheSelectedProjectsHistoryAndRefreshesTiedRunsAcrossPages() = runTest {
        val desktop = scriptedDesktop()
        val fallback = desktop.handler
        val payloads = mutableListOf<JsonObject>()
        var ids = listOf("alpha", "beta")
        desktop.handler = { request ->
            if (request.method == RemoteRequestMethod.AutomationProjectHistory) {
                val payload = request.payload as JsonObject
                payloads += payload
                val index = payload["before"]?.jsonPrimitive?.content?.let { ids.indexOf(it) + 1 } ?: 0
                respond(request.requestId, buildJsonObject {
                    put("hasMore", index + 1 < ids.size)
                    putJsonArray("records") {
                        ids.getOrNull(index)?.let { id ->
                            add(buildJsonObject {
                                put("id", id); put("taskName", id); put("startedAt", 1000); put("status", "success")
                            })
                        }
                    }
                })
            } else fallback(this, request)
        }
        val mirror = mirror(desktop)
        assertTrue(mirror.pairWithCode(desktop.invite()))
        val source = AutomationHistorySource.Project("/conv")
        assertNull(mirror.automationHistory(source, null))
        assertTrue(payloads.isEmpty())
        desktop.emit(RemoteEventName.DeviceStatus, buildJsonObject {
            put("deviceName", "Desk"); put("automations", true); put("automationProjectHistory", true)
        })
        assertTrue(eventually { mirror.state.value.link.desktop?.automationProjectHistory == true })
        val list = AutomationHistoryList()
        suspend fun read(before: String?) = mirror.automationHistory(source, before)
        list.load(using = ::read)
        assertTrue(list.state.value.hasMore)
        list.load(older = true, using = ::read)
        assertEquals(listOf(
            buildJsonObject { put("projectCwd", "/conv") },
            buildJsonObject { put("projectCwd", "/conv"); put("before", "alpha") },
        ), payloads)
        assertEquals(ids, list.state.value.records.map { it.taskName })
        ids = listOf("latest") + ids
        list.load(using = ::read)
        assertEquals(ids, list.state.value.records.map { it.taskName })
        assertTrue(!list.state.value.hasMore && !list.state.value.failed)
        val unnamed = buildJsonObject {
            put("hasMore", false)
            putJsonArray("records") { add(buildJsonObject { put("id", "run"); put("status", "success"); put("startedAt", 10) }) }
        }
        assertNull(RemoteApi.readAutomationHistory(unnamed, project = true))
        assertEquals("run", RemoteApi.readAutomationHistory(unnamed)?.records?.single()?.id)
        mirror.unpair()
    }

    @Test
    fun watchesAutomationChangesOnlyOnSupportedDesktopsAndReconcilesHistoryPages() = runTest {
        val desktop = scriptedDesktop()
        val fallback = desktop.handler
        val watches = mutableListOf<JsonElement?>()
        var finished = false
        desktop.handler = { request ->
            when (request.method) {
                RemoteRequestMethod.AutomationList -> {
                    watches.add(request.payload)
                    respond(request.requestId, buildJsonObject {
                        putJsonArray("tasks") {
                            add(buildJsonObject { put("id", "report"); put("name", "Review"); put("running", !finished) })
                        }
                    })
                }
                RemoteRequestMethod.AutomationHistory -> {
                    val before = (request.payload as JsonObject)["before"]?.jsonPrimitive?.content
                    val index = when {
                        before == null && finished -> 3
                        before == "run" -> 1
                        else -> 2
                    }
                    respond(request.requestId, buildJsonObject {
                        put("hasMore", index != 1)
                        putJsonArray("records") {
                            add(buildJsonObject {
                                put("id", when (index) { 1 -> "old"; 2 -> "run"; else -> "next" })
                                put("status", if (index == 2 && !finished) "running" else "success")
                                put("startedAt", index)
                            })
                        }
                    })
                }
                else -> fallback(this, request)
            }
        }
        val mirror = mirror(desktop)
        assertTrue(mirror.pairWithCode(desktop.invite()))
        desktop.emit(RemoteEventName.DeviceStatus, buildJsonObject { put("deviceName", "Desk"); put("automations", true) })
        assertTrue(eventually { mirror.state.value.link.desktop?.automations == true })
        mirror.refreshAutomations()
        assertNull(watches.single())
        val status = buildJsonObject {
            put("deviceName", "Desk"); put("automations", true); put("automationManagement", true); put("automationEvents", true)
        }
        desktop.emit(RemoteEventName.DeviceStatus, status)
        assertTrue(eventually { mirror.state.value.link.desktop?.automationEvents == true })
        mirror.refreshAutomations()
        assertEquals(buildJsonObject { put("watch", true) }, watches.last())
        assertTrue(mirror.state.value.automations.single().running)
        val history = AutomationHistoryList()
        suspend fun load(before: String?) = mirror.automationHistory("report", before)
        history.load(using = ::load)
        history.load(older = true, using = ::load)
        assertEquals(listOf("run", "old"), history.state.value.records.map { it.id })
        val baseline = mirror.state.value.automationChanges
        finished = true
        desktop.emit(RemoteEventName.AutomationChanged)
        assertTrue(eventually { mirror.state.value.automationChanges > baseline })
        mirror.refreshAutomations()
        assertFalse(mirror.state.value.automations.single().running)
        history.load { before -> if (before == "run") null else load(before) }
        assertTrue(history.state.value.failed)
        assertEquals(listOf("run", "old"), history.state.value.records.map { it.id })
        history.load(using = ::load)
        assertEquals(listOf("next", "run", "old"), history.state.value.records.map { it.id })
        assertEquals("success", history.state.value.records[1].status)
        assertFalse(history.state.value.hasMore || history.state.value.failed)
        val changes = mirror.state.value.automationChanges
        desktop.emit(RemoteEventName.DeviceStatus, status)
        assertTrue(eventually { mirror.state.value.automationChanges > changes })
    }

    @Test
    fun opensAnOlderAutomationChatWithoutMovingTheSessionPage() = runTest {
        val desktop = scriptedDesktop()
        val fallback = desktop.handler
        val older = JsonObject(session("old", "Earlier report", 1) + ("canBindAutomation" to JsonPrimitive(true)))
        var receipt: JsonElement = JsonNull
        val lookup = mutableListOf<JsonElement?>()
        desktop.handler = { request ->
            when (request.method) {
                RemoteRequestMethod.AutomationLatest -> {
                    lookup.add(request.payload)
                    respond(request.requestId, buildJsonObject { put("session", receipt) })
                }
                RemoteRequestMethod.AutomationBind -> {
                    assertEquals("old", request.sessionId)
                    assertEquals(JsonPrimitive("/conv"), (request.payload as JsonObject)["projectCwd"])
                    respond(request.requestId, buildJsonObject {
                        putJsonObject("task") {
                            put("id", "next")
                            put("name", "Earlier report")
                            put("projectCwd", "/conv")
                            put("enabled", false)
                            put("targetMode", "same-session")
                            put("boundSessionId", "old")
                        }
                    })
                }
                RemoteRequestMethod.SessionOpen -> respond(request.requestId, buildJsonObject { put("session", older) })
                else -> fallback(this, request)
            }
        }
        val mirror = mirror(desktop)
        assertTrue(mirror.pairWithCode(desktop.invite()))
        assertTrue(eventually { mirror.state.value.sessions.isNotEmpty() })
        val task = RemoteAutomationTask("report", "Daily", lastRunAt = 100L, targetMode = "new-session")
        assertEquals(AutomationChatResult.Failed, mirror.latestAutomationSession(task))
        assertTrue(lookup.isEmpty())
        desktop.emit(RemoteEventName.DeviceStatus, buildJsonObject {
            put("deviceName", "Desk"); put("automations", true); put("automationLatest", true); put("automationBinding", true)
        })
        assertTrue(eventually { mirror.state.value.link.desktop?.automationLatest == true })
        assertEquals(AutomationChatResult.Unavailable, mirror.latestAutomationSession(task))
        receipt = buildJsonObject { put("title", "No ID") }
        assertEquals(AutomationChatResult.Failed, mirror.latestAutomationSession(task))
        receipt = older
        val bound = task.copy(targetMode = "same-session", boundSessionId = "other")
        assertEquals(AutomationChatResult.Unavailable, mirror.latestAutomationSession(bound))
        val page = mirror.state.value.sessions.map { it.id }
        assertEquals(AutomationChatResult.Available("old"), mirror.latestAutomationSession(task))
        assertEquals(buildJsonObject { put("id", "report") }, lookup.last())
        mirror.openSession("old")
        assertTrue(mirror.state.value.transcript("old").loaded)
        assertEquals("Earlier report", mirror.state.value.session("old")?.title)
        assertEquals(page, mirror.state.value.sessions.map { it.id })
        val chat = assertNotNull(mirror.state.value.session("old"))
        assertTrue(mirror.state.value.canSchedule(chat))
        val draft = RemoteAutomationCreateRequest(
            chat.title, "Review", projectCwd = chat.projectCwd, enabled = false, boundSessionId = chat.id,
        )
        assertTrue(mirror.createAutomation(draft))
        assertEquals(chat.id, mirror.state.value.automations.first().boundSessionId)
        assertEquals(page, mirror.state.value.sessions.map { it.id })
        mirror.unpair()
    }

    @Test
    fun createsADedicatedTaskOnlyWithSupportAndAMatchingUnboundReceipt() = runTest {
        val desktop = scriptedDesktop()
        val fallback = desktop.handler
        val project = "/code/astravia"
        var mode = "new-session"
        var receiptProject = project
        var bound: String? = null
        var writes = 0
        desktop.handler = { request ->
            when (request.method) {
                RemoteRequestMethod.AutomationDedicate -> {
                    writes++
                    assertNull(request.sessionId)
                    val fields = request.payload as JsonObject
                    assertNull(fields["sessionPath"])
                    assertNull(fields["dedicated"])
                    assertEquals(JsonPrimitive(project), fields["projectCwd"])
                    respond(request.requestId, buildJsonObject {
                        putJsonObject("task") {
                            put("id", "own")
                            put("name", "Report")
                            put("updatedAt", 5)
                            put("projectCwd", receiptProject)
                            put("targetMode", mode)
                            bound?.let { put("boundSessionId", it) }
                        }
                    })
                }
                RemoteRequestMethod.AutomationCreate, RemoteRequestMethod.AutomationBind -> error("Unexpected target")
                else -> fallback(this, request)
            }
        }
        val mirror = mirror(desktop)
        assertTrue(mirror.pairWithCode(desktop.invite()))
        mirror.refreshProjects()
        val draft = RemoteAutomationCreateRequest("Report", "Review", projectCwd = project, dedicated = true)
        assertFalse(mirror.createAutomation(draft))
        desktop.emit(RemoteEventName.DeviceStatus, buildJsonObject {
            put("deviceName", "Desk"); put("automations", true); put("automationDedicated", true)
        })
        assertTrue(eventually { mirror.state.value.link.desktop?.automationDedicated == true })
        assertFalse(mirror.createAutomation(draft.copy(boundSessionId = "old")))
        assertEquals(0, writes)
        assertFalse(mirror.createAutomation(draft))
        mode = "same-session"
        bound = "other"
        assertFalse(mirror.createAutomation(draft))
        bound = null
        receiptProject = "/other"
        assertFalse(mirror.createAutomation(draft))
        assertTrue(mirror.state.value.automations.none { it.id == "own" })
        receiptProject = project
        assertTrue(mirror.createAutomation(draft))
        val pending = mirror.state.value.automations.first()
        assertTrue(pending.awaitingSession)
        assertFalse(draft.isValid(mirror.state.value.projects, pending))
        assertEquals(4, writes)
        mirror.unpair()
    }

    @Test
    fun bindsOnlyTheSelectedProjectSessionAndChecksTheReceipt() = runTest {
        val project = "/code/astravia"
        val eligible = buildJsonObject {
            session("report", "Report", 4, project).forEach { (key, value) -> put(key, value) }
            put("canBindAutomation", true)
        }
        val desktop = scriptedDesktop(listOf(eligible))
        val fallback = desktop.handler
        var receipt = "other"
        val sent = mutableListOf<String?>()
        desktop.handler = { request ->
            when (request.method) {
                RemoteRequestMethod.AutomationBind -> {
                    sent.add(request.sessionId)
                    val payload = request.payload as JsonObject
                    assertEquals(JsonPrimitive(project), payload["projectCwd"])
                    assertFalse("sessionPath" in payload)
                    respond(request.requestId, buildJsonObject {
                        putJsonObject("task") {
                            put("id", "auto")
                            put("name", "Daily")
                            put("targetMode", "same-session")
                            put("projectCwd", project)
                            put("boundSessionId", receipt)
                            put("updatedAt", 1)
                        }
                    })
                }
                RemoteRequestMethod.AutomationCreate -> error("must not create an unrelated new chat")
                else -> fallback(this, request)
            }
        }
        val mirror = mirror(desktop)
        assertTrue(mirror.pairWithCode(desktop.invite()))
        assertTrue(eventually { mirror.state.value.projects.size == 2 && mirror.state.value.sessions.size == 2 })
        val request = RemoteAutomationCreateRequest("Daily", "Update", projectCwd = project, boundSessionId = "report")
        desktop.emit(RemoteEventName.DeviceStatus, buildJsonObject { put("deviceName", "Desk"); put("automations", true) })
        assertTrue(eventually { mirror.state.value.link.desktop?.automations == true })
        val chat = assertNotNull(mirror.state.value.session("report"))
        assertFalse(mirror.state.value.canSchedule(chat))
        assertFalse(mirror.createAutomation(request))
        desktop.emit(RemoteEventName.DeviceStatus, buildJsonObject {
            put("deviceName", "Desk")
            put("automations", true)
            put("automationBinding", true)
        })
        assertTrue(eventually { mirror.state.value.link.desktop?.automationBinding == true })
        val ready = mirror.state.value
        assertTrue(ready.canSchedule(chat))
        assertFalse(ready.copy(paired = false).canSchedule(chat))
        assertFalse(ready.copy(link = LinkSnapshot.Offline).canSchedule(chat))
        assertFalse(ready.canSchedule(chat.copy(projectCwd = "/removed")))
        assertFalse(ready.canSchedule(chat.copy(canBindAutomation = false)))
        assertFalse(ready.canSchedule(chat.copy(worktree = RemoteSessionWorktree(removed = true))))
        assertFalse(mirror.createAutomation(request.copy(projectCwd = null)))
        assertFalse(mirror.createAutomation(request.copy(projectCwd = "/conv")))
        assertFalse(mirror.createAutomation(request.copy(projectCwd = "/conv", boundSessionId = "s1")))
        assertTrue(sent.isEmpty())
        assertFalse(mirror.createAutomation(request), "a mismatched receipt is not a successful binding")
        assertTrue(mirror.state.value.automations.isEmpty())
        receipt = "report"
        assertTrue(mirror.createAutomation(request))
        assertEquals(listOf<String?>("report", "report"), sent)
        val saved = mirror.state.value.automations.single()
        assertEquals("report", saved.boundSessionId)
        assertEquals(null, request.updatePayload(saved, mirror.state.value.projects))
    }

    @Test
    fun createsPausedInOneRequestAndOnlyEnablesTheReviewedTask() = runTest {
        val desktop = scriptedDesktop()
        val fallback = desktop.handler
        var status: JsonPrimitive? = null
        var replyId = "quiet"
        val writes = mutableListOf<Pair<RemoteRequestMethod, JsonObject>>()
        desktop.handler = { request ->
            when (request.method) {
                RemoteRequestMethod.AutomationCreate, RemoteRequestMethod.AutomationToggle -> {
                    writes.add(request.method to (request.payload as JsonObject))
                    respond(request.requestId, buildJsonObject {
                        put("task", buildJsonObject {
                            put("id", replyId); put("name", "Review"); put("projectCwd", "/code/astravia")
                            status?.let { put("enabled", it) }
                        })
                    })
                }
                RemoteRequestMethod.AutomationList -> respond(request.requestId, buildJsonObject { putJsonArray("tasks") {} })
                else -> fallback(this, request)
            }
        }
        val mirror = mirror(desktop)
        assertTrue(mirror.pairWithCode(desktop.invite()))
        assertTrue(eventually { mirror.state.value.projects.size == 2 })
        desktop.emit(RemoteEventName.DeviceStatus, buildJsonObject { put("deviceName", "Desk"); put("automations", true) })
        assertTrue(eventually { mirror.state.value.link.desktop?.automations == true })
        val draft = RemoteAutomationCreateRequest("Review", "Read notes", projectCwd = "/code/astravia", enabled = false)
        for (value in listOf(null, JsonPrimitive("false"), JsonPrimitive(true))) {
            status = value
            assertFalse(mirror.createAutomation(draft))
            assertTrue(mirror.state.value.automations.isEmpty())
        }
        status = JsonPrimitive(false)
        assertTrue(mirror.createAutomation(draft))
        assertEquals(4, writes.size)
        assertTrue(writes.all { (method, body) -> method == RemoteRequestMethod.AutomationCreate && body["enabled"] == JsonPrimitive(false) })
        val created = mirror.state.value.automations.single()
        assertEquals(AutomationListFilter.Paused, created.listCategory)
        assertFalse(mirror.toggleAutomation(created.id, true))
        status = JsonPrimitive(true)
        replyId = "other"
        assertFalse(mirror.toggleAutomation(created.id, true))
        assertEquals(listOf(created), mirror.state.value.automations)
        replyId = created.id
        assertTrue(mirror.toggleAutomation(created.id, true))
        assertEquals(buildJsonObject { put("id", "quiet"); put("enabled", true) }, writes.last().second)
        assertEquals(AutomationListFilter.Enabled, mirror.state.value.automations.single().listCategory)
        mirror.unpair()
    }

    @Test
    fun schedulesOnceForTheSelectedProjectAndRejectsPastTimes() =
        runTest {
            val desktop = scriptedDesktop()
            val fallback = desktop.handler
            val sent = mutableListOf<JsonObject>()
            desktop.handler = { request ->
                if (request.method == RemoteRequestMethod.AutomationCreate) {
                    val fields = request.payload as JsonObject
                    sent.add(fields)
                    respond(request.requestId, buildJsonObject { put("task", JsonObject(fields + ("id" to JsonPrimitive("a1")))) })
                } else {
                    fallback(this, request)
                }
            }
            val mirror = mirror(desktop)
            assertTrue(mirror.pairWithCode(desktop.invite()))
            assertTrue(eventually { mirror.state.value.projects.size == 2 })
            desktop.emit(RemoteEventName.DeviceStatus, buildJsonObject { put("deviceName", "Desk"); put("automations", true) })
            assertTrue(eventually { mirror.state.value.link.desktop?.automations == true })
            val due = org.astravia.android.core.nowEpochMs() + 3_600_000L
            val task = RemoteAutomationCreateRequest(
                "Agenda", "Write notes", "once", at = due, projectCwd = "/code/astravia",
            )
            assertFalse(mirror.createAutomation(task.copy(at = 1)))
            assertFalse(mirror.createAutomation(task.copy(projectCwd = "/missing")))
            assertTrue(mirror.createAutomation(task))
            assertEquals(JsonPrimitive(due), sent.single()["at"])
            assertEquals(JsonPrimitive("/code/astravia"), sent.single()["projectCwd"])
            assertEquals("Agenda", mirror.state.value.automations.single().name)
        }

    @Test
    fun createsAnExpertAndTeamThenUploadsToThatTeamSession() = runTest {
        val desktop = scriptedDesktop()
        val fallback = desktop.handler
        val writes = mutableListOf<JsonObject>()
        val uploads = mutableListOf<String?>()
        desktop.handler = { request ->
            when (request.method) {
                RemoteRequestMethod.TeamCatalog -> respond(request.requestId, Json.parseToJsonElement(
                    """{"agents":[{"id":"a","name":"Editor","libraryHandle":"review","editableRevision":1,"deleteImpact":[]}]}""",
                ))
                RemoteRequestMethod.TeamManage -> {
                    writes.add(request.payload as JsonObject)
                    respond(request.requestId, buildJsonObject { put("saved", true) })
                }
                RemoteRequestMethod.TeamSessionUpload -> {
                    uploads += request.sessionId
                    respond(request.requestId, buildJsonObject { put("uploadId", "file1") })
                }
                RemoteRequestMethod.TeamSessionSend -> {
                    writes.add(request.payload as JsonObject)
                    respond(request.requestId, buildJsonObject { put("accepted", true) })
                }
                else -> fallback(this, request)
            }
        }
        val mirror = mirror(desktop)
        assertTrue(mirror.pairWithCode(desktop.invite()))
        assertTrue(eventually { mirror.state.value.online })
        val agent = TeamChange.Save(AgentProfileDraft(name = "Editor", handle = "review"))
        val file = PromptAttachment(AttachmentKind.File, "a.txt", "text/plain", byteArrayOf(1, 2))
        assertEquals(WorkspaceSaveResult.Failed, mirror.manageTeam(agent))
        assertFalse(mirror.sendTeamMessage("ts", "read", attachments = listOf(file)))
        assertTrue(writes.isEmpty() && uploads.isEmpty())
        desktop.emit(RemoteEventName.DeviceStatus, buildJsonObject {
            put("deviceName", "Desk"); put("teams", true); put("teamManagement", true); put("teamAttachments", true)
        })
        assertTrue(eventually { mirror.state.value.link.desktop?.teamManagement == true })
        assertEquals(WorkspaceSaveResult.Saved, mirror.manageTeam(agent))
        assertEquals(JsonPrimitive("createAgent"), writes.single()["action"])
        val profile = mirror.state.value.agentProfiles.single()
        assertEquals("Editor", profile.name)
        val team = TeamMembersDraft(name = "Review team", retries = 0).add(profile)
        assertEquals(WorkspaceSaveResult.Saved, mirror.updateTeamMembers(team))
        assertEquals(Json.parseToJsonElement(
            """{"action":"createTeam","name":"Review team","description":"","maxAutomaticRetries":0,"members":[
               {"kind":"new","agentProfileId":"a","leader":true,"bindingKind":"reference"}]}""",
        ), writes.last())
        assertTrue(mirror.sendTeamMessage("ts", "read", listOf("lead"), listOf(file)))
        assertEquals(listOf<String?>("ts"), uploads)
        assertEquals(Json.parseToJsonElement(
            """{"sessionId":"ts","text":"read","targetMemberIds":["lead"],"attachments":["file1"]}""",
        ), writes.last())
        assertTrue(
            mirror.sendTeamMessage(
                "ts",
                "ask @developer",
                listOf("lead"),
                memberMentions = listOf(RemoteTeamMessageMention("lead", "developer", 4, 14)),
            ),
        )
        assertEquals(
            Json.parseToJsonElement(
                """{"sessionId":"ts","text":"ask @developer","targetMemberIds":["lead"],"memberMentions":[{"participantId":"lead","handle":"developer","start":4,"end":14}]}""",
            ),
            writes.last(),
        )
        assertEquals(WorkspaceSaveResult.Saved, mirror.manageTeam(TeamChange.DeleteAgent(profile)))
        assertEquals(Json.parseToJsonElement(
            """{"action":"deleteAgent","agentProfileId":"a","expectedRevision":1,"reviewedTeams":[]}""",
        ), writes.last())
        mirror.unpair()
    }

    @Test
    fun editsOnlyLocalTeamsAndRefreshesAfterAConflict() = runTest {
        val desktop = scriptedDesktop()
        val fallback = desktop.handler
        val edits = mutableListOf<JsonObject>()
        val original = """{"id":"lead","handle":"lead","bindingKind":"reference","responsibility":"Assign"}"""
        val archived = """{"id":"archived","handle":"old","bindingKind":"copy","responsibility":""}"""
        val fresh = """{"id":"new","handle":"review","bindingKind":"copy","responsibility":""}"""
        val initial = """{"id":"t","editableRevision":4,"leaderMemberId":"lead","members":[$original,$archived]}"""
        val updated = """{"id":"t","editableRevision":5,"leaderMemberId":"new","members":[$fresh,$original]}"""
        desktop.handler = { request ->
            when (request.method) {
                RemoteRequestMethod.TeamCatalog -> {
                    val team = if (edits.isEmpty()) initial else updated
                    respond(request.requestId, Json.parseToJsonElement(
                        """{"agents":[{"id":"a","libraryHandle":"review"},{"id":"private"}],
                        "teams":[$team,{"id":"immutable","leaderMemberId":"lead","members":[$original]},
                        {"id":"bad","editableRevision":1,"leaderMemberId":"lead","members":[$original,null]}]}""",
                    ))
                }
                RemoteRequestMethod.TeamMembersUpdate -> {
                    edits.add(request.payload as JsonObject)
                    respond(request.requestId, buildJsonObject {
                        put(if (edits.size == 1) "saved" else "conflict", true)
                    })
                }
                else -> fallback(this, request)
            }
        }
        val mirror = mirror(desktop)
        assertTrue(mirror.pairWithCode(desktop.invite()))
        assertTrue(eventually { mirror.state.value.online })
        desktop.emit(RemoteEventName.DeviceStatus, buildJsonObject { put("deviceName", "Desk"); put("teams", true) })
        assertTrue(eventually { mirror.state.value.link.desktop?.teams == true })
        mirror.refreshTeams()
        val team = mirror.state.value.agentTeams.first()
        assertTrue(team.canEditMembers)
        assertTrue(mirror.state.value.agentTeams.drop(1).none { it.canEditMembers })
        var draft = TeamMembersDraft(team)
        assertFalse(draft.canSave)
        assertFalse(draft.canAdd(mirror.state.value.agentProfiles.last()))
        val profile = mirror.state.value.agentProfiles.first()
        draft = draft.remove("archived").add(profile)
        draft = draft.edit(draft.members.first().copy(responsibility = "Review"))
        draft = draft.edit(draft.members.last().copy(teamCopy = true)).copy(leader = draft.members.last().id)
        assertFalse(draft.canAdd(profile))
        assertEquals(WorkspaceSaveResult.Failed, mirror.updateTeamMembers(draft))
        assertTrue(edits.isEmpty())
        desktop.emit(RemoteEventName.DeviceStatus, buildJsonObject {
            put("deviceName", "Desk"); put("teams", true); put("teamMembers", true)
        })
        assertTrue(eventually { mirror.state.value.link.desktop?.teamMembers == true })
        assertEquals(WorkspaceSaveResult.Saved, mirror.updateTeamMembers(draft))
        assertEquals(Json.parseToJsonElement(
            """{"teamId":"t","expectedRevision":4,"removedMemberIds":["archived"],"members":[
               {"kind":"existing","memberId":"lead","leader":false,"responsibility":"Review"},
               {"kind":"new","agentProfileId":"a","leader":true,"bindingKind":"copy"}]}""",
        ), edits.single())
        val refreshed = mirror.state.value.agentTeams.first()
        assertEquals("new", refreshed.leaderMemberId)
        assertEquals(WorkspaceSaveResult.Conflict, mirror.updateTeamMembers(draft))
        assertEquals(1, edits.size)
        val next = TeamMembersDraft(refreshed).remove("new")
        assertFalse(next.canSave)
        assertEquals(WorkspaceSaveResult.Conflict, mirror.updateTeamMembers(next.copy(leader = "lead")))
        assertEquals(2, edits.size)
    }

    @Test
    fun editsBatchAgainstCurrentVersionAndChecksRecoveryReceipt() = runTest {
        val desktop = scriptedDesktop()
        val fallback = desktop.handler
        val edits = mutableListOf<JsonObject>()
        val recoveries = mutableListOf<JsonObject>()
        val config = Json.parseToJsonElement("""{"modelKey":"local/text","skills":["audit"],"timeoutMinutes":45,"artifactPatterns":["*.md"],"notifyEnabled":true}""")
        desktop.handler = { request ->
            when (request.method) {
                RemoteRequestMethod.BatchOptions -> respond(request.requestId, buildJsonObject {
                    put("configuration", config)
                    putJsonArray("skills") { add(buildJsonObject { put("name", "audit") }) }
                    putJsonArray("models") { add(buildJsonObject { put("key", "local/text"); put("name", "Text") }) }
                    putJsonArray("sources") {}
                })
                RemoteRequestMethod.BatchList -> respond(request.requestId, buildJsonObject {
                    putJsonArray("projects") {
                        add(buildJsonObject {
                            put("id", "reports")
                            put("updatedAt", if (edits.isEmpty()) 1 else 2)
                            putJsonArray("tasks") {
                                add(buildJsonObject { put("id", "one"); put("status", "failed") })
                                add(buildJsonObject { put("id", "two"); put("status", "paused") })
                            }
                        })
                    }
                })
                RemoteRequestMethod.BatchUpdate -> {
                    edits.add(request.payload as JsonObject)
                    respond(request.requestId, buildJsonObject { put("projectId", "reports"); put("updatedAt", 2) })
                }
                RemoteRequestMethod.BatchRecover -> {
                    recoveries.add(request.payload as JsonObject)
                    respond(request.requestId, buildJsonObject {
                        putJsonArray("affectedTaskIds") { add(JsonPrimitive(if (recoveries.size == 1) "two" else "one")) }
                    })
                }
                else -> fallback(this, request)
            }
        }
        val mirror = mirror(desktop)
        assertTrue(mirror.pairWithCode(desktop.invite()))
        assertTrue(eventually { mirror.state.value.projects.size == 2 })
        assertNull(mirror.loadBatchOptions(null))
        desktop.emit(RemoteEventName.DeviceStatus, buildJsonObject {
            put("deviceName", "Mac"); put("batchTasks", true); put("batchConfiguration", true)
        })
        assertTrue(eventually { mirror.state.value.link.desktop?.batchConfiguration == true })
        mirror.refreshBatchProjects()
        val project = mirror.state.value.batchProjects.single()
        val settings = assertNotNull(mirror.loadBatchOptions(project)).configuration
        assertEquals(config, settings.toJson())
        val edit = RemoteBatchCreateRequest("Reports", "Check", listOf("/code/astravia"), 2, false, settings.copy(timeoutMinutes = 90))
        assertFalse(mirror.updateBatchProject(project, edit.copy(configuration = settings.copy(timeoutMinutes = 0))))
        assertTrue(mirror.updateBatchProject(project, edit))
        assertFalse(mirror.updateBatchProject(project, edit))
        assertEquals(edit.configuration?.toJson(), edits.single()["configuration"])
        assertEquals(JsonPrimitive(1), edits.single()["updatedAt"])
        assertEquals(JsonArray(listOf(JsonPrimitive("/code/astravia"))), edits.single()["folders"])
        val saved = mirror.state.value.batchProjects.single()
        assertEquals(2L, saved.updatedAt)
        val resume = BatchRecovery.Resume(saved.tasks.last(), "Use CSV")
        assertTrue(mirror.recoverBatch(saved, resume))
        assertTrue(mirror.recoverBatch(saved, BatchRecovery.Retry))
        assertEquals(JsonPrimitive("Use CSV"), recoveries.first()["text"])
        assertEquals(JsonArray(listOf(JsonPrimitive("one"))), recoveries.last()["taskIds"])
        assertFalse(mirror.recoverBatch(saved, resume))
    }

    @Test
    fun createsBatchFromKnownFoldersAndRefreshesWithoutStartingIt() = runTest {
        val desktop = scriptedDesktop()
        val fallback = desktop.handler
        val submissions = mutableListOf<JsonObject>()
        var starts = 0
        desktop.handler = { request ->
            when (request.method) {
                RemoteRequestMethod.BatchCreate -> {
                    submissions.add(request.payload as JsonObject)
                    respond(request.requestId, buildJsonObject {
                        if (submissions.size == 1) put("projectId", "batch") else put("nameTaken", true)
                    })
                }
                RemoteRequestMethod.BatchList -> respond(request.requestId, buildJsonObject {
                    putJsonArray("projects") {
                        add(buildJsonObject {
                            put("id", "batch")
                            put("executionMode", "sandbox")
                            putJsonArray("tasks") {
                                add(buildJsonObject { put("id", "t"); put("status", "pending") })
                            }
                        })
                    }
                })
                RemoteRequestMethod.BatchAction -> { starts++; respond(request.requestId, buildJsonObject {}) }
                else -> fallback(this, request)
            }
        }
        val mirror = mirror(desktop)
        assertTrue(mirror.pairWithCode(desktop.invite()))
        assertTrue(eventually { mirror.state.value.projects.size == 2 })
        val request = RemoteBatchCreateRequest(" Docs ", " Review ", listOf("/code/astravia"), 2, false)
        assertEquals(BatchCreationResult.Failed, mirror.createBatchProject(request))
        desktop.emit(RemoteEventName.DeviceStatus, buildJsonObject {
            put("deviceName", "Mac"); put("batchTasks", true); put("batchCreate", true)
        })
        assertTrue(eventually { mirror.state.value.link.desktop?.batchCreate == true })
        for (bad in listOf(emptyList(), listOf("/conv"), listOf("/missing"), request.folders + request.folders)) {
            assertEquals(BatchCreationResult.Failed, mirror.createBatchProject(request.copy(folders = bad)))
        }
        assertTrue(submissions.isEmpty())
        assertEquals(BatchCreationResult.Created, mirror.createBatchProject(request))
        assertEquals(buildJsonObject {
            put("name", "Docs")
            put("prompt", "Review")
            putJsonArray("folders") { add(JsonPrimitive("/code/astravia")) }
            put("concurrency", 2)
            put("executionMode", "sandbox")
        }, submissions.single())
        assertEquals("sandbox", mirror.state.value.batchProjects.single().executionMode)
        assertEquals("pending", mirror.state.value.batchProjects.single().tasks.single().status)
        assertEquals(BatchCreationResult.NameTaken, mirror.createBatchProject(request.copy(fullAccess = true)))
        assertEquals(JsonPrimitive("full-access"), submissions.last()["executionMode"])
        assertEquals(0, starts)
    }

    @Test
    fun unpairingInvalidatesAPendingRunFromALegacyDesktop() = runTest {
        val desktop = scriptedDesktop()
        val fallback = desktop.handler
        var pending: JsonObject? = null
        desktop.handler = { request ->
            when (request.method) {
                RemoteRequestMethod.AutomationList -> respond(request.requestId, buildJsonObject {
                    putJsonArray("tasks") { add(buildJsonObject { put("id", "old"); put("name", "Report") }) }
                })
                RemoteRequestMethod.AutomationRun -> pending = request.payload as JsonObject
                else -> fallback(this, request)
            }
        }
        val mirror = mirror(desktop)
        assertTrue(mirror.pairWithCode(desktop.invite()))
        assertTrue(eventually { mirror.state.value.projects.size == 2 })
        desktop.emit(RemoteEventName.DeviceStatus, buildJsonObject { put("deviceName", "Desk"); put("automations", true) })
        assertTrue(eventually { mirror.state.value.link.desktop?.automations == true })
        mirror.refreshAutomations()
        val task = mirror.state.value.automations.single()
        val attempt = async { mirror.runAutomation(task) }
        assertTrue(eventually { pending != null })
        assertEquals(buildJsonObject { put("id", "old") }, pending)
        mirror.unpair()
        assertFalse(attempt.await())
        assertTrue(mirror.state.value.startingAutomations.isEmpty())
        assertFalse(mirror.runAutomation(task))
        assertNull(mirror.state.value.lastError)
    }

    @Test
    fun startsTheConfirmedTaskOnlyOnceAndChecksTheDesktopReceiptBeforeRetry() = runTest {
        val desktop = scriptedDesktop()
        val fallback = desktop.handler
        var running = false
        val submissions = mutableListOf<Pair<String, JsonObject>>()
        desktop.handler = { request ->
            when (request.method) {
                RemoteRequestMethod.AutomationList -> respond(request.requestId, buildJsonObject {
                    putJsonArray("tasks") {
                        add(buildJsonObject {
                            put("id", "a"); put("name", "Weekly"); put("updatedAt", 12)
                            put("projectCwd", "/a"); put("running", running); put("enabled", false)
                        })
                    }
                })
                RemoteRequestMethod.AutomationRun -> submissions.add(request.requestId to (request.payload as JsonObject))
                else -> fallback(this, request)
            }
        }
        val mirror = mirror(desktop)
        assertTrue(mirror.pairWithCode(desktop.invite()))
        assertTrue(eventually { mirror.state.value.projects.size == 2 })
        desktop.emit(RemoteEventName.DeviceStatus, buildJsonObject { put("deviceName", "Desk"); put("automations", true) })
        assertTrue(eventually { mirror.state.value.link.desktop?.automations == true })
        mirror.refreshAutomations()
        val original = mirror.state.value.automations.single()
        assertFalse(mirror.runAutomation(original.copy(projectCwd = "/b")))
        assertTrue(submissions.isEmpty())
        for (receipt in listOf(JsonPrimitive(false), JsonPrimitive("true"), JsonPrimitive(true))) {
            val attempt = async { mirror.runAutomation(original) }
            assertTrue(eventually { "a" in mirror.state.value.startingAutomations && submissions.isNotEmpty() })
            assertFalse(mirror.runAutomation(original))
            val (id, payload) = submissions.single()
            submissions.clear()
            assertEquals(buildJsonObject { put("id", "a"); put("updatedAt", 12) }, payload)
            running = receipt == JsonPrimitive(true)
            desktop.respond(id, buildJsonObject { put("accepted", receipt) })
            assertEquals(running, attempt.await())
            assertTrue(mirror.state.value.startingAutomations.isEmpty())
        }
        val started = mirror.state.value.automations.single()
        assertTrue(started.running && !started.enabled)
        assertFalse(mirror.runAutomation(started))
        assertFalse(mirror.runAutomation(original))
        assertTrue(submissions.isEmpty())
        mirror.unpair()
    }

    @Test
    fun stopsOnlyTheConfirmedAutomationRunAndKeepsTheNextSchedule() = runTest {
        val desktop = scriptedDesktop()
        val fallback = desktop.handler
        var run: String? = "r1"
        val sent = mutableListOf<JsonObject>()
        desktop.handler = { request ->
            when (request.method) {
                RemoteRequestMethod.AutomationList -> respond(request.requestId, buildJsonObject {
                    putJsonArray("tasks") {
                        add(buildJsonObject {
                            put("id", "a")
                            put("name", "Review")
                            put("enabled", true)
                            put("running", run != null)
                            run?.let { put("runId", it) }
                        })
                    }
                })
                RemoteRequestMethod.AutomationAbort -> {
                    val payload = request.payload as JsonObject
                    sent.add(payload)
                    val accepted = payload["runId"] == JsonPrimitive(run)
                    if (accepted) run = null
                    respond(request.requestId, buildJsonObject { put("accepted", accepted) })
                }
                else -> fallback(this, request)
            }
        }
        val mirror = mirror(desktop)
        assertTrue(mirror.pairWithCode(desktop.invite()))
        assertTrue(eventually { mirror.state.value.projects.size == 2 })
        desktop.emit(RemoteEventName.DeviceStatus, buildJsonObject { put("deviceName", "Desk"); put("automations", true) })
        assertTrue(eventually { mirror.state.value.link.desktop?.automations == true })
        mirror.refreshAutomations()
        val first = mirror.state.value.automations.single()
        assertEquals(AutomationStopResult.Failed, mirror.stopAutomation(first))
        assertTrue(sent.isEmpty())
        desktop.emit(RemoteEventName.DeviceStatus, buildJsonObject {
            put("deviceName", "Desk"); put("automations", true); put("automationAbort", true)
        })
        assertTrue(eventually { mirror.state.value.link.desktop?.automationAbort == true })
        run = "r2"
        assertEquals(AutomationStopResult.Changed, mirror.stopAutomation(first))
        assertEquals(AutomationStopResult.Changed, mirror.stopAutomation(first))
        val current = mirror.state.value.automations.single()
        assertEquals("r2", current.runId)
        assertEquals(AutomationStopResult.Requested, mirror.stopAutomation(current))
        assertEquals(listOf("r1","r2").map { id -> buildJsonObject { put("id", "a"); put("runId", id) } }, sent)
        assertEquals(current.copy(running = false, runId = null), mirror.state.value.automations.single())
        mirror.unpair()
    }

    @Test
    fun picksAProjectSkillAndEditsThePersistedInstructionThroughTheDesktop() = runTest {
        val project = "/code/astravia"
        val desktop = scriptedDesktop()
        val fallback = desktop.handler
        var revision = 0
        desktop.handler = { request ->
            when (request.method) {
                RemoteRequestMethod.SkillList -> {
                    assertEquals(JsonPrimitive(project), (request.payload as JsonObject)["cwd"])
                    respond(request.requestId, buildJsonObject {
                        putJsonArray("skills") {
                            add(buildJsonObject {
                                put("name", "Weekly report")
                                put("alias", "Review")
                                put("type", "skill")
                                put("source", "project")
                            })
                            add(buildJsonObject { put("name", "off"); put("type", "skill"); put("enabled", false) })
                        }
                    })
                }
                RemoteRequestMethod.AutomationCreate, RemoteRequestMethod.AutomationUpdate -> {
                    val fields = request.payload as JsonObject
                    if (revision == 0) assertEquals(JsonPrimitive(project), fields["projectCwd"])
                    else assertEquals(JsonPrimitive(revision), fields["updatedAt"])
                    revision++
                    respond(request.requestId, buildJsonObject {
                        putJsonObject("task") {
                            put("id", "report")
                            put("updatedAt", revision)
                            put("name", fields.getValue("name"))
                            put("prompt", fields.getValue("prompt"))
                            put("projectCwd", project)
                            put("targetMode", "new-session")
                            put("scheduleKind", "daily")
                            putJsonObject("timing") { put("scheduleKind", "daily"); put("hour", 9); put("minute", 0) }
                        }
                    })
                }
                else -> fallback(this, request)
            }
        }
        val mirror = mirror(desktop)
        assertTrue(mirror.pairWithCode(desktop.invite()))
        mirror.refreshProjects()
        desktop.emit(RemoteEventName.DeviceStatus, buildJsonObject {
            put("deviceName", "Desk"); put("automations", true); put("automationManagement", true)
        })
        assertTrue(eventually { mirror.state.value.link.desktop?.automationManagement == true })
        mirror.loadSkills(project)
        val choice = checkNotNull(mirror.state.value.skillCatalog(project).forAutomation.options).single()
        val instruction = AutomationInstruction("Review @skill:inline").withSkill(SkillReference(choice.kind, choice.name), project)
        val request = RemoteAutomationCreateRequest("Report", instruction.prompt, projectCwd = project)
        assertTrue(mirror.createAutomation(request))
        val saved = mirror.state.value.automations.first()
        assertEquals("@skill:\"Weekly report\" Review @skill:inline", saved.prompt)
        val removed = AutomationInstruction.read(saved.prompt, project).withSkill(null, project)
        assertEquals(WorkspaceSaveResult.Saved, mirror.updateAutomation(saved, request.copy(prompt = removed.prompt)))
        assertEquals("Review @skill:inline", mirror.state.value.automations.first().prompt)
    }

    @Test
    fun savesAndClearsATaskExpertOnlyWithSupportAndAMatchingReceipt() = runTest {
        val desktop = scriptedDesktop()
        val fallback = desktop.handler
        val writes = mutableListOf<JsonObject>()
        var wrong = true
        desktop.handler = { request ->
            when (request.method) {
                RemoteRequestMethod.AutomationCreate, RemoteRequestMethod.AutomationUpdate -> {
                    val fields = request.payload as JsonObject
                    writes.add(fields)
                    respond(request.requestId, buildJsonObject {
                        putJsonObject("task") {
                            put("id", "report")
                            put("updatedAt", 3)
                            put("name", fields.getValue("name"))
                            put("targetMode", "new-session")
                            put("scheduleKind", "daily")
                            putJsonObject("timing") { put("scheduleKind", "daily"); put("hour", 9); put("minute", 0) }
                            if (fields["agentProfileId"] != JsonNull) {
                                put("agentProfileId", if (wrong) "other" else "review")
                                put("agentName", "Reviewer")
                            }
                        }
                    })
                }
                else -> fallback(this, request)
            }
        }
        val mirror = mirror(desktop)
        assertTrue(mirror.pairWithCode(desktop.invite()))
        desktop.emit(RemoteEventName.DeviceStatus, buildJsonObject {
            put("deviceName", "Desk"); put("automations", true); put("sessionAgents", true)
        })
        assertTrue(eventually { mirror.state.value.link.desktop?.sessionAgents == true })
        val draft = RemoteAutomationCreateRequest("Report", "Summarize", agentProfileId = "review")
        assertFalse(mirror.createAutomation(draft))
        assertTrue(writes.isEmpty())
        desktop.emit(RemoteEventName.DeviceStatus, buildJsonObject {
            put("deviceName", "Desk"); put("automations", true); put("sessionAgents", true)
            put("automationAgents", true); put("automationManagement", true)
        })
        assertTrue(eventually { mirror.state.value.link.desktop?.automationAgents == true })
        assertFalse(mirror.createAutomation(draft))
        assertFalse(mirror.state.value.automations.any { it.id == "report" })
        wrong = false
        assertTrue(mirror.createAutomation(draft))
        assertEquals(JsonPrimitive("review"), writes.last()["agentProfileId"])
        val task = mirror.state.value.automations.first()
        assertEquals("Reviewer", task.agentName)
        assertEquals(WorkspaceSaveResult.Saved, mirror.updateAutomation(task, draft.copy(name = "Updated")))
        assertFalse("agentProfileId" in writes.last())
        val plain = draft.copy(agentProfileId = null)
        val bound = task.copy(targetMode = "same-session", boundSessionId = "example")
        assertEquals(WorkspaceSaveResult.Failed, mirror.updateAutomation(bound, plain))
        assertEquals(3, writes.size)
        assertEquals(WorkspaceSaveResult.Saved, mirror.updateAutomation(task, plain))
        assertEquals(JsonNull, writes.last()["agentProfileId"])
        assertNull(mirror.state.value.automations.first().agentProfileId)
        assertNull(RemoteApi.readAutomationTask(buildJsonObject {
            put("id", "bad"); put("name", "Review"); put("agentProfileId", " ")
        }))
        mirror.unpair()
    }

    @Test
    fun previewsOnlyCalendarFieldsAndKeepsDatesDuringEdits() = runTest {
        val desktop = scriptedDesktop()
        val fallback = desktop.handler
        val previews = mutableListOf<JsonObject>()
        val writes = mutableListOf<JsonObject>()
        var mismatched = true
        var saved = buildJsonObject { put("scheduleKind", "hourly"); put("minute", 1) }
        desktop.handler = { request ->
            when (request.method) {
                RemoteRequestMethod.AutomationPreview -> {
                    previews.add(request.payload as JsonObject)
                    respond(request.requestId, buildJsonObject { put("timeZone", "Asia/Shanghai"); put("nextRunAt", 1_800_000_000_000L) })
                }
                RemoteRequestMethod.AutomationCreate, RemoteRequestMethod.AutomationUpdate -> {
                    val fields = request.payload as JsonObject
                    writes.add(fields)
                    if (!mismatched) {
                        if (request.method == RemoteRequestMethod.AutomationCreate) {
                            saved = JsonObject(fields.filterKeys { it in setOf("scheduleKind", "minute") })
                        } else if ("timing" in fields) saved = fields.getValue("timing") as JsonObject
                    }
                    respond(request.requestId, buildJsonObject {
                        putJsonObject("task") {
                            put("id", "summary")
                            put("name", fields.getValue("name"))
                            put("scheduleKind", saved.getValue("scheduleKind"))
                            put("timing", saved)
                            put("updatedAt", 7)
                        }
                    })
                }
                else -> fallback(this, request)
            }
        }
        val mirror = mirror(desktop)
        assertTrue(mirror.pairWithCode(desktop.invite()))
        desktop.emit(RemoteEventName.DeviceStatus, buildJsonObject { put("deviceName", "Desk"); put("automations", true) })
        assertTrue(eventually { mirror.state.value.link.desktop?.automations == true })
        val hourly = RemoteAutomationCreateRequest("Summary", "Read notes", "hourly", minute = 45)
        assertEquals(AutomationPreviewResult.Unavailable, mirror.automationPreview(hourly))
        assertFalse(mirror.createAutomation(hourly))
        assertTrue(writes.isEmpty() && previews.isEmpty())
        desktop.emit(RemoteEventName.DeviceStatus, buildJsonObject {
            put("deviceName", "Desk"); put("automations", true); put("automationCalendar", true); put("automationManagement", true)
        })
        assertTrue(eventually { mirror.state.value.link.desktop?.automationCalendar == true })
        assertEquals(AutomationPreviewResult.Invalid, mirror.automationPreview(hourly.copy(minute = 60)))
        val ready = AutomationPreviewResult.Ready(AutomationPreview("Asia/Shanghai", 1_800_000_000_000L))
        assertEquals(ready, mirror.automationPreview(hourly))
        assertEquals(buildJsonObject { put("scheduleKind", "hourly"); put("minute", 45) }, previews.single())
        assertTrue(writes.isEmpty())
        assertFalse(mirror.createAutomation(hourly))
        assertFalse(mirror.state.value.automations.any { it.id == "summary" })
        mismatched = false
        assertTrue(mirror.createAutomation(hourly))
        val created = mirror.state.value.automations.first()
        assertEquals(hourly.timing, created.timing)
        val monthly = hourly.copy(scheduleKind = "monthly", lastDay = true)
        for (days in listOf(emptyList(), listOf(32), listOf(0), listOf(1, 1))) {
            val invalid = monthly.copy(monthDays = days, lastDay = false)
            assertEquals(WorkspaceSaveResult.Failed, mirror.updateAutomation(created, invalid))
            assertEquals(AutomationPreviewResult.Invalid, mirror.automationPreview(invalid))
        }
        assertEquals(2, writes.size)
        assertEquals(1, previews.size)
        assertEquals(ready, mirror.automationPreview(monthly))
        assertEquals(buildJsonObject {
            put("scheduleKind", "monthly"); put("hour", 9); put("minute", 45)
            putJsonArray("monthDays") {}; put("lastDay", true)
        }, previews.last())
        val plan = monthly.copy(monthDays = listOf(31, 1))
        mismatched = true
        assertEquals(WorkspaceSaveResult.Failed, mirror.updateAutomation(created, plan))
        mismatched = false
        assertEquals(WorkspaceSaveResult.Saved, mirror.updateAutomation(created, plan))
        val edited = mirror.state.value.automations.first()
        assertEquals(listOf(1, 31), edited.timing?.monthDays)
        assertEquals(true, edited.timing?.lastDay)
        assertEquals(WorkspaceSaveResult.Saved, mirror.updateAutomation(edited, plan.copy(name = "Notes")))
        assertFalse("timing" in writes.last())
        assertNull(AutomationPreview.read(buildJsonObject { put("timeZone", "Unknown/Clock"); put("nextRunAt", 1_800_000_000_000L) }))
        assertNull(RemoteAutomationTiming.read(buildJsonObject {
            put("scheduleKind", "monthly"); put("lastDay", "true"); putJsonArray("monthDays") {}; put("hour", 8); put("minute", 30)
        }))
        mirror.unpair()
    }

    @Test
    fun cronDraftPreservesOnlyEquivalentCalendarPlans() {
        assertNull(RemoteAutomationTiming.read(buildJsonObject {
            put("scheduleKind", "custom"); put("cron", "0 9 * * *"); put("hour", 9)
        }))
        assertNull(RemoteAutomationTiming.read(buildJsonObject {
            put("scheduleKind", "hourly"); put("minute", 0); put("cron", "0 9 * * *")
        }))
        val base = RemoteAutomationCreateRequest("Report", "Review", hour = 8, minute = 15)
        assertEquals("15 8 * * *", base.timing?.cronDraft)
        assertEquals("15 * * * *", base.copy(scheduleKind = "hourly").timing?.cronDraft)
        assertEquals("15 8 * * 0,1,5", base.copy(scheduleKind = "weekly", weekdays = listOf(5, 1, 0)).timing?.cronDraft)
        assertEquals("15 8 1,31,L * *", base.copy(scheduleKind = "monthly", monthDays = listOf(31, 1), lastDay = true).timing?.cronDraft)
        assertNull(base.copy(scheduleKind = "interval").timing?.cronDraft)
        assertNull(base.copy(scheduleKind = "once", at = 1_800_000_000_000L).timing?.cronDraft)
    }

    @Test
    fun customCronRequiresSupportAndChecksThePreviewAndSavedPlan() = runTest {
        val desktop = scriptedDesktop()
        val fallback = desktop.handler
        val previews = mutableListOf<JsonObject>()
        val writes = mutableListOf<JsonObject>()
        var saved = buildJsonObject { put("scheduleKind", "custom"); put("cron", "0 9 * * 1-5") }
        desktop.handler = { request ->
            when (request.method) {
                RemoteRequestMethod.AutomationPreview -> {
                    val payload = request.payload as JsonObject
                    previews.add(payload)
                    if (payload["cron"] == JsonPrimitive("91 9 * * 1-5")) {
                        fail(request.requestId, RemoteErrorCode.InvalidFrame, "Invalid schedule")
                    } else {
                        respond(request.requestId, buildJsonObject {
                            put("timeZone", "Asia/Shanghai"); put("nextRunAt", 1_800_000_000_000L)
                        })
                    }
                }
                RemoteRequestMethod.AutomationCreate, RemoteRequestMethod.AutomationUpdate -> {
                    val input = request.payload as JsonObject
                    writes.add(input)
                    respond(request.requestId, buildJsonObject {
                        putJsonObject("task") {
                            put("id", "t"); put("name", input.getValue("name")); put("updatedAt", writes.size)
                            put("scheduleKind", "custom"); put("timing", saved)
                        }
                    })
                }
                else -> fallback(this, request)
            }
        }
        val mirror = mirror(desktop)
        assertTrue(mirror.pairWithCode(desktop.invite()))
        val old = buildJsonObject {
            put("deviceName", "Desk"); put("automations", true); put("automationCalendar", true); put("automationManagement", true)
        }
        desktop.emit(RemoteEventName.DeviceStatus, old)
        assertTrue(eventually { mirror.state.value.link.desktop?.automationCalendar == true })
        val plan = RemoteAutomationCreateRequest("Report", "Review", "custom", cron = "0 9 * * 1-5")
        assertEquals(AutomationPreviewResult.Unavailable, mirror.automationPreview(plan))
        assertFalse(mirror.createAutomation(plan))
        val legacy = RemoteAutomationTask("t", "Old", scheduleKind = "custom", updatedAt = 1)
        assertFalse("timing" in checkNotNull(plan.updatePayload(legacy, emptyList())))
        assertTrue(plan.canSendTiming(mirror.state.value.link.desktop, legacy))
        desktop.emit(RemoteEventName.DeviceStatus, JsonObject(old + ("automationCron" to JsonPrimitive(true))))
        assertTrue(eventually { mirror.state.value.link.desktop?.automationCron == true })
        for (text in listOf("", "0 9 * *", "0 0 9 * * *")) {
            val bad = plan.copy(cron = text)
            assertEquals(AutomationPreviewResult.Invalid, mirror.automationPreview(bad))
            assertFalse(mirror.createAutomation(bad))
        }
        assertTrue(previews.isEmpty() && writes.isEmpty())
        assertEquals(AutomationPreviewResult.Invalid, mirror.automationPreview(plan.copy(cron = "91 9 * * 1-5")))
        assertEquals(AutomationPreviewResult.Ready(AutomationPreview("Asia/Shanghai", 1_800_000_000_000L)), mirror.automationPreview(plan))
        assertEquals(saved, previews.last())
        assertTrue(mirror.createAutomation(plan))
        val original = mirror.state.value.automations.single()
        assertEquals(plan.timing, original.timing)
        assertEquals(WorkspaceSaveResult.Saved, mirror.updateAutomation(original, plan.copy(name = "Renamed", cron = "  0   9 * * 1-5  ")))
        assertFalse("timing" in writes.last())
        val renamed = mirror.state.value.automations.single()
        val later = plan.copy(cron = "30 9 * * 1-5")
        assertEquals(WorkspaceSaveResult.Failed, mirror.updateAutomation(renamed, later))
        assertEquals(renamed, mirror.state.value.automations.single())
        saved = buildJsonObject { put("scheduleKind", "custom"); put("cron", later.cron) }
        assertEquals(WorkspaceSaveResult.Saved, mirror.updateAutomation(renamed, later))
        assertEquals(saved, writes.last()["timing"])
        assertEquals(later.timing, mirror.state.value.automations.single().timing)
        mirror.unpair()
    }

    @Test
    fun schedulesOnTheChosenModelAndReturnsToTheComputerDefaultWithoutChangingChatSettings() = runTest {
        val desktop = scriptedDesktop()
        val fallback = desktop.handler
        val selection = RemoteAutomationModel("local/review", "high")
        val writes = mutableListOf<JsonObject>()
        var wrongReceipt = true
        desktop.handler = { request ->
            when (request.method) {
                RemoteRequestMethod.AutomationModels -> respond(request.requestId, buildJsonObject {
                    putJsonArray("models") {
                        add(buildJsonObject {
                            put("key", selection.key)
                            put("name", "Review")
                            putJsonArray("thinkingLevels") { add(JsonPrimitive("high")) }
                        })
                    }
                })
                RemoteRequestMethod.AutomationCreate, RemoteRequestMethod.AutomationUpdate -> {
                    val fields = request.payload as JsonObject
                    writes.add(fields)
                    respond(request.requestId, buildJsonObject {
                        putJsonObject("task") {
                            put("id", "review")
                            put("name", "Review")
                            put("updatedAt", 10)
                            put("scheduleKind", "daily")
                            putJsonObject("timing") { put("scheduleKind", "daily"); put("hour", 9); put("minute", 0) }
                            if (!wrongReceipt && fields["model"] != JsonNull) put("model", selection.toJson())
                        }
                    })
                }
                else -> fallback(this, request)
            }
        }
        val mirror = mirror(desktop)
        assertTrue(mirror.pairWithCode(desktop.invite()))
        desktop.emit(RemoteEventName.DeviceStatus, buildJsonObject { put("deviceName", "Desk"); put("automations", true) })
        assertTrue(eventually { mirror.state.value.link.desktop?.automations == true })
        val chatChoice = mirror.state.value.lastModelChoice
        val input = RemoteAutomationCreateRequest("Review", "Read", model = selection)
        assertNull(mirror.automationModels())
        assertFalse(mirror.createAutomation(input))
        assertTrue(writes.isEmpty())
        desktop.emit(RemoteEventName.DeviceStatus, buildJsonObject {
            put("deviceName", "Desk"); put("automations", true); put("automationManagement", true); put("automationModels", true)
        })
        assertTrue(eventually { mirror.state.value.link.desktop?.automationModels == true })
        assertEquals(listOf("high"), mirror.automationModels()?.single()?.thinkingLevels)
        assertFalse(mirror.createAutomation(input))
        assertFalse(mirror.state.value.automations.any { it.id == "review" })
        wrongReceipt = false
        assertTrue(mirror.createAutomation(input))
        assertEquals(buildJsonObject { put("key", "local/review"); put("reasoning", "high") }, writes.last()["model"])
        val original = mirror.state.value.automations.first()
        assertEquals(selection, original.model)
        assertEquals(WorkspaceSaveResult.Saved, mirror.updateAutomation(original, input.copy(name = "Changed")))
        assertFalse("model" in writes.last())
        assertEquals(WorkspaceSaveResult.Saved, mirror.updateAutomation(original, input.copy(model = null)))
        assertEquals(JsonNull, writes.last()["model"])
        assertNull(mirror.state.value.automations.first().model)
        assertEquals(chatChoice, mirror.state.value.lastModelChoice)
        assertFalse(desktop.requests.any { it.method == RemoteRequestMethod.SessionConfigure })
        assertNull(RemoteApi.readAutomationTask(buildJsonObject {
            put("id", "bad"); put("name", "Test")
            putJsonObject("model") { put("key", "local/review"); put("reasoning", 1) }
        }))
    }

    @Test
    fun invalidCreationTimesDoNotHideTasksOrTurnEditsIntoNewTasks() {
        for (time in listOf(JsonNull, JsonPrimitive("20"), JsonPrimitive(-1), JsonPrimitive(1.5), JsonPrimitive(9_000_000_000_000_000L))) {
            val task = checkNotNull(RemoteApi.readAutomationTask(buildJsonObject {
                put("id", "t")
                put("name", "Report")
                put("createdAt", time)
                put("updatedAt", 80)
            }))
            assertNull(task.createdAt)
            assertEquals(80L, task.updatedAt)
        }
    }

    @Test
    fun refreshedTasksStayNewestFirstWithoutReorderingProjectHighlights() = runTest {
        val desktop = scriptedDesktop()
        val fallback = desktop.handler
        fun task(id: String, created: Long?, cwd: String = "/a") = buildJsonObject {
            put("id", id)
            put("name", if (id == "tied") "Other" else "Report")
            put("projectCwd", cwd)
            put("enabled", true)
            if (created != null) put("createdAt", created)
            if (id == "old") put("updatedAt", 90)
        }
        val old = task("old", 10)
        var rows = listOf(old)
        desktop.handler = { request ->
            if (request.method == RemoteRequestMethod.AutomationList) {
                respond(request.requestId, buildJsonObject { putJsonArray("tasks") { rows.forEach { add(it) } } })
            } else fallback(this, request)
        }
        val mirror = mirror(desktop)
        assertTrue(mirror.pairWithCode(desktop.invite()))
        desktop.emit(RemoteEventName.DeviceStatus, buildJsonObject { put("deviceName", "Desk"); put("automations", true) })
        assertTrue(eventually { mirror.state.value.link.desktop?.automations == true })
        mirror.refreshAutomations()
        assertEquals("old", mirror.state.value.automations.single().id)
        rows = listOf(old, task("new", 40), task("elsewhere", 50, "/b"), task("tied", 40))
        mirror.refreshAutomations()
        val tasks = mirror.state.value.automations
        assertEquals(listOf("elsewhere", "new", "tied", "old"), AutomationListFilter.All.matching(tasks, "").map { it.id })
        assertEquals(listOf("new", "old"), AutomationListFilter.Enabled.matching(tasks, "report", "/a").map { it.id })
        val scope = AutomationProjectScope("/a", "Docs", false)
        assertEquals(listOf("old", "new", "tied"), scope.overview(tasks).featured.map { it.id })
        rows = listOf(task("z", null), task("old", null))
        mirror.refreshAutomations()
        assertEquals(listOf("z", "old"), AutomationListFilter.All.matching(mirror.state.value.automations, "").map { it.id })
        mirror.unpair()
    }

    @Test
    fun projectOverviewKeepsTheLastTasksOnFailureAndCanRetryAnEmptyProject() = runTest {
        val desktop = scriptedDesktop()
        val fallback = desktop.handler
        var reply = buildJsonObject {
            putJsonArray("tasks") {
                add(buildJsonObject { put("id", "1"); put("name", "Running"); put("projectCwd", "/a"); put("running", true) })
                add(buildJsonObject { put("id", "2"); put("name", "Paused"); put("projectCwd", "/a"); put("lastStatus", "failed") })
                add(buildJsonObject { put("id", "3"); put("name", "Enabled"); put("projectCwd", "/a"); put("enabled", true) })
                add(buildJsonObject { put("id", "4"); put("name", "Nested"); put("projectCwd", "/a/docs"); put("enabled", true) })
            }
        }
        desktop.handler = { request ->
            if (request.method == RemoteRequestMethod.AutomationList) respond(request.requestId, reply)
            else fallback(this, request)
        }
        val mirror = mirror(desktop)
        assertTrue(mirror.pairWithCode(desktop.invite()))
        assertTrue(eventually { mirror.state.value.projects.size == 2 })
        desktop.emit(RemoteEventName.DeviceStatus, buildJsonObject { put("deviceName", "Desk"); put("automations", true) })
        assertTrue(eventually { mirror.state.value.link.desktop?.automations == true })
        mirror.refreshAutomations()
        val state = mirror.state.value
        val project = AutomationProjectScope.choices(state.projects, state.automations).first { it.cwd == "/a" }
        val summary = project.overview(state.automations)
        assertEquals(3, summary.total)
        assertEquals(1, summary.enabled)
        assertEquals(1, summary.running)
        assertEquals(1, summary.incomplete)
        assertEquals(listOf("1", "3", "2"), summary.featured.map { it.id })
        reply = buildJsonObject { put("tasks", false) }
        mirror.refreshAutomations()
        assertEquals(AutomationListLoad.Failed, mirror.state.value.automationLoad)
        assertEquals(summary, project.overview(mirror.state.value.automations))
        reply = buildJsonObject { putJsonArray("tasks") {} }
        mirror.refreshAutomations()
        assertEquals(AutomationListLoad.Ready, mirror.state.value.automationLoad)
        assertEquals(0, project.overview(mirror.state.value.automations).total)
        assertEquals("/a", project.creationCwd)
        mirror.unpair()
    }

    @Test
    fun projectShowsFivePrioritizedTasksAndKeepsTheExactSelectionAcrossChanges() {
        val project = AutomationProjectScope("/docs", "Docs", false)
        fun task(id: String, last: Long?, enabled: Boolean = true, running: Boolean = false, cwd: String = "/docs") =
            RemoteAutomationTask(id, "Review", enabled = enabled, projectCwd = cwd, running = running, lastRunAt = last)
        val tasks = mutableListOf(
            task("paused", 999, enabled = false), task("never", null), task("tie-a", 40),
            task("other", 900, running = true, cwd = "/docs/a"), task("manual", 80, enabled = false, running = true),
            task("tie-b", 40), task("scheduled", 10, running = true), task("latest", 55),
        )
        val summary = project.overview(tasks)
        assertEquals(7, summary.total)
        assertEquals(listOf("scheduled", "manual", "latest", "tie-a", "tie-b"), summary.featured.map { it.id })
        val selected = summary.featured.last()
        tasks.add(task("new", 200))
        assertFalse(selected in project.overview(tasks).featured)
        assertEquals(selected, project.task(selected.id, tasks))
        tasks.remove(selected)
        tasks.add(task("tie-b", 100, cwd = "/docs/a"))
        assertNull(project.task(selected.id, tasks))
    }

    @Test
    fun scopesKeepSameNameProjectsAndUnavailableTasksSeparate() {
        val projects = listOf(
            RemoteProjectSummary("/conv", "Chat", "conversation", 0),
            RemoteProjectSummary("/a", "Docs", "project", 1),
            RemoteProjectSummary("/b", "Docs", "project", 0),
        )
        val tasks = listOf(
            RemoteAutomationTask("a", "Daily", "Report", projectCwd = "/a", enabled = true),
            RemoteAutomationTask("b", "Daily", "Report", projectCwd = "/b", enabled = true),
            RemoteAutomationTask("c", "Chat", projectCwd = "/conv"),
            RemoteAutomationTask("x", "Lost", projectCwd = "/gone", suspendedReason = "project-removed"),
        )
        val options = AutomationProjectScope.choices(projects, tasks)
        assertEquals(listOf("/conv", "/a", "/b", "/gone"), options.map { it.cwd })
        assertNull(options.first().creationCwd)
        assertEquals("/b", options[2].creationCwd)
        assertEquals(listOf("b"), AutomationListFilter.Enabled.matching(tasks, "report", "/b").map { it.id })
        assertEquals(listOf("x"), AutomationListFilter.Paused.matching(tasks, "", "/gone").map { it.id })
        assertEquals(listOf("c"), AutomationListFilter.All.matching(tasks, "", "/conv").map { it.id })
        assertEquals(4, AutomationListFilter.All.matching(tasks, "").size)
    }

    @Test
    fun countsDownThroughDesktopMinuteHourAndDayBoundaries() {
        val minutes = AutomationCountdown.Unit.Minutes
        val hours = AutomationCountdown.Unit.Hours
        val days = AutomationCountdown.Unit.Days
        assertNull(AutomationCountdown.fromMillis(-1))
        assertNull(AutomationCountdown.fromMillis(0))
        assertEquals(AutomationCountdown(1, minutes), AutomationCountdown.fromMillis(1))
        assertEquals(AutomationCountdown(1, minutes), AutomationCountdown.fromMillis(89_999))
        assertEquals(AutomationCountdown(2, minutes), AutomationCountdown.fromMillis(90_000))
        assertEquals(AutomationCountdown(59, minutes), AutomationCountdown.fromMillis(3_569_999))
        assertEquals(AutomationCountdown(1, hours), AutomationCountdown.fromMillis(3_570_000))
        assertEquals(AutomationCountdown(2, hours), AutomationCountdown.fromMillis(5_370_000))
        assertEquals(AutomationCountdown(47, hours), AutomationCountdown.fromMillis(170_969_999))
        assertEquals(AutomationCountdown(2, days), AutomationCountdown.fromMillis(170_970_000))
        assertEquals(AutomationCountdown(3, days), AutomationCountdown.fromMillis(214_170_000))
    }

    @Test
    fun usesTheDesktopTimeOnlyForAnEnabledUpcomingRun() {
        val task = checkNotNull(RemoteApi.readAutomationTask(buildJsonObject {
            put("id", "a"); put("name", "Report"); put("enabled", true)
            put("lastRunAt", 1_735_689_600_000L); put("nextRunAt", 1_735_693_200_000L)
        }))
        val now = 1_735_691_400_000L
        assertEquals(1_735_689_600_000L, task.lastRunAt)
        assertEquals(1_735_693_200_000L, task.upcomingRun(now))
        val next = checkNotNull(task.upcomingRun(now))
        assertEquals(AutomationCountdown(30, AutomationCountdown.Unit.Minutes), AutomationCountdown.fromMillis(next - now))
        assertNull(task.upcomingRun(1_735_693_200_000L))
        assertNull(task.copy(enabled = false, scheduleKind = "once").upcomingRun(now))
        assertNull(task.copy(suspendedReason = "project-removed").upcomingRun(now))
        assertNull(task.copy(nextRunAt = null).upcomingRun(now))
    }

    @Test
    fun distinguishesOlderDesktopsFromDisabledAndInvalidTaskPolicies() {
        fun read(policy: JsonElement? = null) = RemoteApi.readAutomationTask(buildJsonObject {
            put("id", "a")
            put("name", "Report")
            if (policy != null) put("policy", policy)
        })
        assertNull(checkNotNull(read()).policy)
        val off = checkNotNull(read(buildJsonObject { put("notifyClaw", false) })?.policy)
        assertTrue(!off.notifyClaw && off.precheckTimeoutSeconds == null && off.webhooks == null)
        val max = checkNotNull(read(buildJsonObject {
            put("notifyClaw", false)
            put("precheckTimeoutSeconds", 3600)
            putJsonObject("webhooks") { put("count", 1); put("when", "always") }
        })?.policy)
        assertEquals(3600, max.precheckTimeoutSeconds)
        assertEquals(RemoteAutomationPolicy.Delivery.Always, max.webhooks?.delivery)
        for (invalid in listOf(
            JsonNull, buildJsonObject {}, buildJsonObject { put("notifyClaw", "true") },
            buildJsonObject { put("notifyClaw", false); put("precheckTimeoutSeconds", 0) },
            buildJsonObject { put("notifyClaw", true); put("precheckTimeoutSeconds", 1.5) },
            buildJsonObject { put("notifyClaw", false); put("precheckTimeoutSeconds", 3601) },
            buildJsonObject { put("notifyClaw", true); put("webhooks", JsonNull) },
            buildJsonObject { put("notifyClaw", true); putJsonObject("webhooks") { put("count", 0); put("when", "success") } },
            buildJsonObject { put("notifyClaw", false); putJsonObject("webhooks") { put("count", 1); put("when", "skipped") } },
        )) assertNull(read(invalid))
    }

    @Test
    fun editsAutomationChecksCapabilityAndLoadsOlderRecords() = runTest {
        val desktop = scriptedDesktop()
        val fallback = desktop.handler
        val edits = mutableListOf<JsonObject>()
        val cursors = mutableListOf<String>()
        desktop.handler = { request ->
            val payload = request.payload as? JsonObject
            when (request.method) {
                RemoteRequestMethod.AutomationList -> respond(request.requestId, buildJsonObject {
                    putJsonArray("tasks") {
                        add(buildJsonObject {
                            put("id", "a")
                            put("name", "Review")
                            put("prompt", "Report")
                            put("projectCwd", "/conv")
                            put("targetMode", "new-session")
                            put("updatedAt", 55)
                            putJsonObject("policy") {
                                put("notifyClaw", true)
                                put("precheckTimeoutSeconds", 30)
                                putJsonObject("webhooks") { put("count", 2); put("when", "failure") }
                            }
                            put("scheduleKind", "interval")
                            putJsonObject("timing") { put("scheduleKind", "interval"); put("everyMinutes", 32) }
                        })
                    }
                })
                RemoteRequestMethod.AutomationUpdate -> {
                    edits.add(checkNotNull(payload))
                    respond(request.requestId, buildJsonObject {
                        if (edits.size == 1) {
                            putJsonObject("task") { put("id", "a"); put("name", "Revised"); put("updatedAt", 56) }
                        } else {
                            put("conflict", true)
                        }
                    })
                }
                RemoteRequestMethod.AutomationHistory -> {
                    val before = payload?.get("before")?.jsonPrimitive?.content.orEmpty()
                    cursors.add(before)
                    respond(request.requestId, buildJsonObject {
                        put("hasMore", before.isEmpty())
                        putJsonArray("records") {
                            add(buildJsonObject {
                                put("id", if (before.isEmpty()) "r1" else "r2")
                                put("startedAt", 3000)
                                if (before.isEmpty()) {
                                    put("status", "failed"); put("sessionId", "s1")
                                    put("durationMs", 0); put("notificationFailed", true)
                                } else {
                                    put("status", "missed"); put("missedCount", 3)
                                    put("missedUntil", 3200)
                                }
                            })
                        }
                    })
                }
                else -> fallback(this, request)
            }
        }
        val mirror = mirror(desktop)
        assertTrue(mirror.pairWithCode(desktop.invite()))
        assertTrue(eventually { mirror.state.value.projects.size == 2 })
        desktop.emit(RemoteEventName.DeviceStatus, buildJsonObject { put("deviceName", "Desk"); put("automations", true) })
        assertTrue(eventually { mirror.state.value.link.desktop?.automations == true })
        mirror.refreshAutomations()
        val task = mirror.state.value.automations.single()
        val policy = checkNotNull(task.policy)
        assertTrue(policy.notifyClaw)
        assertEquals(30, policy.precheckTimeoutSeconds)
        assertEquals(2L, policy.webhooks?.count)
        assertEquals(RemoteAutomationPolicy.Delivery.Failure, policy.webhooks?.delivery)
        val edit = RemoteAutomationCreateRequest("Revised", "Report", "interval", everyMinutes = 32)
        assertEquals(WorkspaceSaveResult.Failed, mirror.updateAutomation(task, edit))
        assertNull(mirror.automationHistory("a", null))
        assertTrue(edits.isEmpty() && cursors.isEmpty())
        desktop.emit(RemoteEventName.DeviceStatus, buildJsonObject {
            put("deviceName", "Desk"); put("automations", true); put("automationManagement", true)
        })
        assertTrue(eventually { mirror.state.value.link.desktop?.automationManagement == true })
        assertEquals(WorkspaceSaveResult.Saved, mirror.updateAutomation(task, edit))
        assertEquals(setOf("id", "updatedAt", "name", "prompt"), edits.single().keys)
        val weekly = edit.copy(scheduleKind = "weekly", weekdays = listOf(0, 4), projectCwd = "/code/astravia")
        assertEquals(WorkspaceSaveResult.Conflict, mirror.updateAutomation(task, weekly))
        assertEquals("[0,4]", (edits.last()["timing"] as JsonObject)["weekdays"].toString())
        assertEquals(JsonPrimitive("/code/astravia"), edits.last()["projectCwd"])
        assertEquals("Revised", mirror.state.value.automations.first().name)
        val first = checkNotNull(mirror.automationHistory("a", null))
        assertEquals("s1", first.records.single().sessionId)
        assertEquals(0L, first.records.single().durationMs)
        assertTrue(first.records.single().notificationFailed)
        assertEquals("failed", first.records.single().status)
        assertTrue(first.hasMore)
        val next = checkNotNull(mirror.automationHistory("a", first.records.last().id))
        assertEquals(3, next.records.single().missedCount)
        assertEquals(3200L, next.records.single().missedUntil)
        assertNull(next.records.single().durationMs)
        assertFalse(next.hasMore)
        assertEquals(listOf("", "r1"), cursors)
    }

    @Test
    fun changingMemoryTargetRejectsStaleResponsesAndWritesToTheSelectedProjectOnly() =
        runTest {
            val desktop = scriptedDesktop()
            val fallback = desktop.handler
            val paused = CompletableDeferred<Unit>()
            val started = CompletableDeferred<Unit>()
            val writes = mutableListOf<JsonObject>()
            desktop.handler = { request ->
                val payload = request.payload as? JsonObject
                when (request.method) {
                    RemoteRequestMethod.ProjectList -> respond(request.requestId, buildJsonObject {
                        putJsonArray("projects") {
                            add(project("/first", "First", "project"))
                            add(project("/target", "Target", "project"))
                        }
                    })
                    RemoteRequestMethod.MemoryRead -> {
                        val cwd = payload?.get("cwd")?.jsonPrimitive?.content
                        if (cwd == "/first") {
                            started.complete(Unit)
                            paused.await()
                        }
                        respond(request.requestId, buildJsonObject {
                            putJsonObject("user") { put("content", "User") }
                            putJsonObject("project") { put("content", cwd.orEmpty()) }
                        })
                    }
                    RemoteRequestMethod.MemoryWrite -> {
                        writes += checkNotNull(payload)
                        respond(request.requestId, buildJsonObject { put("ok", true) })
                    }
                    else -> fallback(this, request)
                }
            }
            val mirror = mirror(desktop)
            assertTrue(mirror.pairWithCode(desktop.invite()))
            assertTrue(eventually { mirror.state.value.projects.size == 2 })
            desktop.emit(RemoteEventName.DeviceStatus, buildJsonObject { put("deviceName", "Desk"); put("memory", true) })
            assertTrue(eventually { mirror.state.value.link.desktop?.memory == true })
            val older = async { mirror.loadMemory("/first") }
            started.await()
            assertFalse(mirror.saveMemory("project", "premature", "/first"))
            mirror.loadMemory("/target")
            paused.complete(Unit)
            older.await()
            assertEquals("/target", mirror.state.value.memory?.project?.content)
            assertFalse(mirror.saveMemory("project", "wrong", "/first"))
            assertTrue(mirror.saveMemory("project", "new", "/target"))
            assertEquals(JsonPrimitive("/target"), writes.single()["cwd"])
            assertEquals(JsonPrimitive("new"), writes.single()["content"])
        }

    @Test
    fun pairsPromptsAnswersAndUnpairs() =
        runTest {
            val desktop = scriptedDesktop()
            val device = Device()
            val mirror = mirror(desktop, device)
            assertTrue(mirror.state.value.ready && !mirror.state.value.paired)

            assertTrue(mirror.pairWithCode(desktop.invite()))
            assertTrue(mirror.state.value.paired)
            assertEquals("MacBook Pro", mirror.state.value.desktop?.desktopName)
            assertTrue(eventually { mirror.state.value.online })
            assertTrue(eventually { mirror.state.value.sessions.map { it.id } == listOf("s1") })

            assertEquals("s2", mirror.sendPrompt(null, "  帮我写周报 "))
            assertTrue(eventually { mirror.state.value.transcript("s2").pendingQuestion?.requestId == "q1" })
            val transcript = mirror.state.value.transcript("s2")
            assertEquals(2, transcript.items.size)
            val user = transcript.items.first() as TranscriptItem.User
            assertEquals("帮我写周报", user.text)
            assertEquals(5L, user.at, "the desktop's copy replaced the optimistic bubble")
            val turn = (transcript.items.last() as TranscriptItem.Assistant).turn
            assertEquals("好的，已完成", turn.text)
            assertEquals(listOf("web_search"), turn.tools.map { it.toolName })
            assertEquals(RemoteSessionStatus.WaitingInput, mirror.state.value.session("s2")?.status)
            assertEquals("帮我写周报", mirror.state.value.session("s2")?.title)

            mirror.respond("s2", "q1", listOf(RemoteQuestionAnswer("要发邮件吗？", listOf("发"))))
            assertTrue(eventually { mirror.state.value.transcript("s2").sessionState.status == RemoteSessionStatus.Completed })
            assertNull(mirror.state.value.transcript("s2").pendingQuestion)
            assertEquals(RemoteSessionStatus.Completed, mirror.state.value.session("s2")?.status, "the list is not put back to running")
            assertEquals(1, device.turnEnds)

            mirror.openSession("s1")
            assertEquals(1, mirror.state.value.transcript("s1").items.size)

            mirror.unpair()
            assertFalse(mirror.state.value.paired)
            assertEquals(UnlinkReason.UnpairedHere, mirror.state.value.unlinked)
            assertTrue(mirror.state.value.sessions.isNotEmpty(), "unpairing takes nothing off the phone")
            assertEquals(LinkStatus.Offline, mirror.state.value.link.status, "unpairing is not a new connection attempt")
            assertTrue(
                eventually { mirror.state.value.link.status == LinkStatus.Offline && !mirror.state.value.paired },
                "a late frame from the closed link must not look like connecting",
            )
            assertTrue(eventually { desktop.openSockets == 0 }, "unpairing closes the link")
        }

    @Test
    fun startsANewSessionInTheChosenProjectAndRemembersTheProjects() =
        runTest {
            val desktop = scriptedDesktop()
            val device = Device()
            val mirror = mirror(desktop, device)
            assertTrue(mirror.pairWithCode(desktop.invite()))
            assertTrue(eventually { mirror.state.value.projects.map { it.cwd } == listOf("/conv", "/code/astravia") })
            assertEquals("/conv", mirror.state.value.conversationCwd)

            assertEquals("s2", mirror.sendPrompt(null, "跑一下测试", place = ProjectScope.Project("/code/astravia")))
            assertEquals("/code/astravia", mirror.state.value.session("s2")?.projectCwd)
            assertTrue(eventually { mirror.state.value.count(SessionStatusGroup.Waiting) == 1 })
            val visible = SessionFilter(scope = ProjectScope.Project("/code/astravia")).apply(mirror.state.value.sessions, mirror.state.value.conversationCwd)
            assertEquals(listOf("s2"), visible.map { it.id })

            mirror.setActive(false)
            val relaunched = mirror(desktop, device)
            assertEquals("/conv", relaunched.state.value.conversationCwd, "the project list survives a relaunch before the link is up")
            relaunched.unpair()
            assertEquals("/conv", relaunched.state.value.conversationCwd, "the earlier sessions still read by project after unpairing")
        }

    @Test
    fun followsTheDesktopToAnotherRelayWithoutLosingTheChats() =
        runTest {
            val desktop = scriptedDesktop()
            val device = Device()
            val mirror = mirror(desktop, device)
            assertTrue(mirror.pairWithCode(desktop.invite(relay = "wss://relay.example")))
            assertTrue(eventually { mirror.state.value.online && mirror.state.value.sessions.isNotEmpty() })
            val sessions = mirror.state.value.sessions

            desktop.emit(RemoteEventName.DeviceStatus, buildJsonObject {
                put("deviceName", "MacBook Pro")
                putJsonArray("lanEndpoints") {}
                put("relayEnabled", true)
                put("runningSessionCount", 0)
                put("relayBaseUrl", "wss://relay.mine.test")
            })
            assertTrue(eventually { mirror.state.value.desktop?.relayBaseUrl == "wss://relay.mine.test" })
            assertTrue(eventually { desktop.opened.any { it.startsWith("wss://relay.mine.test/") } }, "the link reconnects through the new relay")
            assertTrue(eventually { mirror.state.value.online })
            assertEquals(sessions.map { it.id }, mirror.state.value.sessions.map { it.id }, "the chats stay while it moves")
            assertTrue(mirror.viewerUrl()!!.startsWith("wss://relay.mine.test/"))

            val relaunched = mirror(desktop, device)
            assertEquals("wss://relay.mine.test", relaunched.state.value.desktop?.relayBaseUrl, "the new relay is remembered")
        }

    @Test
    fun uploadsAttachmentsOneByOneBeforeThePromptAndKeepsThemOnTheBubble() =
        runTest {
            val desktop = scriptedDesktop()
            val mirror = mirror(desktop)
            assertTrue(mirror.pairWithCode(desktop.invite()))
            assertTrue(eventually { mirror.state.value.online })

            val photo = PromptAttachment(AttachmentKind.Image, "photo-1.jpg", "image/jpeg", byteArrayOf(1, 2, 3))
            val notes = PromptAttachment(AttachmentKind.File, "notes.txt", "text/plain", "hi".encodeToByteArray())
            assertEquals("s2", mirror.sendPrompt(null, "看看这些", attachments = listOf(photo, notes)))
            val sent = desktop.requests.filter { it.method == RemoteRequestMethod.SessionUpload || it.method == RemoteRequestMethod.SessionPrompt }
            assertEquals(
                listOf(RemoteRequestMethod.SessionUpload, RemoteRequestMethod.SessionUpload, RemoteRequestMethod.SessionPrompt),
                sent.map { it.method },
            )
            val firstUpload = sent.first().payload as JsonObject
            assertEquals("photo-1.jpg", firstUpload["name"]?.jsonPrimitive?.content)
            assertEquals("AQID", firstUpload["data"]?.jsonPrimitive?.content)
            assertEquals(JsonArray(listOf(JsonPrimitive("up-1"), JsonPrimitive("up-2"))), (sent.last().payload as JsonObject)["attachments"])

            // The desktop echoes the prompt without attachments; the bubble keeps what this phone sent.
            assertTrue(
                eventually {
                    val first = mirror.state.value.transcript("s2").items.firstOrNull() as? TranscriptItem.User
                    first != null && !first.id.startsWith("local") && first.attachments.size == 2
                },
            )
            assertEquals(
                listOf(TranscriptAttachment(AttachmentKind.Image, "photo-1.jpg"), TranscriptAttachment(AttachmentKind.File, "notes.txt")),
                (mirror.state.value.transcript("s2").items.first() as TranscriptItem.User).attachments,
            )
        }

    /** A desktop only acknowledges the next contiguous bytes on the same upload. */
    private class UploadReceiver(private val expected: ByteArray) {
        private var received = 0

        fun accept(payload: JsonObject): JsonObject? {
            assertNull(payload["data"])
            val chunk = payload.getValue("chunk") as JsonObject
            assertEquals(JsonPrimitive(expected.size), chunk["total"])
            assertEquals(JsonPrimitive(received), chunk["offset"])
            if (received == 0) assertNull(chunk["transferId"]) else assertEquals(JsonPrimitive("transfer"), chunk["transferId"])
            val data = Base64.decode(chunk.getValue("data").jsonPrimitive.content)
            assertTrue(data.size in 1..RemoteApi.MAX_UPLOAD_BYTES)
            assertContentEquals(expected.copyOfRange(received, received + data.size), data)
            received += data.size
            if (received == expected.size) return null
            return buildJsonObject {
                put("transferId", "transfer")
                put("nextOffset", received)
            }
        }
    }

    @Test
    fun largeAttachmentWaitsForDesktopSupportAndTheFinalReceiptBeforeSending() =
        runTest {
            val desktop = scriptedDesktop()
            val fallback = desktop.handler
            val data = ByteArray(700 * 1024 + 1) { (it % 251).toByte() }
            val draft = PromptDraft("Read this file").adding(PromptAttachment(AttachmentKind.File, "notes.pdf", "application/pdf", data))
            val receiver = UploadReceiver(data)
            val lastChunk = CompletableDeferred<Unit>()
            val finish = CompletableDeferred<Unit>()
            desktop.handler = { request ->
                when (request.method) {
                    RemoteRequestMethod.SessionUpload -> {
                        assertEquals("s2", request.sessionId)
                        val payload = request.payload as JsonObject
                        assertEquals(JsonPrimitive("notes.pdf"), payload["name"])
                        val progress = receiver.accept(payload)
                        if (progress == null) {
                            lastChunk.complete(Unit)
                            finish.await()
                        }
                        respond(request.requestId, progress ?: buildJsonObject { put("uploadId", "complete") })
                    }
                    RemoteRequestMethod.SessionPrompt -> {
                        assertEquals("s2", request.sessionId)
                        assertEquals(JsonArray(listOf(JsonPrimitive("complete"))), (request.payload as JsonObject)["attachments"])
                        fallback(this, request)
                    }
                    else -> fallback(this, request)
                }
            }
            val mirror = mirror(desktop)
            assertTrue(mirror.pairWithCode(desktop.invite()))
            assertTrue(eventually { mirror.state.value.online })
            val failed = CompletableDeferred<Unit>()
            val rejected = assertNotNull(mirror.startSession(draft.text, attachments = draft.attachments) { failed.complete(Unit) })
            assertTrue(eventually { failed.isCompleted })
            assertEquals(MirrorError.DesktopUpdateRequired, mirror.state.value.lastError)
            assertFalse(mirror.state.value.isStarting(rejected))
            assertNull(mirror.sendPrompt(null, draft.text, attachments = draft.attachments))
            assertTrue(methods(desktop, RemoteRequestMethod.SessionCreate, RemoteRequestMethod.SessionUpload, RemoteRequestMethod.SessionPrompt).isEmpty())

            mirror.clearError()
            desktop.emit(RemoteEventName.DeviceStatus, buildJsonObject { put("deviceName", "Desk"); put("chunkedUploads", true) })
            assertTrue(eventually { mirror.state.value.link.desktop?.chunkedUploads == true })
            val pending = assertNotNull(mirror.startSession(draft.text, attachments = draft.attachments))
            assertTrue(eventually { lastChunk.isCompleted })
            assertTrue(mirror.state.value.isStarting(pending))
            assertTrue(desktop.requests.count { it.method == RemoteRequestMethod.SessionUpload } >= 2)
            assertTrue(desktop.requests.none { it.method == RemoteRequestMethod.SessionPrompt })
            finish.complete(Unit)
            assertTrue(eventually { !mirror.state.value.isStarting(pending) && mirror.state.value.transcript("s2").pendingQuestion != null })
            assertEquals("s2", mirror.state.value.resolve(pending))
            val bubble = mirror.state.value.transcript("s2").items.first() as TranscriptItem.User
            assertEquals(draft.text, bubble.text)
            assertEquals(listOf(TranscriptAttachment(AttachmentKind.File, "notes.pdf")), bubble.attachments)
            assertNull(mirror.state.value.lastError)
        }

    @Test
    fun processingRecordsRequireSupportAndAnExactReply() = runTest {
        val desktop = scriptedDesktop()
        val fallback = desktop.handler
        val key = "a".repeat(24)
        val older = "b".repeat(24)
        val requests = mutableListOf<String>()
        desktop.handler = { request ->
            if (request.method == RemoteRequestMethod.KnowledgeRecords) {
                val id = (request.payload as? JsonObject)?.get("id")?.jsonPrimitive?.content
                requests.add(id ?: "latest")
                respond(request.requestId, buildJsonObject {
                    if (requests.size == 1) put("record", JsonNull)
                    else put("record", buildJsonObject {
                        put("id", key)
                        put("olderId", older)
                        put("updatedAt", 20)
                        put("truncated", false)
                        putJsonArray("items") {
                            add(buildJsonObject { put("kind", if (requests.size > 3) "future" else "timeout"); put("text", "") })
                        }
                    })
                })
            } else fallback(this, request)
        }
        val mirror = mirror(desktop)
        assertTrue(mirror.pairWithCode(desktop.invite()))
        assertTrue(eventually { mirror.state.value.projects.size == 2 })
        assertEquals(KnowledgeRecordResult.Failed, mirror.knowledgeRecord(null))
        assertTrue(requests.isEmpty())
        desktop.emit(RemoteEventName.DeviceStatus, buildJsonObject {
            put("deviceName", "Desk"); put("knowledge", true); put("knowledgeRecords", true)
        })
        assertTrue(eventually { mirror.state.value.link.desktop?.knowledgeRecords == true })
        assertEquals(KnowledgeRecordResult.Empty, mirror.knowledgeRecord(null))
        val latest = mirror.knowledgeRecord(null) as KnowledgeRecordResult.Record
        assertEquals(KnowledgeRecordResult.Kind.Timeout, latest.items.single().kind)
        assertEquals(KnowledgeRecordResult.Failed, mirror.knowledgeRecord(latest.olderId))
        assertEquals(KnowledgeRecordResult.Failed, mirror.knowledgeRecord(key))
        assertEquals(listOf("latest", "latest", older, key), requests)
        mirror.unpair()
    }

    @Test
    fun aLargeKnowledgeDocumentCanBeUploadedAndReadBackInRanges() =
        runTest {
            val desktop = scriptedDesktop()
            val fallback = desktop.handler
            val data = ByteArray(700 * 1024 + 1) { (it % 233).toByte() }
            val receiver = UploadReceiver(data)
            var uploaded = false
            desktop.handler = { request ->
                when (request.method) {
                    RemoteRequestMethod.KnowledgeUpload -> {
                        val payload = request.payload as JsonObject
                        assertEquals(JsonPrimitive("kb"), payload["kbId"])
                        assertEquals(JsonPrimitive("book.pdf"), payload["name"])
                        val progress = receiver.accept(payload)
                        uploaded = progress == null
                        respond(request.requestId, progress ?: buildJsonObject { put("uploaded", true) })
                    }
                    RemoteRequestMethod.KnowledgeRead -> {
                        assertTrue(uploaded)
                        val payload = request.payload as JsonObject
                        assertEquals(JsonPrimitive("kb"), payload["kbId"])
                        assertEquals(JsonPrimitive("book.pdf"), payload["relPath"])
                        assertNull(payload["path"])
                        val offset = payload.getValue("offset").jsonPrimitive.int
                        if (offset > 0) assertEquals(JsonPrimitive(42.0), payload["modifiedAt"])
                        respond(request.requestId, buildJsonObject {
                            put("name", "book.pdf")
                            put("mimeType", "application/pdf")
                            put("offset", offset)
                            put("totalSize", data.size)
                            put("modifiedAt", 42.0)
                            put("data", Base64.encode(data, offset, minOf(offset + 128 * 1024, data.size)))
                        })
                    }
                    else -> fallback(this, request)
                }
            }
            val mirror = mirror(desktop)
            assertTrue(mirror.pairWithCode(desktop.invite()))
            assertTrue(eventually { mirror.state.value.online })
            desktop.emit(RemoteEventName.DeviceStatus, buildJsonObject {
                put("deviceName", "Desk")
                put("chunkedUploads", true)
                put("knowledge", true)
            })
            assertTrue(eventually { mirror.state.value.link.desktop?.knowledge == true })
            assertTrue(mirror.uploadKnowledgeFile("kb", "book.pdf", data))
            val file = assertNotNull(mirror.readKnowledgeFile("kb", "book.pdf"))
            assertEquals("book.pdf", file.name)
            assertEquals("application/pdf", file.mimeType)
            assertContentEquals(data, file.decodeBytes())
        }

    @Test
    fun checksDirectoryAndPairingBeforeSubmittingAndAccountsForEverySelectedSource() =
        runTest {
            val desktop = scriptedDesktop()
            val fallback = desktop.handler
            val revision = "a".repeat(64)
            var wrongFolder = false
            var busy = true
            var malformed = false
            var hasWiki = true
            desktop.handler = { request ->
                when (request.method) {
                    RemoteRequestMethod.KnowledgeDir -> respond(request.requestId, buildJsonObject {
                        put("kbId", "lib")
                        put("relPath", if (wrongFolder) "other" else "docs")
                        putJsonArray("entries") {
                            listOf("guide.md", "notes.md").forEach { name ->
                                add(buildJsonObject {
                                    put("id", "docs/$name")
                                    put("name", name)
                                    put("type", "file")
                                    put("hasWiki", hasWiki || name == "notes.md")
                                    put("revision", revision)
                                })
                            }
                        }
                    })
                    RemoteRequestMethod.KnowledgeBatch -> {
                        val payload = request.payload as JsonObject
                        assertEquals(JsonPrimitive("deleteWiki"), payload["action"])
                        assertEquals(JsonPrimitive("docs"), payload["relPath"])
                        assertEquals(JsonPrimitive("lib"), payload["kbId"])
                        val items = payload.getValue("items") as JsonArray
                        assertEquals(2, items.size)
                        assertEquals(JsonPrimitive(revision), (items.first() as JsonObject)["revision"])
                        if (busy) fail(request.requestId, RemoteErrorCode.Busy, "organizing")
                        else {
                            hasWiki = false
                            respond(request.requestId, buildJsonObject {
                                putJsonArray("applied") { add(JsonPrimitive("docs/guide.md")) }
                                putJsonArray("failed") { add(JsonPrimitive(if (malformed) "docs/guide.md" else "docs/notes.md")) }
                            })
                        }
                    }
                    else -> fallback(this, request)
                }
            }
            val mirror = mirror(desktop)
            assertTrue(mirror.pairWithCode(desktop.invite()))
            assertTrue(eventually { mirror.state.value.online })
            suspend fun advertise(allowed: Boolean) {
                desktop.emit(RemoteEventName.DeviceStatus, buildJsonObject {
                    put("deviceName", "Desk")
                    put("knowledge", true)
                    put("knowledgeBatch", allowed)
                })
                assertTrue(eventually { mirror.state.value.link.desktop?.knowledgeBatch == allowed })
            }
            advertise(false)
            val pairing = assertNotNull(mirror.state.value.desktop).pairingId
            val rows = assertNotNull(mirror.listKnowledgeDir("lib", "docs"))
            val batch = KnowledgeBatch(pairing, "lib", "docs", KnowledgeChange.DeleteWiki, rows)
            assertEquals(KnowledgeBatchResult.Uncertain, mirror.applyKnowledgeBatch(batch))
            advertise(true)
            wrongFolder = true
            assertNull(mirror.listKnowledgeDir("lib", "docs"))
            wrongFolder = false
            assertEquals(KnowledgeBatchResult.Uncertain, mirror.applyKnowledgeBatch(batch.copy(pairingId = "other")))
            assertEquals(KnowledgeBatchResult.Uncertain, mirror.applyKnowledgeBatch(batch.copy(entries = rows + rows)))
            assertEquals(KnowledgeBatchResult.Uncertain, mirror.applyKnowledgeBatch(batch.copy(entries = listOf(rows[0].copy(revision = null)))))
            assertTrue(methods(desktop, RemoteRequestMethod.KnowledgeBatch).isEmpty())
            assertEquals(KnowledgeBatchResult.Busy, mirror.applyKnowledgeBatch(batch))
            busy = false
            assertEquals(KnowledgeBatchResult.Confirmed(setOf("docs/notes.md")), mirror.applyKnowledgeBatch(batch))
            val sources = assertNotNull(mirror.listKnowledgeDir("lib", "docs"))
            assertEquals(listOf(false, true), sources.map { it.hasWiki })
            malformed = true
            assertEquals(KnowledgeBatchResult.Uncertain, mirror.applyKnowledgeBatch(batch))
        }

    @Test
    fun showsThePromptRunningBeforeUploadsAndTakesItBackWhenTheDesktopRefuses() =
        runTest {
            val desktop = scriptedDesktop()
            val scripted = desktop.handler
            val uploadGate = CompletableDeferred<Unit>()
            desktop.handler = { request ->
                when (request.method) {
                    RemoteRequestMethod.SessionUpload -> {
                        uploadGate.await()
                        scripted(request)
                    }
                    RemoteRequestMethod.SessionPrompt -> fail(request.requestId, RemoteErrorCode.Busy, "Desktop session is already processing a turn")
                    else -> scripted(request)
                }
            }
            val mirror = mirror(desktop)
            assertTrue(mirror.pairWithCode(desktop.invite()))
            assertTrue(eventually { mirror.state.value.sessions.any { it.id == "s1" } })

            val photo = PromptAttachment(AttachmentKind.Image, "photo-1.jpg", "image/jpeg", byteArrayOf(1, 2, 3))
            val sending = async { mirror.sendPrompt("s1", "看看这张", attachments = listOf(photo)) }
            assertTrue(
                eventually { mirror.state.value.transcript("s1").items.any { it is TranscriptItem.User && it.text == "看看这张" } },
                "the prompt shows while the photo is still uploading",
            )
            assertEquals(RemoteSessionStatus.Running, mirror.state.value.transcript("s1").sessionState.status)
            assertEquals(RemoteSessionStatus.Running, mirror.state.value.session("s1")?.status)

            uploadGate.complete(Unit)
            assertNull(sending.await(), "a refused prompt was not sent")
            assertTrue(mirror.state.value.transcript("s1").items.none { it is TranscriptItem.User && it.text == "看看这张" }, "the refused prompt is taken back")
            assertEquals(RemoteSessionStatus.Idle, mirror.state.value.transcript("s1").sessionState.status)
            assertEquals(RemoteSessionStatus.Completed, mirror.state.value.session("s1")?.status)
            assertTrue(mirror.state.value.lastError != null)
        }

    @Test
    fun listsModelsAndSwitchesModelAndThinkingLevel() =
        runTest {
            val desktop = scriptedDesktop()
            val mirror = mirror(desktop)
            assertTrue(mirror.pairWithCode(desktop.invite()))
            assertTrue(eventually { mirror.state.value.sessions.map { it.id } == listOf("s1") })

            mirror.loadModels("s1")
            assertEquals(listOf("anthropic/claude-fable-5-1", "zai/glm-5"), mirror.state.value.models["s1"]?.map { it.key })
            assertTrue(mirror.configure("s1", modelKey = "zai/glm-5", thinkingLevel = "max"))
            assertEquals("zai/glm-5", mirror.state.value.transcript("s1").sessionState.modelKey)
            assertEquals("max", mirror.state.value.transcript("s1").sessionState.thinkingLevel)
            assertFalse(mirror.configure("s1"), "nothing to change sends nothing")
            mirror.loadModels("old-desktop")
            assertNull(mirror.state.value.models["old-desktop"])
            assertNull(mirror.state.value.lastError, "a desktop without model.list leaves the title as is, without an alert")
        }

    @Test
    fun startsANewSessionOnTheChosenModel() =
        runTest {
            val desktop = scriptedDesktop()
            val mirror = mirror(desktop)
            assertTrue(mirror.pairWithCode(desktop.invite()))
            assertTrue(eventually { mirror.state.value.sessions.map { it.id } == listOf("s1") })

            mirror.loadNewSessionModels()
            assertEquals(listOf("anthropic/claude-fable-5-1", "zai/glm-5"), mirror.state.value.newSessionModels.map { it.key })
            assertEquals("s1", desktop.requests.last { it.method == RemoteRequestMethod.ModelList }.sessionId, "borrowed from the most recent session")

            assertEquals("s2", mirror.sendPrompt(null, "你好", modelKey = "zai/glm-5", thinkingLevel = "max"))
            assertEquals(
                listOf(RemoteRequestMethod.SessionCreate, RemoteRequestMethod.SessionConfigure, RemoteRequestMethod.SessionPrompt),
                methods(desktop, RemoteRequestMethod.SessionCreate, RemoteRequestMethod.SessionConfigure, RemoteRequestMethod.SessionPrompt),
                "model and level go out in one configure",
            )
            assertEquals("s2", desktop.requests.first { it.method == RemoteRequestMethod.SessionConfigure }.sessionId)
            assertEquals("zai/glm-5", mirror.state.value.transcript("s2").sessionState.modelKey)
            assertEquals("max", mirror.state.value.transcript("s2").sessionState.thinkingLevel)

            assertNotNull(mirror.sendPrompt(null, "再来", place = ProjectScope.Project("/code/astravia")))
            assertEquals(1, desktop.requests.count { it.method == RemoteRequestMethod.SessionConfigure }, "no choice leaves the desktop's defaults untouched")
        }

    @Test
    fun openingAJustStartedSessionKeepsItsPrompt() =
        runTest {
            val desktop = scriptedDesktop()
            val mirror = mirror(desktop)
            assertTrue(mirror.pairWithCode(desktop.invite()))
            assertTrue(eventually { mirror.state.value.sessions.map { it.id } == listOf("s1") })

            val localId = assertNotNull(mirror.startSession("你好"))
            assertTrue(eventually { !mirror.state.value.isStarting(localId) && mirror.state.value.resolve(localId) == "s2" })
            assertTrue(eventually { mirror.state.value.transcript("s2").items.size >= 2 })

            // The chat opens the session as soon as the prompt is out; the desktop's history
            // (the fake's never has "你好") may not have it yet and must not replace the chat.
            mirror.openSession("s2")
            assertTrue(desktop.requests.any { it.method == RemoteRequestMethod.SessionOpen && it.sessionId == "s2" })
            assertTrue(desktop.requests.none { it.method == RemoteRequestMethod.SessionHistory && it.sessionId == "s2" })
            assertEquals("你好", (mirror.state.value.transcript("s2").items.first() as? TranscriptItem.User)?.text, "the prompt stays")
            assertTrue(mirror.state.value.session("s2")?.live == true)

            mirror.openSession("s2")
            assertTrue(desktop.requests.any { it.method == RemoteRequestMethod.SessionHistory && it.sessionId == "s2" }, "only the first opening skips history")
        }

    @Test
    fun listsSkillsPerProjectAndGlobalOnesForConversations() =
        runTest {
            val desktop = scriptedDesktop()
            val asked = mutableListOf<String?>()
            val scripted = desktop.handler
            desktop.handler = { request ->
                if (request.method == RemoteRequestMethod.SkillList) {
                    val cwd = (request.payload as? JsonObject)?.get("cwd")?.jsonPrimitive?.content
                    asked += cwd
                    respond(
                        request.requestId,
                        buildJsonObject {
                            putJsonArray("skills") {
                                add(buildJsonObject { put("name", if (cwd == null) "global" else "project"); put("description", ""); put("type", "skill"); put("source", "user") })
                            }
                        },
                    )
                } else {
                    scripted(request)
                }
            }
            val mirror = mirror(desktop)
            assertTrue(mirror.pairWithCode(desktop.invite()))
            assertTrue(eventually { mirror.state.value.online })

            mirror.loadSkills("/code/astravia")
            mirror.loadSkills(null)
            assertEquals(listOf<String?>("/code/astravia", null), asked)
            assertEquals(listOf("project"), mirror.state.value.skillCatalog("/code/astravia").options?.map { it.name })
            assertEquals(listOf("global"), mirror.state.value.skillCatalog(null).options?.map { it.name })

            desktop.reachable = false
            desktop.dropConnections()
            assertTrue(eventually { !mirror.state.value.online })
            mirror.loadSkills(null)
            assertTrue(mirror.state.value.skillCatalog(null).failed)
            assertEquals(listOf("global"), mirror.state.value.skillCatalog(null).options?.map { it.name }, "the last list stays")
        }

    @Test
    fun browsesAndReadsTheSessionsFilesOnlyFromADesktopThatServesThem() =
        runTest {
            val desktop = scriptedDesktop()
            val scripted = desktop.handler
            desktop.handler = { request ->
                when (request.method) {
                    RemoteRequestMethod.FileList ->
                        respond(
                            request.requestId,
                            buildJsonObject {
                                put("path", "")
                                putJsonArray("entries") {
                                    add(buildJsonObject { put("name", "b.md"); put("path", "b.md"); put("isDirectory", false); put("size", 5); put("modifiedAt", 1) })
                                    add(buildJsonObject { put("name", "src"); put("path", "src"); put("isDirectory", true); put("size", 0); put("modifiedAt", 1) })
                                }
                            },
                        )
                    RemoteRequestMethod.FileStat ->
                        respond(
                            request.requestId,
                            buildJsonObject {
                                putJsonObject("file") {
                                    put("name", "b.md"); put("path", "b.md"); put("isDirectory", false); put("size", 5); put("modifiedAt", 1)
                                    put("mimeType", "text/markdown"); put("displayPath", "~/astravia/b.md")
                                }
                            },
                        )
                    RemoteRequestMethod.FileRead ->
                        respond(
                            request.requestId,
                            buildJsonObject { put("data", "IyBIaQ=="); put("offset", 0); put("totalSize", 4); put("modifiedAt", 1); put("mimeType", "text/markdown") },
                        )
                    else -> scripted(request)
                }
            }
            val mirror = mirror(desktop)
            assertTrue(mirror.pairWithCode(desktop.invite()))
            assertTrue(eventually { mirror.state.value.online })
            desktop.emit(RemoteEventName.DeviceStatus, buildJsonObject { put("deviceName", "MacBook Pro") })
            testScheduler.runCurrent()
            val old = runCatching { mirror.listFiles("s1", "") }.exceptionOrNull() as? FileViewException
            assertEquals(FileViewError.UnsupportedDesktop, old?.reason, "an older desktop is not asked")

            desktop.emit(RemoteEventName.DeviceStatus, buildJsonObject { put("deviceName", "MacBook Pro"); put("fileRead", true) })
            assertTrue(eventually { mirror.state.value.link.desktop?.fileRead == true })
            assertEquals(listOf("src", "b.md"), mirror.listFiles("s1", "").map { it.name }, "folders first")
            val info = mirror.statFile("s1", "./b.md")
            assertEquals("~/astravia/b.md", info.displayPath)
            assertEquals("# Hi", mirror.readFile("s1", info).data.decodeToString())
            mirror.readFile("s1", info)
            assertEquals(1, desktop.requests.count { it.method == RemoteRequestMethod.FileRead }, "an unchanged file is read once")
        }

    @Test
    fun editsTheBoundFileWithoutTrimmingAndReloadsEvenWhenStatDidNotChange() =
        runTest {
            val desktop = scriptedDesktop()
            val scripted = desktop.handler
            var text = "  old\r\n"
            var version = "a".repeat(64)
            desktop.handler = { request ->
                val payload = request.payload as? JsonObject
                when (request.method) {
                    RemoteRequestMethod.FileRead -> respond(
                        request.requestId,
                        buildJsonObject {
                            put("data", Base64.encode(text.encodeToByteArray()))
                            put("offset", 0)
                            put("totalSize", text.encodeToByteArray().size)
                            put("modifiedAt", 1)
                            put("mimeType", "text/plain")
                        },
                    )
                    RemoteRequestMethod.FileEdit -> respond(request.requestId, buildJsonObject { put("text", text); put("version", version) })
                    RemoteRequestMethod.FileSave -> {
                        if (payload?.get("version") != JsonPrimitive(version)) {
                            fail(request.requestId, RemoteErrorCode.FileChanged, "changed")
                        } else {
                            text = requireNotNull(payload).getValue("text").jsonPrimitive.content
                            version = "b".repeat(64)
                            respond(request.requestId, buildJsonObject { put("version", version) })
                        }
                    }
                    else -> scripted(request)
                }
            }
            val mirror = mirror(desktop)
            assertTrue(mirror.pairWithCode(desktop.invite()))
            assertTrue(eventually { mirror.state.value.online })
            val path = "doc/a.txt"
            val info = org.astravia.android.domain.remote.RemoteFileInfo("a.txt", path, false, 7, 1.0, "text/plain", path)
            desktop.emit(RemoteEventName.DeviceStatus, buildJsonObject { put("deviceName", "Desk"); put("fileRead", true) })
            assertTrue(eventually { mirror.state.value.link.desktop?.fileRead == true })
            assertEquals(text, mirror.readFile("s1", info).data.decodeToString())
            assertNull(mirror.state.value.link.desktop?.fileWrite)
            assertTrue(runCatching { mirror.editFile("s1", path) }.isFailure)
            desktop.emit(RemoteEventName.DeviceStatus, buildJsonObject { put("deviceName", "Desk"); put("fileRead", true); put("fileWrite", false) })
            assertTrue(eventually { mirror.state.value.link.desktop?.fileWrite == false })
            assertTrue(runCatching { mirror.editFile("s1", path) }.isFailure)
            desktop.emit(RemoteEventName.DeviceStatus, buildJsonObject { put("deviceName", "Desk"); put("fileRead", true); put("fileWrite", true) })
            assertTrue(eventually { mirror.state.value.link.desktop?.fileWrite == true })
            assertTrue(runCatching { mirror.fetchGitDiff("s1", path) }.isFailure)
            assertTrue(runCatching { mirror.editFile("s1", "../x.txt") }.isFailure)
            assertTrue(runCatching { mirror.editFile("", path) }.isFailure)
            val snapshot = mirror.editFile("s1", path)
            assertEquals("  old\r\n", snapshot.text)
            assertEquals(snapshot.text, mirror.readFile("s1", info).data.decodeToString())
            assertTrue(runCatching { mirror.saveFile("s2", snapshot, "oops") }.isFailure)
            assertTrue(runCatching { mirror.saveFile("s1", snapshot, "\t".repeat(82_000)) }.isFailure)
            assertTrue(desktop.requests.none { it.method == RemoteRequestMethod.FileSave || it.method == RemoteRequestMethod.ProjectGitDiff })
            val next = "  new\r\n"
            assertEquals("b".repeat(64), mirror.saveFile("s1", snapshot, next))
            assertEquals(next, mirror.readFile("s1", info).data.decodeToString())
            val edit = desktop.requests.single { it.method == RemoteRequestMethod.FileEdit }
            assertEquals("s1", edit.sessionId)
            assertEquals(buildJsonObject { put("path", path) }, edit.payload)
            val save = desktop.requests.single { it.method == RemoteRequestMethod.FileSave }
            assertEquals("s1", save.sessionId)
            assertEquals(buildJsonObject { put("path", path); put("text", next); put("version", snapshot.version) }, save.payload)
            val conflict = runCatching { mirror.saveFile("s1", snapshot, "stale") }.exceptionOrNull() as? FileViewException
            assertEquals(FileViewError.Changed, conflict?.reason)
            assertEquals(next, mirror.editFile("s1", path).text)
            desktop.emit(RemoteEventName.DeviceStatus, buildJsonObject { put("deviceName", "Desk"); put("gitDiff", true) })
            assertTrue(eventually { mirror.state.value.link.desktop?.gitDiff == true })
            assertTrue(runCatching { mirror.saveFile("s1", snapshot, "unsafe") }.isFailure)
            assertEquals(2, desktop.requests.count { it.method == RemoteRequestMethod.FileSave })
        }

    @Test
    fun readsCommandLogWithoutDroppingWhitespaceOrMixingSnapshots() =
        runTest {
            val desktop = scriptedDesktop()
            val fallback = desktop.handler
            var stale = false
            desktop.handler = { request ->
                val payload = request.payload as? JsonObject
                if (request.method != RemoteRequestMethod.SessionTaskOutput) {
                    fallback(request)
                } else if (payload?.get("taskId") == JsonPrimitive("missing")) {
                    fail(request.requestId, RemoteErrorCode.NotFound, "missing")
                } else {
                    val first = payload?.get("offset") == null
                    respond(request.requestId, buildJsonObject {
                        put("taskId", "cmd")
                        put("snapshot", if (stale && !first) "new" else "current")
                        put("total", 9)
                        put("offset", if (first) 0 else 4)
                        put("text", if (first) "  🦉" else "end\r\n")
                    })
                }
            }
            val mirror = mirror(desktop)
            assertTrue(mirror.pairWithCode(desktop.invite()))
            assertTrue(eventually { mirror.state.value.online })
            assertFailsWith<ToolOutputException> { mirror.taskOutput("s1", "cmd") }
            desktop.emit(RemoteEventName.DeviceStatus, buildJsonObject {
                put("deviceName", "Desk")
                put("activity", true)
                put("taskOutput", true)
            })
            assertTrue(eventually { mirror.state.value.link.desktop?.taskOutput == true })
            assertTrue(methods(desktop, RemoteRequestMethod.SessionTaskOutput).isEmpty())
            val result = mirror.taskOutput("s1", "cmd")
            assertEquals("  🦉end\r\n", result.text)
            assertEquals(listOf("  🦉end"), result.rows("END"))
            val pages = desktop.requests.filter { it.method == RemoteRequestMethod.SessionTaskOutput }
            assertEquals(listOf("s1", "s1"), pages.map { it.sessionId })
            assertEquals(buildJsonObject { put("taskId", "cmd"); put("offset", 4); put("snapshot", "current") }, pages.last().payload)
            stale = true
            assertEquals(ToolOutputProblem.Unavailable, assertFailsWith<ToolOutputException> { mirror.taskOutput("s1", "cmd") }.problem)
            assertEquals(ToolOutputProblem.Missing, assertFailsWith<ToolOutputException> { mirror.taskOutput("s1", "missing") }.problem)
        }

    @Test
    fun fullOutputIsOnDemandAndBoundToOneFinishedTool() =
        runTest {
            val desktop = scriptedDesktop()
            val fallback = desktop.handler
            val text = "a".repeat(2047) + "🦉" + "读".repeat(3200) + "ERROR 123\r\n最后\n"
            desktop.handler = { request ->
                if (request.method != RemoteRequestMethod.ToolResult) {
                    fallback(request)
                } else if (request.payload == buildJsonObject { put("toolCallId", "large") }) {
                    fail(request.requestId, RemoteErrorCode.TooLarge, "too_large")
                } else {
                    respond(request.requestId, buildJsonObject {
                        put("toolCallId", "job")
                        put("toolName", "build")
                        put("isError", true)
                        put("result", text)
                    })
                }
            }
            val mirror = mirror(desktop)
            assertTrue(mirror.pairWithCode(desktop.invite()))
            assertTrue(eventually { mirror.state.value.online })
            val card = ToolCard("job", "build", ToolCardStatus.Failed, result = "preview")
            assertFailsWith<ToolOutputException> { mirror.toolOutput("s1", card) }
            desktop.emit(RemoteEventName.DeviceStatus, buildJsonObject { put("deviceName", "Desk"); put("toolResult", true) })
            assertTrue(eventually { mirror.state.value.link.desktop?.toolResult == true })
            assertTrue(methods(desktop, RemoteRequestMethod.ToolResult).isEmpty())
            val output = mirror.toolOutput("s1", card)
            assertEquals("s1", desktop.requests.single { it.method == RemoteRequestMethod.ToolResult }.sessionId)
            assertEquals(text, output.text)
            assertEquals(text, output.rows("").joinToString(""))
            assertTrue(output.rows("error").single().endsWith("ERROR 123"))
            assertEquals(listOf("最后"), output.rows("最后"))
            assertTrue(output.rows("missing").isEmpty())
            assertEquals(ToolOutputProblem.TooLarge, assertFailsWith<ToolOutputException> { mirror.toolOutput("s1", card.copy(toolCallId = "large")) }.problem)
            assertEquals("preview", card.result)
            assertFailsWith<ToolOutputException> { mirror.toolOutput("s1", card.copy(toolCallId = "another")) }
        }

    @Test
    fun pushSettingsOnlyGoToTheLinkedDesktopWithoutProviderTokens() =
        runTest {
            val desktop = scriptedDesktop()
            val fallback = desktop.handler
            val route = "pr_" + "b".repeat(32)
            desktop.handler = { request ->
                when (request.method) {
                    RemoteRequestMethod.PushConfigure -> respond(request.requestId, request.payload)
                    else -> fallback(request)
                }
            }
            val mirror = mirror(desktop)
            assertTrue(mirror.pairWithCode(desktop.invite()))
            assertTrue(eventually { mirror.state.value.online })
            desktop.emit(RemoteEventName.DeviceStatus, buildJsonObject { put("deviceName", "Desk"); put("pushRoute", route) })
            assertTrue(eventually { mirror.state.value.link.desktop?.pushRoute == route })
            mirror.configurePush(route, true)
            val fields = desktop.requests.single { it.method == RemoteRequestMethod.PushConfigure }.payload as kotlinx.serialization.json.JsonObject
            assertEquals(setOf("enabled", "platform", "language"), fields.keys)
            assertEquals(JsonPrimitive("android"), fields["platform"])
            mirror.configurePush(route, false)
            assertEquals(buildJsonObject { put("enabled", false) }, desktop.requests.last { it.method == RemoteRequestMethod.PushConfigure }.payload)
        }

    @Test
    fun enablingAlertsRotatesOnlyTheCloudRegistrationAndUnpairingDropsIt() =
        runTest {
            val desktop = scriptedDesktop()
            val fallback = desktop.handler
            desktop.handler = { request ->
                if (request.method == RemoteRequestMethod.PushConfigure) respond(request.requestId, request.payload)
                else fallback(request)
            }
            val mirror = mirror(desktop)
            val api = FakeCloudApi()
            val store = CloudChatStore(secrets = SettingsSecretStore(MapSettings()), settings = MapSettings(), api = api, scope = backgroundScope)
            val push = DesktopPush(backgroundScope, store, mirror)
            push.install { "first" }
            store.login("alice", "test")
            assertTrue(mirror.pairWithCode(desktop.invite()))
            assertTrue(eventually { mirror.state.value.online })
            val route = "pr_" + "d".repeat(32)
            desktop.emit(RemoteEventName.DeviceStatus, buildJsonObject { put("deviceName", "Desk"); put("pushRoute", route) })
            assertTrue(eventually { mirror.state.value.link.desktop?.pushRoute == route })
            assertTrue(api.registrations.isEmpty())

            push.setEnabled(true)
            assertTrue(eventually { !push.state.value.busy })
            assertNull(push.state.value.problem)
            assertEquals(route, store.state.value.pushRoute)
            push.rotated("new")
            assertEquals(listOf("add $route", "add $route"), api.registrations)
            assertEquals(1, methods(desktop, RemoteRequestMethod.PushConfigure).size)

            val alert = checkNotNull(RemotePush.read(mapOf("route" to route, "kind" to "waiting", "sessionId" to "a".repeat(24))))
            push.request(alert)
            assertEquals(alert, push.requested.value)
            mirror.unpair()
            assertTrue(eventually { store.state.value.pushRoute == null })
            assertEquals("remove $route", api.registrations.last())
            assertNull(push.requested.value)
            push.request(alert)
            push.rotated("later")
            assertNull(push.requested.value)
            assertEquals(3, api.registrations.size)
        }

    @Test
    fun approvalsRequireAnExplicitGrantAndSendTheTypedFormToItsSessionOnce() =
        runTest {
            val desktop = scriptedDesktop()
            val fallback = desktop.handler
            val form = buildJsonObject {
                put("kind", "mcp")
                put("requestId", "prompt")
                put("title", "Report")
                put("sessionId", "s1")
                putJsonArray("fields") {
                    add(buildJsonObject {
                        put("key", "count")
                        put("title", "Count")
                        put("kind", "integer")
                        put("minimum", 1)
                        put("required", true)
                    })
                }
            }
            desktop.handler = { request ->
                when (request.method) {
                    RemoteRequestMethod.ApprovalList -> respond(request.requestId, buildJsonObject { putJsonArray("items") { add(form) } })
                    RemoteRequestMethod.ApprovalRespond -> respond(request.requestId, buildJsonObject { put("responded", true) })
                    else -> fallback(request)
                }
            }
            val mirror = mirror(desktop)
            assertTrue(mirror.pairWithCode(desktop.invite()))
            assertTrue(eventually { mirror.state.value.online })
            val inbox = mirror.approvals
            inbox.refresh()
            assertTrue(methods(desktop, RemoteRequestMethod.ApprovalList).isEmpty())
            desktop.emit(RemoteEventName.DeviceStatus, buildJsonObject { put("deviceName", "Desk"); put("approvals", true); put("approvalRevision", 1) })
            assertTrue(eventually { inbox.state.value.items.isNotEmpty() })
            val item = inbox.state.value.items.single()
            assertEquals(ApprovalResult.Invalid, inbox.respond(item, true, mapOf("count" to JsonPrimitive("1.2"))))
            assertEquals(ApprovalResult.Accepted, inbox.respond(item, true, mapOf("count" to JsonPrimitive("3"))))
            assertTrue(inbox.state.value.items.isEmpty())
            val request = desktop.requests.single { it.method == RemoteRequestMethod.ApprovalRespond }
            assertEquals("s1", request.sessionId)
            assertEquals(buildJsonObject {
                put("kind", "mcp")
                put("requestId", "prompt")
                put("decision", "allow_once")
                putJsonObject("content") { put("count", 3.0) }
            }, request.payload)
            desktop.emit(RemoteEventName.DeviceStatus, buildJsonObject { put("deviceName", "Desk"); put("approvals", true); put("approvalRevision", 2) })
            assertTrue(eventually { inbox.state.value.items.size == 1 })
            desktop.emit(RemoteEventName.DeviceStatus, buildJsonObject { put("deviceName", "Desk"); put("approvals", false) })
            assertTrue(eventually { inbox.state.value.items.isEmpty() })
            assertEquals(ApprovalResult.Unavailable, inbox.respond(item, false))
            assertEquals(1, methods(desktop, RemoteRequestMethod.ApprovalRespond).size)
        }

    @Test
    fun aLateHistoryReadCannotRestoreThePreviousBranch() =
        runTest {
            val desktop = scriptedDesktop()
            val fallback = desktop.handler
            val waiting = mutableListOf<String>()
            desktop.handler = { request ->
                if (request.method == RemoteRequestMethod.SessionHistory && (request.payload as? JsonObject)?.containsKey("limit") == true) {
                    waiting += request.requestId
                } else fallback(this, request)
            }
            val mirror = mirror(desktop)
            assertTrue(mirror.pairWithCode(desktop.invite()))
            assertTrue(eventually { mirror.state.value.online })
            suspend fun answer(index: Int, id: String) {
                desktop.respond(waiting[index], buildJsonObject {
                    putJsonArray("entries") {
                        add(buildJsonObject { put("kind", "user"); put("id", id); put("text", id); put("at", 1) })
                    }
                    putJsonObject("state") { put("status", "idle") }
                })
            }
            val original = async { mirror.openSession("s1") }
            assertTrue(eventually { waiting.size == 1 })
            desktop.emit(RemoteEventName.SessionState, buildJsonObject { put("status", "idle"); put("historyChanged", true) }, "s1")
            assertTrue(eventually { waiting.size == 2 }, "A branch change while opening a chat needs a fresh page")
            answer(1, "changed")
            assertTrue(eventually { mirror.state.value.transcript("s1").items.firstOrNull()?.id == "changed" })
            answer(0, "previous")
            original.await()
            assertEquals("changed", mirror.state.value.transcript("s1").items.single().id)
        }

    @Test
    fun managesAProjectAndItsIndexOnlyWhileTheDesktopAllowsIt() =
        runTest {
            val desktop = scriptedDesktop()
            val scripted = desktop.handler
            var name = "Docs"
            var version = 1
            var imported = false
            var prRequested = false
            desktop.handler = { request ->
                val body = request.payload as? JsonObject
                val action = body?.get("action")?.jsonPrimitive?.content
                fun result(status: String) = buildJsonObject { put("status", status) }
                when (request.method) {
                    RemoteRequestMethod.ProjectCatalog -> respond(request.requestId, buildJsonObject {
                        put("version", "a")
                        if (imported) putJsonObject("job") {
                            put("kind", "import"); put("id", "zip"); put("status", "done"); put("missingSources", 2)
                        }
                        putJsonArray("projects") {
                            add(buildJsonObject { put("id", "one"); put("name", name); put("folder", "docs"); put("archived", false) })
                        }
                    })
                    RemoteRequestMethod.ProjectManage -> {
                        if (action == "import") {
                            assertEquals(setOf("version", "action"), body?.keys)
                            imported = true
                            respond(request.requestId, result("pending"))
                        } else {
                            assertEquals("rename", action)
                            assertEquals(JsonPrimitive("one"), body?.get("projectId"))
                            name = body?.get("name")!!.jsonPrimitive.content
                            respond(request.requestId, result("saved"))
                        }
                    }
                    RemoteRequestMethod.ProjectGitBranches -> respond(request.requestId, buildJsonObject {
                        put("status", "ready")
                        putJsonObject("git") {
                            put("version", version.toString())
                            put("current", "main")
                            if (prRequested) putJsonObject("job") {
                                put("kind", "pullRequest"); put("id", "pr"); put("status", "confirming")
                            }
                            putJsonArray("branches") { add(JsonPrimitive("main")) }
                            put("dirty", version < 3)
                            put("hasHead", true)
                            put("canCommit", version == 2)
                            put("truncated", false)
                            putJsonArray("changes") {
                                if (version < 3) add(buildJsonObject {
                                    put("path", "docs.md"); put("status", if (version == 1) " M" else "M ")
                                    put("canStage", version == 1); put("canUnstage", version == 2)
                                })
                            }
                            putJsonArray("worktrees") {
                                add(buildJsonObject { put("name", "task"); put("id", "tree"); put("snapshot", false); put("undoable", true) })
                            }
                        }
                    })
                    RemoteRequestMethod.ProjectGitChange -> {
                        val response = when {
                            body?.get("version") != JsonPrimitive(version.toString()) -> result("conflict")
                            action == "pullRequest" && body["number"] == JsonPrimitive(42) -> {
                                prRequested = true
                                result("pending")
                            }
                            action == "chat" && body["worktreeId"] == JsonPrimitive("tree") -> buildJsonObject {
                                put("status", "session")
                                put("session", session("worktree", "Task", 101L))
                            }
                            action == "stage" && body["path"] == JsonPrimitive("docs.md") ||
                                action == "commit" && body["message"] == JsonPrimitive("Docs") -> {
                                version++
                                result("saved")
                            }
                            else -> result("invalid")
                        }
                        respond(request.requestId, response)
                    }
                    else -> scripted(request)
                }
            }
            val mirror = mirror(desktop)
            assertTrue(mirror.pairWithCode(desktop.invite()))
            assertTrue(eventually { mirror.state.value.online })
            assertEquals(ProjectResult.Problem(ProjectIssue.Unavailable), mirror.projectRequest(ProjectRequest.Catalog))
            assertTrue(methods(desktop, RemoteRequestMethod.ProjectCatalog).isEmpty())
            suspend fun grant(enabled: Boolean) {
                desktop.emit(RemoteEventName.DeviceStatus, buildJsonObject { put("deviceName", "Desk"); put("projectManagement", enabled) })
                assertTrue(eventually { mirror.state.value.link.desktop?.projectManagement == enabled })
            }
            grant(true)
            suspend fun list() = (mirror.projectRequest(ProjectRequest.Catalog) as ProjectResult.Catalog).value
            val catalog = list()
            val id = catalog.projects.single().id
            assertEquals(ProjectResult.Saved, mirror.projectRequest(ProjectRequest.Manage(catalog.version, ProjectChange.Rename(id, "Updated"))))
            assertEquals("Updated", list().projects.single().name)
            assertEquals(ProjectResult.Pending, mirror.projectRequest(ProjectRequest.Manage(catalog.version, ProjectChange.Import)))
            assertEquals(ProjectJob("zip", ProjectJobKind.Import, ProjectJobStatus.Done, missingSources = 2), list().job)
            suspend fun git() = (mirror.projectRequest(ProjectRequest.Git(id)) as ProjectResult.Git).value
            val initial = git()
            val stage = ProjectRequest.Change(id, initial.version, GitChange.Stage(initial.changes.single().path))
            assertTrue(initial.changes.single().canStage)
            assertEquals(ProjectResult.Saved, mirror.projectRequest(stage))
            assertEquals(ProjectResult.Problem(ProjectIssue.Conflict), mirror.projectRequest(stage))
            val staged = git()
            assertTrue(staged.canCommit)
            assertEquals(ProjectResult.Saved, mirror.projectRequest(ProjectRequest.Change(id, staged.version, GitChange.Commit("Docs"))))
            val clean = git()
            assertFalse(clean.dirty)
            val chat = ProjectRequest.Change(id, clean.version, GitChange.Chat(clean.worktrees.single().id))
            val opened = mirror.projectRequest(chat) as ProjectResult.Session
            assertEquals("Task", mirror.state.value.sessions.first { it.id == opened.value.id }.title)
            assertEquals(ProjectResult.Pending, mirror.projectRequest(ProjectRequest.Change(id, clean.version, GitChange.PullRequest(42))))
            assertEquals(ProjectJob("pr", ProjectJobKind.PullRequest, ProjectJobStatus.Confirming), git().job)
            grant(false)
            assertEquals(ProjectResult.Problem(ProjectIssue.Unavailable), mirror.projectRequest(stage))
            assertEquals(5, methods(desktop, RemoteRequestMethod.ProjectGitChange).size)
        }

    @Test
    fun viewsBothSidesOfAGitChangeOnlyOnASupportingComputer() =
        runTest {
            val desktop = scriptedDesktop()
            val scripted = desktop.handler
            desktop.handler = { request ->
                when (request.method) {
                    RemoteRequestMethod.ProjectGitStatus -> respond(
                        request.requestId,
                        buildJsonObject {
                            put("isRepo", true)
                            put("truncated", true)
                            putJsonArray("entries") { add(buildJsonObject { put("path", ".gitignore"); put("status", "MM") }) }
                        },
                    )
                    RemoteRequestMethod.ProjectGitDiff -> respond(
                        request.requestId,
                        buildJsonObject {
                            put("path", ".gitignore")
                            put("staged", "+old\n")
                            put("unstaged", "-new\n")
                            put("binary", false)
                            put("truncated", true)
                        },
                    )
                    else -> scripted(request)
                }
            }
            val mirror = mirror(desktop)
            assertTrue(mirror.pairWithCode(desktop.invite()))
            assertTrue(eventually { mirror.state.value.online })
            val status = mirror.fetchGitStatus("s1")
            assertTrue(status.truncated)
            val path = status.entries.single().path
            assertTrue(runCatching { mirror.fetchGitDiff("s1", path) }.isFailure)
            desktop.emit(RemoteEventName.DeviceStatus, buildJsonObject { put("deviceName", "Desk"); put("gitDiff", true) })
            assertTrue(eventually { mirror.state.value.link.desktop?.gitDiff == true })
            assertTrue(runCatching { mirror.editFile("s1", "a.txt") }.isFailure)
            val diff = mirror.fetchGitDiff("s1", path)
            assertEquals("+old\n", diff.staged)
            assertEquals("-new\n", diff.unstaged)
            assertTrue(diff.truncated)
            assertFalse(diff.binary)
            val request = desktop.requests.single { it.method == RemoteRequestMethod.ProjectGitDiff }
            assertEquals("s1", request.sessionId)
            assertEquals(buildJsonObject { put("path", path) }, request.payload)
        }

    @Test
    fun opensAPhotoLargerThanTheLimitThatTheDesktopScalesDown() =
        runTest {
            val desktop = scriptedDesktop()
            val scripted = desktop.handler
            desktop.handler = { request ->
                when (request.method) {
                    RemoteRequestMethod.FileStat ->
                        respond(
                            request.requestId,
                            buildJsonObject {
                                putJsonObject("file") {
                                    put("name", "IMG_0001.HEIC"); put("path", "IMG_0001.HEIC"); put("isDirectory", false); put("size", 20 * 1024 * 1024); put("modifiedAt", 1)
                                    put("mimeType", "image/heic"); put("displayPath", "~/astravia/IMG_0001.HEIC")
                                }
                            },
                        )
                    // The desktop sends a scaled-down JPEG well under the limit.
                    RemoteRequestMethod.FileRead ->
                        respond(
                            request.requestId,
                            buildJsonObject { put("data", "/9j/"); put("offset", 0); put("totalSize", 3); put("modifiedAt", 1); put("mimeType", "image/jpeg") },
                        )
                    else -> scripted(request)
                }
            }
            val mirror = mirror(desktop)
            assertTrue(mirror.pairWithCode(desktop.invite()))
            assertTrue(eventually { mirror.state.value.online })
            desktop.emit(RemoteEventName.DeviceStatus, buildJsonObject { put("deviceName", "MacBook Pro"); put("fileRead", true) })
            assertTrue(eventually { mirror.state.value.link.desktop?.fileRead == true })
            val photo = mirror.readFile("s1", mirror.statFile("s1", "IMG_0001.HEIC"))
            assertEquals("image/jpeg", photo.mimeType)
            assertEquals(3, photo.data.size)
        }

    @Test
    fun remembersTheLastUsedModelPerDesktopAcrossLaunches() =
        runTest {
            val desktop = scriptedDesktop()
            val device = Device()
            val mirror = mirror(desktop, device)
            assertTrue(mirror.pairWithCode(desktop.invite()))
            assertTrue(eventually { mirror.state.value.sessions.map { it.id } == listOf("s1") })
            assertEquals(ModelChoice(), mirror.state.value.lastModelChoice, "nothing used yet: the desktop's default")

            assertNotNull(mirror.startSession("你好", modelKey = "zai/glm-5", thinkingLevel = "max"))
            assertEquals(ModelChoice("zai/glm-5", "max"), mirror.state.value.lastModelChoice, "remembered as soon as it is used")

            assertTrue(mirror.configure("s1", modelKey = "anthropic/claude-fable-5-1"))
            assertEquals("anthropic/claude-fable-5-1", mirror.state.value.lastModelChoice.modelKey, "switching in a chat counts as using it")

            mirror.setActive(false)
            val relaunched = mirror(desktop, device)
            assertEquals(mirror.state.value.lastModelChoice, relaunched.state.value.lastModelChoice)
            relaunched.unpair()
            assertNotNull(device.settings.getStringOrNull(DesktopMirror.LAST_MODEL_KEY_PREFIX + desktop.identityKey), "kept for when this computer is paired again")
        }

    @Test
    fun readiesNewSessionModelsFromAnOpenSessionAndKeepsThemAcrossLaunches() =
        runTest {
            val desktop = scriptedDesktop(moreSessions = listOf(session("s0", "开着的", 500, live = true)))
            val device = Device()
            val mirror = mirror(desktop, device)
            assertTrue(mirror.pairWithCode(desktop.invite()))

            val keys = listOf("anthropic/claude-fable-5-1", "zai/glm-5")
            assertTrue(eventually { mirror.state.value.newSessionModels.map { it.key } == keys }, "fetched once the list is in, before New Session opens")
            assertEquals(
                listOf("s0"),
                desktop.requests.filter { it.method == RemoteRequestMethod.ModelList }.map { it.sessionId },
                "the session the desktop already has open, not the more recent closed one",
            )

            val before = desktop.requests.count { it.method == RemoteRequestMethod.ModelList }
            val first = async { mirror.loadNewSessionModels() }
            val second = async { mirror.loadNewSessionModels() }
            first.await()
            second.await()
            assertTrue(desktop.requests.count { it.method == RemoteRequestMethod.ModelList } - before <= 1, "concurrent loads share one request")

            mirror.setActive(false)
            val relaunched = mirror(desktop, device)
            assertEquals(keys, relaunched.state.value.newSessionModels.map { it.key }, "shown at once on the next launch")
            relaunched.unpair()
            assertNotNull(device.settings.getStringOrNull(DesktopMirror.MODELS_KEY_PREFIX + desktop.identityKey), "kept for when this computer is paired again")
        }

    @Test
    fun renamesPinsAndDeletesSessionsOnTheDesktop() =
        runTest {
            val desktop = scriptedDesktop()
            val mirror = mirror(desktop)
            assertTrue(mirror.pairWithCode(desktop.invite()))
            assertTrue(eventually { mirror.state.value.sessions.map { it.id } == listOf("s1") })

            assertTrue(mirror.rename("s1", "  月报  "))
            assertEquals("月报", mirror.state.value.session("s1")?.title)
            assertFalse(mirror.rename("s1", "   "), "a blank title is not sent")

            assertTrue(mirror.setPinned("s1", true))
            assertEquals(9_000L, mirror.state.value.session("s1")?.pinnedAt, "the desktop's pin time wins")
            assertTrue(mirror.setPinned("s1", false))
            assertFalse(mirror.state.value.session("s1")!!.pinned)

            assertFalse(mirror.setPinned("ghost", true))
            assertNotNull(mirror.state.value.lastError)
            mirror.clearError()

            mirror.openSession("s1")
            assertTrue(mirror.deleteSession("s1"))
            assertTrue(mirror.state.value.sessions.isEmpty())
            assertNull(mirror.state.value.transcripts["s1"])
        }

    @Test
    fun startsASessionAtOnceAndHandsTheChatOverToTheDesktopsId() =
        runTest {
            val desktop = scriptedDesktop()
            val mirror = mirror(desktop)
            assertTrue(mirror.pairWithCode(desktop.invite()))
            assertTrue(eventually { mirror.state.value.sessions.map { it.id } == listOf("s1") })

            var failed = false
            val photo = PromptAttachment(AttachmentKind.Image, "photo-1.jpg", "image/jpeg", byteArrayOf(1))
            val localId = assertNotNull(mirror.startSession("你好", modelKey = "zai/glm-5", attachments = listOf(photo)) { failed = true })
            // Nothing has reached the desktop yet, and the chat already shows the prompt.
            val starting = mirror.state.value
            assertTrue(starting.isStarting(localId))
            assertEquals(localId, starting.resolve(localId))
            assertEquals(1, starting.transcript(localId).items.size)
            assertEquals(RemoteSessionStatus.Running, starting.transcript(localId).sessionState.status)

            assertTrue(eventually { !mirror.state.value.isStarting(localId) })
            assertFalse(failed)
            assertEquals("s2", mirror.state.value.resolve(localId))
            assertNull(mirror.state.value.transcripts[localId])
            assertEquals(
                listOf(RemoteRequestMethod.SessionCreate, RemoteRequestMethod.SessionConfigure, RemoteRequestMethod.SessionUpload, RemoteRequestMethod.SessionPrompt),
                methods(
                    desktop,
                    RemoteRequestMethod.SessionCreate,
                    RemoteRequestMethod.SessionConfigure,
                    RemoteRequestMethod.SessionUpload,
                    RemoteRequestMethod.SessionPrompt,
                ),
            )
            assertTrue(
                eventually { mirror.state.value.transcript("s2").items.count { it is TranscriptItem.User } == 1 },
                "the prompt shows once, not again when the desktop echoes it",
            )
            assertNull(mirror.startSession("   "))
        }

    @Test
    fun aStartThatCannotReachTheDesktopReportsBack() =
        runTest {
            val mirror = mirror(scriptedDesktop())
            var failed = false
            val localId = assertNotNull(mirror.startSession("你好") { failed = true })
            assertTrue(eventually { failed })
            assertFalse(mirror.state.value.isStarting(localId))
            assertNull(mirror.state.value.transcripts[localId])
            assertEquals(MirrorError.NotConnected, mirror.state.value.lastError)
        }

    @Test
    fun reportsOfflineInsteadOfSendingAndHonoursLiveThinking() =
        runTest {
            val device = Device()
            val mirror = mirror(scriptedDesktop(), device)
            assertNull(mirror.sendPrompt(null, "hi"))
            assertNull(mirror.sendPrompt("s1", "hi"), "a failed send reports nothing sent, so the composer can keep the text")
            assertEquals(MirrorError.NotConnected, mirror.state.value.lastError)
            mirror.setPreferences { it.copy(liveThinking = false) }
            assertFalse(mirror.state.value.preferences.liveThinking)
            assertFalse(mirror(scriptedDesktop(), device).state.value.preferences.liveThinking, "preferences survive a relaunch")
        }

    @Test
    fun restoresThePairedDesktopAndCachedSessionsOnLaunch() =
        runTest {
            val desktop = scriptedDesktop()
            val device = Device()
            val first = mirror(desktop, device)
            assertTrue(first.pairWithCode(desktop.invite()))
            assertTrue(eventually { first.state.value.sessions.size == 1 })
            first.setActive(false)

            val second = mirror(desktop, device)
            assertTrue(second.state.value.paired)
            assertEquals(listOf("s1"), second.state.value.sessions.map { it.id })
            assertTrue(eventually { second.state.value.online })
            assertNull(device.settings.getStringOrNull(PairingStore.DESKTOPS_KEY)?.takeIf { FakeDesktop.MOBILE_SECRET in it }, "the pairing secret is not kept in plain settings")
        }

    @Test
    fun keepsThePhoneIdentityAnEarlierBuildPinned() =
        runTest {
            val legacy = RemoteCrypto.generateIdentityKeyPair()
            val legacySecret = RemoteCrypto.toBase64Url(legacy.secretKey)
            val desktop = scriptedDesktop()
            val mirror = mirror(desktop, legacyIdentity = legacySecret)
            assertTrue(mirror.pairWithCode(desktop.invite()))
            assertEquals(RemoteCrypto.toBase64Url(legacy.publicKey), desktop.hellos.first().identityKey)
        }

    @Test
    fun catchesUpOnEventsMissedWhileTheLinkWasDown() =
        runTest {
            val desktop = scriptedDesktop()
            val mirror = mirror(desktop)
            assertTrue(mirror.pairWithCode(desktop.invite()))
            assertTrue(eventually { mirror.state.value.sessions.isNotEmpty() })
            mirror.openSession("s1")

            desktop.dropConnections()
            assertTrue(eventually { !mirror.state.value.online })
            desktop.journalWhileAway(RemoteEventName.SessionMessage, buildJsonObject { put("kind", "user"); put("text", "在电脑上问的"); put("at", 7) }, "s1")

            assertTrue(eventually(timeoutMs = 10_000) { mirror.state.value.online }, "the link reconnects on its own")
            assertTrue(
                eventually { mirror.state.value.transcript("s1").items.any { (it as? TranscriptItem.User)?.text == "在电脑上问的" } },
                "the desktop replays what happened after the last event this phone saw",
            )
            assertEquals(1, mirror.state.value.transcript("s1").items.count { (it as? TranscriptItem.User)?.text == "在电脑上问的" })
        }

    @Test
    fun aStreamingReplyDoesNotRewriteThePairingForEveryEvent() =
        runTest {
            val desktop = scriptedDesktop()
            val device = Device()
            val mirror = mirror(desktop, device)
            assertTrue(mirror.pairWithCode(desktop.invite()))
            assertTrue(eventually { mirror.state.value.sessions.isNotEmpty() })
            var writes = 0
            device.settings.addStringOrNullListener(PairingStore.DESKTOPS_KEY) { writes += 1 }

            repeat(200) { desktop.emit(RemoteEventName.SessionMessage, buildJsonObject { put("kind", "assistant_delta"); put("text", "字") }, "s1") }
            assertTrue(eventually { mirror.state.value.transcript("s1").items.isNotEmpty() })
            assertTrue(writes <= 1, "at most one save while the reply streams, not one per piece ($writes)")

            // Leaving the app saves where the phone got to, so a relaunch resumes from there.
            mirror.setActive(false)
            val stored = PairingStore(device.settings, SettingsSecretStore(device.secrets)).also { it.load(null) }.getCurrent()
            assertEquals(desktop.lastSequence, stored?.lastEventSequence)
        }

    @Test
    fun keepsEverythingReadableWhenTheComputerUnpairsThisPhoneAndSyncsAgainOnPairing() =
        runTest {
            val desktop = scriptedDesktop()
            val device = Device()
            val mirror = mirror(desktop, device)
            assertTrue(mirror.pairWithCode(desktop.invite()))
            assertTrue(eventually { mirror.state.value.sessions.isNotEmpty() })
            mirror.openSession("s1")
            desktop.emit(RemoteEventName.SessionMessage, buildJsonObject { put("kind", "user"); put("text", "在电脑上问的"); put("at", 7) }, "s1")
            assertTrue(eventually { mirror.state.value.transcript("s1").items.isNotEmpty() })
            val sessions = mirror.state.value.sessions.map { it.id }

            desktop.revoke()
            assertTrue(eventually { !mirror.state.value.paired })
            assertEquals(UnlinkReason.UnpairedOnComputer, mirror.state.value.unlinked)
            assertEquals(sessions, mirror.state.value.sessions.map { it.id }, "nothing disappears from the phone")
            assertTrue(mirror.state.value.transcript("s1").items.isNotEmpty())
            assertEquals("MacBook Pro", mirror.state.value.desktop?.desktopName)

            // Still there after a relaunch, and the chats still open from the phone's copy.
            advanceTimeBy(1_000) // the chat is written to the cache a moment after it changes
            mirror.setActive(false)
            val relaunched = mirror(desktop, device)
            assertFalse(relaunched.state.value.paired)
            assertEquals(UnlinkReason.UnpairedOnComputer, relaunched.state.value.unlinked)
            assertEquals(sessions, relaunched.state.value.sessions.map { it.id })
            relaunched.openSession("s1")
            assertTrue(eventually { relaunched.state.value.transcript("s1").items.isNotEmpty() })

            // Pairing with the same computer again carries on syncing the same sessions.
            assertTrue(relaunched.pairWithCode(desktop.invite()))
            assertNull(relaunched.state.value.unlinked)
            assertTrue(eventually { relaunched.state.value.online })
            assertEquals(sessions, relaunched.state.value.sessions.map { it.id })
        }

    @Test
    fun opensTheCachedChatOfflineEvenAfterEventsForItArrived() =
        runTest {
            val desktop = scriptedDesktop()
            val device = Device()
            val mirror = mirror(desktop, device)
            assertTrue(mirror.pairWithCode(desktop.invite()))
            assertTrue(eventually { mirror.state.value.online })
            mirror.openSession("s1")
            desktop.emit(RemoteEventName.SessionMessage, buildJsonObject { put("kind", "user"); put("text", "在电脑上问的"); put("at", 7) }, "s1")
            assertTrue(eventually { mirror.state.value.transcript("s1").items.isNotEmpty() })
            advanceTimeBy(1_000)
            mirror.setActive(false)

            // Next launch: an event for the chat arrives before it is opened, then the link goes.
            val relaunched = mirror(desktop, device)
            assertTrue(eventually { relaunched.state.value.online })
            desktop.emit(RemoteEventName.SessionState, buildJsonObject { put("status", "idle") }, "s1")
            assertTrue(eventually { relaunched.state.value.transcripts["s1"] != null })
            desktop.reachable = false
            desktop.dropConnections()
            assertTrue(eventually { !relaunched.state.value.online })

            relaunched.openSession("s1")
            assertTrue(relaunched.state.value.transcript("s1").items.isNotEmpty(), "the phone's copy, not an endless loading")
        }

    @Test
    fun aComputerThatOnlySeemsToHaveUnpairedThisPhoneChangesNothing() =
        runTest {
            val desktop = scriptedDesktop()
            val mirror = mirror(desktop)
            assertTrue(mirror.pairWithCode(desktop.invite(relay = "wss://relay.example", lan = listOf("192.168.1.20:43117"))))
            assertTrue(eventually { mirror.state.value.online })
            val sessions = mirror.state.value.sessions

            desktop.forgotPairing = true
            desktop.reachable = false
            desktop.dropConnections()
            assertTrue(eventually(timeoutMs = 10_000) { mirror.state.value.link.lastError == DesktopLink.UNKNOWN_PAIRING }, "shown as a hint on the link")
            assertTrue(mirror.state.value.paired, "another computer may hold the old address: the pairing stays")
            assertNull(mirror.state.value.unlinked)
            assertEquals(sessions, mirror.state.value.sessions)
        }

    @Test
    fun keepsTheRecentChatsOnThePhoneWithoutOpeningThem() =
        runTest {
            val desktop = scriptedDesktop(moreSessions = listOf(session("s3", "上周的方案", 900)))
            val device = Device()
            val mirror = mirror(desktop, device)
            assertTrue(mirror.pairWithCode(desktop.invite()))
            assertTrue(eventually { device.cache.loadTranscript(desktop.identityKey, "s1") != null && device.cache.loadTranscript(desktop.identityKey, "s3") != null })
            assertTrue(desktop.requests.none { it.method == RemoteRequestMethod.SessionOpen }, "reading the saved chat does not load the session on the desktop")

            // Nothing changed: nothing is fetched again.
            val fetched = desktop.requests.count { it.method == RemoteRequestMethod.SessionHistory }
            mirror.refreshSessions()
            advanceTimeBy(1_000)
            assertEquals(fetched, desktop.requests.count { it.method == RemoteRequestMethod.SessionHistory })

            // Offline, a chat never opened here still reads in full.
            desktop.reachable = false
            desktop.dropConnections()
            assertTrue(eventually { !mirror.state.value.online })
            mirror.openSession("s3")
            assertTrue(mirror.state.value.transcript("s3").items.isNotEmpty())
        }

    @Test
    fun aManualPairingIsKeptAndConnectsOverTheLocalNetwork() =
        runTest {
            val desktop = scriptedDesktop()
            val device = Device()
            val mirror = mirror(desktop, device)
            val pairing = async { mirror.pairManually(FakeDesktop.LAN_ENDPOINT) }
            assertTrue(eventually { mirror.state.value.pairing is org.astravia.android.domain.remote.pairing.PairingPhase.AwaitingApproval })

            desktop.approveManual()
            assertTrue(pairing.await())
            assertTrue(eventually { mirror.state.value.online })
            assertEquals(org.astravia.android.domain.remote.link.LinkChannel.Lan, mirror.state.value.link.channel)
            assertEquals(org.astravia.android.domain.remote.pairing.PairingPhase.Idle, mirror.state.value.pairing)

            val relaunched = mirror(desktop, device)
            assertTrue(eventually { relaunched.state.value.online }, "the credential from the desktop is kept")
            assertEquals(FakeDesktop.MOBILE_SECRET, desktop.secrets.last())
        }

    @Test
    fun pairingWithAnUnusableCodeReportsWhy() =
        runTest {
            val desktop = scriptedDesktop()
            val mirror = mirror(desktop)
            assertFalse(mirror.pairWithCode("astravia://pair?v=1&id=x"))
            assertEquals(
                org.astravia.android.domain.remote.pairing.PairingPhase.Failed(org.astravia.android.domain.remote.pairing.PairingFailure.InvalidCode),
                mirror.state.value.pairing,
            )
            desktop.reachable = false
            assertFalse(mirror.pairWithCode(desktop.invite()))
            assertEquals(
                org.astravia.android.domain.remote.pairing.PairingPhase.Failed(org.astravia.android.domain.remote.pairing.PairingFailure.Unreachable),
                mirror.state.value.pairing,
            )
            assertFalse(mirror.state.value.paired)
        }

    @Test
    fun subscribesToTheScreenOnlyWhileItIsOpenAndTheAppIsInFront() =
        runTest {
            val desktop = scriptedDesktop()
            val subscriptions = mutableListOf<Boolean>()
            val cursorAsked = mutableListOf<Boolean?>()
            val scripted = desktop.handler
            desktop.handler = { request ->
                if (request.method == RemoteRequestMethod.ScreenSubscribe) {
                    val active = (request.payload as JsonObject)["active"]!!.jsonPrimitive.booleanOrNull!!
                    subscriptions += active
                    cursorAsked += (request.payload as JsonObject)["cursor"]?.jsonPrimitive?.booleanOrNull
                    respond(
                        request.requestId,
                        buildJsonObject {
                            put("screen", if (active) "streaming" else "stopped")
                            put("input", "permission_denied")
                        },
                    )
                } else {
                    scripted(request)
                }
            }
            val mirror = mirror(desktop)
            assertTrue(mirror.pairWithCode(desktop.invite()))
            assertTrue(eventually { mirror.state.value.online })
            assertEquals(true, desktop.hellos.last().capabilities.screen, "the phone says it subscribes on demand")
            desktop.emit(RemoteEventName.DeviceStatus, buildJsonObject { put("deviceName", "MacBook Pro"); put("screen", true) })
            testScheduler.runCurrent()

            mirror.setScreenOpen(true)
            assertTrue(eventually { mirror.state.value.screen?.input == RemoteInputState.PermissionDenied })
            assertEquals(listOf(true), subscriptions)
            assertEquals(listOf<Boolean?>(true), cursorAsked, "the phone draws the pointer and asks for its shape")

            desktop.emit(
                RemoteEventName.ScreenCursor,
                buildJsonObject {
                    put("image", "iVBORw0KGgo=")
                    put("width", 16)
                    put("height", 24)
                    put("hotspotX", 3)
                    put("hotspotY", 40)
                    put("screenWidth", 1512)
                },
            )
            assertTrue(eventually { mirror.state.value.screenCursor != null })
            assertEquals(24f, mirror.state.value.screenCursor!!.hotspotY, "the hot spot stays on the image")

            desktop.emit(RemoteEventName.ScreenStatus, buildJsonObject { put("screen", "streaming"); put("input", "ready") })
            assertTrue(eventually { mirror.state.value.screen?.input == RemoteInputState.Ready })

            mirror.setActive(false)
            assertTrue(eventually { subscriptions == listOf(true, false) }, "the background stops the capture")
            assertNull(mirror.state.value.screen)
            assertNull(mirror.state.value.screenCursor)
            mirror.setActive(true)
            assertTrue(eventually { subscriptions.last() })

            // Every connection brings a device.status: a desktop that lost the phone for a moment forgot it.
            desktop.emit(RemoteEventName.DeviceStatus, buildJsonObject { put("deviceName", "MacBook Pro"); put("screen", true) })
            assertTrue(eventually { subscriptions.size == 4 && subscriptions.last() })

            mirror.setScreenOpen(false)
            assertTrue(eventually { subscriptions.size == 5 && !subscriptions.last() })
            assertNull(mirror.state.value.screen)
        }

    @Test
    fun neverAsksAnOlderDesktopForItsScreen() =
        runTest {
            val desktop = scriptedDesktop()
            val mirror = mirror(desktop)
            assertTrue(mirror.pairWithCode(desktop.invite()))
            assertTrue(eventually { mirror.state.value.online })
            desktop.emit(RemoteEventName.DeviceStatus, buildJsonObject { put("deviceName", "MacBook Pro") })
            testScheduler.runCurrent()

            mirror.setScreenOpen(true)
            testScheduler.runCurrent()
            mirror.setScreenOpen(false)
            testScheduler.runCurrent()
            assertTrue(desktop.requests.none { it.method == RemoteRequestMethod.ScreenSubscribe })
        }
}

package org.astravia.android.ui.work

import com.russhwolf.settings.MapSettings
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.plus
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import org.astravia.android.domain.remote.pairing.SettingsSecretStore
import org.astravia.android.data.remote.MemorySessionCache
import org.astravia.android.domain.remote.AttachmentKind
import org.astravia.android.domain.remote.RemoteApi
import org.astravia.android.domain.remote.SettingsReply
import org.astravia.android.domain.remote.TerminalPhase
import org.astravia.android.domain.remote.SshAction
import org.astravia.android.domain.remote.MessageVersionAction
import org.astravia.android.domain.remote.MessageVersionResult
import org.astravia.android.domain.remote.QueueAction
import org.astravia.android.domain.remote.QueueRecall
import kotlinx.coroutines.async
import org.astravia.android.domain.remote.RemoteSessionState
import org.astravia.android.domain.remote.RemoteSessionStatus
import org.astravia.android.domain.remote.protocol.RemoteErrorCode
import org.astravia.android.domain.remote.protocol.RemoteEventName
import org.astravia.android.domain.remote.protocol.RemoteRequestMethod
import org.astravia.android.domain.work.DesktopMirror
import org.astravia.android.domain.work.FakeDesktop
import org.astravia.android.domain.work.IncomingShare
import org.astravia.android.domain.work.MirrorPlatform
import org.astravia.android.domain.work.ModelChoice
import org.astravia.android.domain.work.ProjectScope
import org.astravia.android.domain.work.PromptAttachment
import org.astravia.android.domain.work.MirrorError
import org.astravia.android.domain.work.PromptDraft
import org.astravia.android.domain.work.canFollowUp
import org.astravia.android.domain.work.eventually
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import org.astravia.android.domain.work.ToolOutputException
import org.astravia.android.domain.work.ToolOutputProblem
import org.astravia.android.domain.work.HtmlChatExport
import org.astravia.android.domain.work.textPreview
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class WorkViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private suspend fun TestScope.paired(): Pair<FakeDesktop, WorkViewModel> {
        val desktop = FakeDesktop(backgroundScope)
        desktop.handler = { request ->
            when (request.method) {
                RemoteRequestMethod.SessionList ->
                    respond(
                        request.requestId,
                        buildJsonObject {
                            putJsonArray("sessions") {
                                add(
                                    buildJsonObject {
                                        put("id", "s1")
                                        put("projectCwd", "/conv")
                                        put("title", "周报")
                                        put("updatedAt", 1)
                                        put("status", "idle")
                                    },
                                )
                            }
                        },
                    )
                RemoteRequestMethod.SessionConfigure ->
                    respond(request.requestId, buildJsonObject { putJsonObject("state") { put("status", "idle") } })
                RemoteRequestMethod.SessionCreate ->
                    respond(
                        request.requestId,
                        buildJsonObject {
                            putJsonObject("session") {
                                put("id", "s9")
                                put("projectCwd", "/conv")
                                put("title", "")
                                put("updatedAt", 2)
                                put("status", "idle")
                            }
                        },
                    )
                else -> respond(request.requestId, buildJsonObject {})
            }
        }
        val mirror =
            DesktopMirror(
                MirrorPlatform(MapSettings(), SettingsSecretStore(MapSettings()), MemorySessionCache(), desktop.createTransport, "Pixel", { testScheduler.currentTime }),
                backgroundScope,
            ).also { it.start() }
        assertTrue(mirror.pairWithCode(desktop.invite()))
        assertTrue(eventually { mirror.state.value.sessions.isNotEmpty() })
        return desktop to WorkViewModel(mirror)
    }

    private fun configures(desktop: FakeDesktop): List<JsonObject> =
        desktop.requests.filter { it.method == RemoteRequestMethod.SessionConfigure }.map { it.payload as JsonObject }

    @Test
    fun configureSendsOnlyWhatChanged() =
        runTest(dispatcher) {
            val (desktop, vm) = paired()
            val current = RemoteSessionState(RemoteSessionStatus.Idle, modelKey = "zai/glm-5", thinkingLevel = "high")

            vm.configure("s1", ModelChoice("zai/glm-5", "high"), current)
            assertTrue(eventually { true })
            assertTrue(configures(desktop).isEmpty(), "picking what is already set sends nothing")

            vm.configure("s1", ModelChoice("zai/glm-5", "max"), current)
            assertTrue(eventually { configures(desktop).size == 1 })
            assertEquals(setOf("thinkingLevel"), configures(desktop)[0].keys, "only the level changed")

            vm.configure("s1", ModelChoice("anthropic/fable", "high"), current)
            assertTrue(eventually { configures(desktop).size == 2 })
            val switched = configures(desktop)[1]
            assertEquals("anthropic/fable", switched["modelKey"]?.jsonPrimitive?.content)
            assertEquals("high", switched["thinkingLevel"]?.jsonPrimitive?.content, "a new model keeps the level the sheet showed")
        }

    @Test
    fun keepsADraftPerSessionAndPutsBackOneThatFailedToSend() =
        runTest(dispatcher) {
            val (desktop, vm) = paired()
            vm.setDraft("s1", PromptDraft("写周报"))
            vm.setDraft("s2", PromptDraft("另一个"))
            assertEquals("写周报", vm.drafts.value["s1"]?.text)
            assertEquals("另一个", vm.drafts.value["s2"]?.text)
            vm.setDraft("s2", PromptDraft(" "))
            assertEquals(" ", vm.drafts.value["s2"]?.text, "spaces being typed stay in the field")

            vm.send("s1", PromptDraft("写周报"))
            assertNull(vm.drafts.value["s1"], "the composer clears once the prompt is on its way")
            assertTrue(eventually { desktop.requests.any { it.method == RemoteRequestMethod.SessionPrompt } })

            desktop.reachable = false
            desktop.dropConnections()
            assertTrue(eventually { !vm.state.value.online })
            vm.send("s1", PromptDraft("断线时发的"))
            assertTrue(eventually { vm.drafts.value["s1"]?.text == "断线时发的" }, "a failed send is not lost")
            assertTrue(eventually { vm.state.value.lastError != null })
            vm.clearError()
            assertNull(vm.state.value.lastError)
            assertEquals(1, desktop.requests.count { it.method == RemoteRequestMethod.SessionPrompt })
            assertTrue((desktop.requests.first { it.method == RemoteRequestMethod.SessionPrompt }.payload as JsonObject)["attachments"] !is JsonArray)
        }

    @Test
    fun revisesAttachmentsFromAnExistingVersionWithoutOverwritingTheSessionDraft() =
        runTest(dispatcher) {
            val (desktop, vm) = paired()
            val fallback = desktop.handler
            vm.setDraft("s1", PromptDraft("keep draft"))
            desktop.handler = { request ->
                when (request.method) {
                    RemoteRequestMethod.SessionVersions -> respond(request.requestId, buildJsonObject {
                        put("status", "ready")
                        put("version", "v")
                        put("hasMore", false)
                        putJsonArray("messages") {
                            add(buildJsonObject {
                                put("entryId", "old")
                                put("text", "")
                                put("canEdit", false)
                                put("index", 0)
                                put("count", 1)
                                putJsonArray("materials") {
                                    add(buildJsonObject { put("kind", "image") })
                                    add(buildJsonObject { put("kind", "file"); put("name", "a.md") })
                                }
                            })
                            add(buildJsonObject {
                                put("entryId", "plain")
                                put("text", "original")
                                put("canEdit", true)
                                put("index", 0)
                                put("count", 1)
                                putJsonArray("materials") {}
                            })
                        }
                    })
                    RemoteRequestMethod.SessionUpload -> respond(request.requestId, buildJsonObject { put("uploadId", "new") })
                    RemoteRequestMethod.SessionVersionsChange -> respond(request.requestId, buildJsonObject { put("status", "changed") })
                    else -> fallback(this, request)
                }
            }
            desktop.emit(RemoteEventName.DeviceStatus, buildJsonObject { put("deviceName", "Desk"); put("messageVersions", true) })
            assertTrue(eventually { vm.state.value.link.desktop?.messageVersions == true })
            val page = (vm.messageVersions("s1") as MessageVersionResult.Ready).page
            val old = page.messages.first()
            assertTrue(old.canRevise && !old.canEdit)
            assertEquals("a.md", old.materials.last().name)
            assertNull(MessageVersionAction.Edit("unsafe").request(old, page))
            assertNull(MessageVersionAction.Revise("edit", setOf(2), emptyList()).request(old, page))
            val file = PromptAttachment(AttachmentKind.File, "b.md", "text/markdown", byteArrayOf(1))
            val action = MessageVersionAction.Revise("edit", setOf(1), listOf(file))
            assertEquals(MessageVersionResult.Changed, vm.changeMessageVersion("s1", page, old, action))
            val sent = desktop.requests.last { it.method == RemoteRequestMethod.SessionVersionsChange }
            assertEquals("s1", sent.sessionId)
            assertEquals(buildJsonObject {
                put("action", "editWithMaterials")
                put("entryId", "old")
                put("version", "v")
                put("text", "edit")
                putJsonArray("keep") { add(kotlinx.serialization.json.JsonPrimitive(1)) }
                putJsonArray("attachments") { add(kotlinx.serialization.json.JsonPrimitive("new")) }
            }, sent.payload)
            assertNull(MessageVersionAction.Revise(" ", emptySet(), emptyList()).request(old, page))
            val imageOnly = MessageVersionAction.Revise("", setOf(0), emptyList())
            assertEquals(MessageVersionResult.Changed, vm.changeMessageVersion("s1", page, old, imageOnly))
            val retained = desktop.requests.last { it.method == RemoteRequestMethod.SessionVersionsChange }
            assertEquals(buildJsonObject {
                put("action", "editWithMaterials")
                put("entryId", "old")
                put("version", "v")
                put("text", "")
                putJsonArray("keep") { add(kotlinx.serialization.json.JsonPrimitive(0)) }
            }, retained.payload)
            val plain = page.messages.last()
            assertTrue(plain.canEditMaterials && plain.canEdit && plain.materials.isEmpty())
            val firstAttachment = MessageVersionAction.Revise("", emptySet(), listOf(file))
            assertEquals(MessageVersionResult.Changed, vm.changeMessageVersion("s1", page, plain, firstAttachment))
            val uploaded = desktop.requests.last { it.method == RemoteRequestMethod.SessionVersionsChange }
            assertEquals(buildJsonObject {
                put("action", "editWithMaterials")
                put("entryId", "plain")
                put("version", "v")
                put("text", "")
                putJsonArray("keep") {}
                putJsonArray("attachments") { add(kotlinx.serialization.json.JsonPrimitive("new")) }
            }, uploaded.payload)
            assertEquals("keep draft", vm.drafts.value["s1"]?.text)
        }

    @Test
    fun editsHistoryWithoutStealingTheDraftThenSwitchesAndForksTheOriginal() =
        runTest(dispatcher) {
            val (desktop, vm) = paired()
            val fallback = desktop.handler
            val prompts = mutableListOf("original")
            var index = 0
            vm.setDraft("s1", PromptDraft("still typing"))
            assertEquals(MessageVersionResult.Failed, vm.messageVersions("s1"))
            assertFalse(desktop.requests.any { it.method == RemoteRequestMethod.SessionVersions })
            desktop.handler = { request ->
                when (request.method) {
                    RemoteRequestMethod.SessionVersions -> respond(request.requestId, buildJsonObject {
                        put("status", "ready")
                        put("version", index.toString())
                        put("hasMore", false)
                        putJsonArray("messages") {
                            add(buildJsonObject {
                                put("entryId", "entry-$index")
                                put("text", prompts[index])
                                put("index", index)
                                put("count", prompts.size)
                                put("canEdit", true)
                            })
                        }
                    })
                    RemoteRequestMethod.SessionVersionsChange -> {
                        val data = request.payload as JsonObject
                        val action = data.getValue("action").jsonPrimitive.content
                        assertEquals("s1", request.sessionId)
                        if (data.getValue("version").jsonPrimitive.content != index.toString()) {
                            respond(request.requestId, buildJsonObject { put("status", "conflict") })
                        } else if (action == "fork") {
                            respond(request.requestId, buildJsonObject {
                                put("status", "forked")
                                putJsonObject("session") { put("id", "fork"); put("projectCwd", "/docs"); put("title", prompts[index]) }
                            })
                        } else {
                            assertEquals("entry-$index", data.getValue("entryId").jsonPrimitive.content)
                            if (action == "edit") {
                                prompts += data.getValue("text").jsonPrimitive.content
                                index++
                            } else index--
                            respond(request.requestId, buildJsonObject { put("status", "changed") })
                        }
                    }
                    else -> fallback(this, request)
                }
            }
            desktop.emit(RemoteEventName.DeviceStatus, buildJsonObject { put("deviceName", "Desk"); put("messageVersions", true) })
            assertTrue(eventually { vm.state.value.link.desktop?.messageVersions == true })
            vm.open("s1")
            assertTrue(eventually { vm.state.value.transcript("s1").loaded })
            val old = (vm.messageVersions("s1") as MessageVersionResult.Ready).page
            suspend fun change(action: MessageVersionAction) = vm.changeMessageVersion("s1", old, old.messages.single(), action)
            assertFalse(old.messages.single().canEditMaterials)
            val file = PromptAttachment(AttachmentKind.File, "b.md", "text/markdown", byteArrayOf(1))
            assertEquals(MessageVersionResult.Failed, change(MessageVersionAction.Revise("edit", emptySet(), listOf(file))))
            assertFalse(desktop.requests.any { it.method == RemoteRequestMethod.SessionUpload })
            assertEquals(MessageVersionResult.Failed, change(MessageVersionAction.Previous))
            assertEquals(MessageVersionResult.Changed, change(MessageVersionAction.Edit("fixed")))
            val before = desktop.requests.count { it.method == RemoteRequestMethod.SessionHistory && it.sessionId == "s1" }
            desktop.emit(RemoteEventName.SessionState, buildJsonObject { put("status", "idle"); put("historyChanged", true) }, "s1")
            assertTrue(eventually { desktop.requests.count { it.method == RemoteRequestMethod.SessionHistory && it.sessionId == "s1" } > before })
            assertEquals(MessageVersionResult.Conflict, change(MessageVersionAction.Fork))
            val next = (vm.messageVersions("s1") as MessageVersionResult.Ready).page
            assertEquals("fixed", next.messages.single().text)
            assertEquals(MessageVersionResult.Changed, vm.changeMessageVersion("s1", next, next.messages.single(), MessageVersionAction.Previous))
            val fork = change(MessageVersionAction.Fork) as MessageVersionResult.Forked
            assertEquals("original", vm.state.value.session(fork.session.id)?.title)
            assertEquals("still typing", vm.drafts.value["s1"]?.text)
        }

    @Test
    fun exportsAllPagesOfTheSameConversationOrNoDocumentAtAll() =
        runTest(dispatcher) {
            val (desktop, vm) = paired()
            val fallback = desktop.handler
            val first = """[{"kind":"user","text":"First 🦉"},{"kind":"assistant","text":"Complete"""
            val last = """\nreply  "}]"""
            var mixed = false
            var invalid = false
            desktop.handler = { request ->
                when {
                    request.method != RemoteRequestMethod.SessionExport -> fallback(this, request)
                    request.sessionId == "large" -> fail(request.requestId, RemoteErrorCode.TooLarge, "limit")
                    else -> {
                        assertEquals("s1", request.sessionId)
                        val cursor = (request.payload as JsonObject)["offset"] != null
                        if (cursor) assertEquals(buildJsonObject {
                            put("snapshot", "current")
                            put("offset", first.length)
                        }, request.payload)
                        val tail = if (invalid) "}" else last
                        respond(request.requestId, buildJsonObject {
                            put("snapshot", if (cursor && mixed) "different" else "current")
                            put("offset", if (cursor) first.length else 0)
                            put("total", first.length + tail.length)
                            put("text", if (cursor) tail else first)
                        })
                    }
                }
            }
            suspend fun problem(id: String) = assertFailsWith<ToolOutputException> { vm.exportChat(id) }.problem
            assertEquals(ToolOutputProblem.Unavailable, problem("s1"))
            assertFalse(desktop.requests.any { it.method == RemoteRequestMethod.SessionExport })
            desktop.emit(RemoteEventName.DeviceStatus, buildJsonObject { put("deviceName", "Desk"); put("sessionExport", true) })
            assertTrue(eventually { vm.state.value.link.desktop?.sessionExport == true })
            val markdown = vm.exportChat("s1").markdown("Test\nchat", "You", "Reply")
            assertEquals("# Test chat\n\n## You\n\nFirst 🦉\n\n## Reply\n\nComplete\nreply  \n", markdown)
            assertEquals(markdown, textPreview(markdown).joinToString(""))
            mixed = true
            assertEquals(ToolOutputProblem.Unavailable, problem("s1"))
            mixed = false
            invalid = true
            assertEquals(ToolOutputProblem.Unavailable, problem("s1"))
            assertEquals(ToolOutputProblem.TooLarge, problem("large"))
        }

    @Test
    fun requestsHtmlOnEveryPageAndRejectsOlderOrIncompleteDocuments() = runTest(dispatcher) {
        val (desktop, vm) = paired()
        fun status(html: Boolean) = buildJsonObject {
            put("deviceName", "Desk")
            put("sessionExport", true)
            if (html) put("sessionExportHtml", true)
        }
        desktop.emit(RemoteEventName.DeviceStatus, status(false))
        assertTrue(eventually { vm.state.value.link.desktop?.sessionExport == true })
        assertFailsWith<ToolOutputException> { vm.exportHtml("s1") }
        assertFalse(desktop.requests.any { it.method == RemoteRequestMethod.SessionExport })
        val fallback = desktop.handler
        val first = "<!doctype html><html><style>body{color:blue}</style><main><h2>A</h2><p>🦉 &lt;img src=&quot;foo&quot;&gt; &amp;lt;</p>"
        val second = """<img src="data:image/png;base64,AA=="></main></html>"""
        var tail = second
        desktop.handler = { request ->
            if (request.method != RemoteRequestMethod.SessionExport) fallback(this, request)
            else {
                assertEquals("s1", request.sessionId)
                val next = "offset" in (request.payload as JsonObject)
                assertEquals(buildJsonObject {
                    put("format", "html")
                    if (next) {
                        put("snapshot", "snap")
                        put("offset", first.length)
                    }
                }, request.payload)
                respond(request.requestId, buildJsonObject {
                    put("snapshot", "snap")
                    put("offset", if (next) first.length else 0)
                    put("total", first.length + tail.length)
                    put("text", if (next) tail else first)
                })
            }
        }
        desktop.emit(RemoteEventName.DeviceStatus, status(true))
        assertTrue(eventually { vm.state.value.link.desktop?.sessionExportHtml == true })
        val chat = vm.exportHtml("s1")
        assertEquals(first + second, chat.source)
        assertEquals("A\n🦉 <img src=\"foo\"> &lt;\n[Image]\n", chat.preview("Image"))
        assertFailsWith<ToolOutputException> { HtmlChatExport("<!doctype html><html><p>Hello</p></html>") }
        assertFailsWith<ToolOutputException> { HtmlChatExport("<!doctype html><html><main>Content</html>") }
        assertFailsWith<ToolOutputException> { HtmlChatExport("<!doctype html><html><main></main></html>") }
        assertEquals("", HtmlChatExport("").preview("Image"))
        tail = "</p>"
        assertEquals(ToolOutputProblem.Unavailable, assertFailsWith<ToolOutputException> { vm.exportHtml("s1") }.problem)
    }

    @Test
    fun sendsOnlyAdvertisedDesktopSettingsAndWaitsForTemplateApproval() = runTest(dispatcher) {
        val (desktop, vm) = paired()
        val client = vm.desktopSettings()
        val fallback = desktop.handler
        val methods = listOf(
            RemoteRequestMethod.KnowledgeSettings, RemoteRequestMethod.AutomationNotifications, RemoteRequestMethod.DesktopIntegrations,
        )
        fun status(advertise: Boolean) = buildJsonObject {
            put("deviceName", "Desk")
            put("knowledge", true)
            put("automations", true)
            if (advertise) {
                put("knowledgeSettings", true)
                put("automationNotifications", true)
                put("desktopIntegrations", true)
            }
        }
        desktop.emit(RemoteEventName.DeviceStatus, status(false))
        assertTrue(eventually { vm.state.value.link.desktop?.knowledge == true })
        assertEquals(SettingsReply.Failed, client.notifications("job"))
        assertEquals(SettingsReply.Failed, client.knowledge())
        assertEquals(SettingsReply.Failed, client.integrations())
        assertFalse(desktop.requests.any { it.method in methods })
        desktop.handler = { request ->
            when (request.method) {
                RemoteRequestMethod.KnowledgeSettings -> {
                    assertEquals(buildJsonObject { put("action", "get") }, request.payload)
                    respond(request.requestId, buildJsonObject {
                        put("status", "ready")
                        putJsonObject("settings") {
                            put("revision", "v1")
                            put("enabled", true)
                            put("intervalMinutes", 3)
                            put("concurrency", 1)
                            put("modelKey", "")
                            put("reasoningLevel", "")
                            putJsonArray("models") {}
                        }
                    })
                }
                RemoteRequestMethod.AutomationNotifications -> {
                    assertEquals(buildJsonObject { put("action", "get"); put("id", "job") }, request.payload)
                    kotlinx.coroutines.delay(45_000)
                    respond(request.requestId, buildJsonObject { put("status", "cancelled") })
                }
                RemoteRequestMethod.DesktopIntegrations -> {
                    assertEquals(buildJsonObject { put("action", "list") }, request.payload)
                    respond(request.requestId, buildJsonObject {
                        put("status", "ready")
                        put("revision", "v2")
                        putJsonArray("items") {}
                    })
                }
                else -> fallback(this, request)
            }
        }
        desktop.emit(RemoteEventName.DeviceStatus, status(true))
        assertTrue(eventually { vm.state.value.link.desktop?.desktopIntegrations == true })
        assertEquals("v1", (client.knowledge() as SettingsReply.Loaded).value.revision)
        assertEquals("v2", (client.integrations() as SettingsReply.Loaded).value.revision)
        assertEquals(SettingsReply.Cancelled, client.notifications("job"))
        desktop.emit(RemoteEventName.DeviceStatus, status(false))
        assertTrue(eventually { vm.state.value.link.desktop?.desktopIntegrations != true })
        assertEquals(SettingsReply.Failed, client.knowledge())
        assertEquals(3, desktop.requests.count { it.method in methods })
    }

    @Test
    fun terminalApprovalPollingInputAndExitStayBoundToOneSessionAndApproval() = runTest(dispatcher) {
        val (desktop, vm) = paired()
        val fallback = desktop.handler
        assertNull(vm.terminal("s1"))
        fun status(control: Boolean) = buildJsonObject {
            put("deviceName", "Desk")
            put("sessionTerminal", true)
            put("desktopControl", control)
        }
        desktop.emit(RemoteEventName.DeviceStatus, status(false))
        assertTrue(eventually { vm.state.value.link.desktop?.sessionTerminal == true })
        assertNull(vm.terminal("s1"))
        desktop.emit(RemoteEventName.DeviceStatus, status(true))
        assertTrue(eventually { vm.state.value.link.desktop?.canOpenTerminal == true })
        val sent = mutableListOf<JsonObject>()
        val releaseRead = CompletableDeferred<Unit>()
        val releaseOpen = CompletableDeferred<Unit>()
        var reads = 0
        fun ready(version: Int, text: String? = null, exited: Boolean = false) = buildJsonObject {
            put("status", "ready")
            put("version", version)
            put("backend", "local")
            put("truncated", version >= 3)
            put("resize", true)
            put("exited", exited)
            if (text != null) put("text", text)
        }
        desktop.handler = { request ->
            if (request.method != RemoteRequestMethod.SessionTerminal) fallback(this, request)
            else {
                assertEquals("s1", request.sessionId)
                val payload = request.payload as JsonObject
                sent += payload
                val reply = when (payload.getValue("action").jsonPrimitive.content) {
                    "open" -> {
                        assertEquals("80", payload.getValue("cols").jsonPrimitive.content)
                        assertEquals("24", payload.getValue("rows").jsonPrimitive.content)
                        if (sent.size == 1) kotlinx.coroutines.delay(40_000) else releaseOpen.await()
                        ready(1, "Initial")
                    }
                    "read" -> {
                        reads++
                        if (reads == 1) {
                            assertEquals("1", payload.getValue("version").jsonPrimitive.content)
                            releaseRead.await()
                            ready(2, "Stale")
                        } else {
                            assertEquals("5", payload.getValue("version").jsonPrimitive.content)
                            ready(6, "Done", exited = true)
                        }
                    }
                    "write" -> when (payload.getValue("data").jsonPrimitive.content) {
                        "🦉\r" -> ready(3, "Fresh")
                        "\u0003" -> ready(5, "")
                        else -> error("Unexpected write")
                    }
                    "resize" -> {
                        assertEquals("120", payload.getValue("cols").jsonPrimitive.content)
                        assertEquals("24", payload.getValue("rows").jsonPrimitive.content)
                        ready(4)
                    }
                    "close" -> buildJsonObject { put("status", "closed") }
                    else -> error("Unexpected terminal action")
                }
                respond(request.requestId, reply)
            }
        }
        val terminal = assertNotNull(vm.terminal("s1"))
        assertTrue(sent.isEmpty())
        terminal.open()
        assertTrue(eventually { sent.isNotEmpty() })
        assertEquals(TerminalPhase.Opening, terminal.state.value.phase)
        assertFalse(terminal.write("early"))
        assertTrue(eventually(43_000) { reads == 1 })
        assertEquals("Initial", terminal.state.value.text)
        assertFalse(terminal.write("🦉".repeat(2049)))
        assertTrue(terminal.write("🦉\r"))
        releaseRead.complete(Unit)
        assertFalse(terminal.resize(160))
        assertTrue(terminal.resize(120))
        assertEquals(120, terminal.state.value.columns)
        assertTrue(terminal.state.value.truncated)
        assertEquals("Fresh", terminal.state.value.text)
        assertTrue(terminal.write("\u0003"))
        assertEquals("", terminal.state.value.text)
        assertTrue(eventually { terminal.state.value.phase == TerminalPhase.Exited && sent.last()["action"]?.jsonPrimitive?.content == "close" })
        assertEquals("Done", terminal.state.value.text)
        assertFalse(terminal.write("late"))
        terminal.close()
        val first = sent.map { it.getValue("terminalId").jsonPrimitive.content }.distinct().single()
        assertEquals(first, java.util.UUID.fromString(first).toString())
        assertEquals(listOf("open", "read", "write", "resize", "write", "read", "close"), sent.map { it.getValue("action").jsonPrimitive.content })
        val next = assertNotNull(vm.terminal("s1"))
        next.open()
        assertTrue(eventually { sent.size == 8 })
        val second = sent.last().getValue("terminalId").jsonPrimitive.content
        assertTrue(first != second)
        next.close()
        assertTrue(eventually { next.state.value.phase == TerminalPhase.Closed })
        assertEquals(second, sent.last().getValue("terminalId").jsonPrimitive.content)
        releaseOpen.complete(Unit)
        kotlinx.coroutines.delay(1_000)
        assertEquals(9, sent.size)
        assertEquals(TerminalPhase.Closed, next.state.value.phase)
    }

    @Test
    fun fetchesCurrentBranchDiagnosticsAndOnlyManagesSshWithDesktopPermission() = runTest(dispatcher) {
        val (desktop, vm) = paired()
        val fallback = desktop.handler
        val settings = vm.desktopSettings()
        fun status(allow: Boolean) = buildJsonObject {
            put("deviceName", "Desk")
            put("sessionDiagnostics", allow)
            put("desktopSsh", true)
            put("projectManagement", allow)
        }
        var invalid = false
        desktop.handler = handler@{ request ->
            val response = when (request.method) {
                RemoteRequestMethod.SessionDiagnostics -> {
                    assertEquals("s1", request.sessionId)
                    assertEquals(buildJsonObject {}, request.payload)
                    val count = if (invalid) 0 else 121
                    Json.parseToJsonElement("""{
                        "requests":[{"at":1,"provider":"desk","model":"chat","inputTokens":3,"outputTokens":4,"cacheRead":5,"cacheWrite":6,"stopReason":"stop"}],
                        "tools":[{"at":2,"id":"t","name":"browser","status":"ok","durationMs":31}],
                        "workflows":[{"id":"w","title":"Report","status":"running","done":2,"total":4}],
                        "toolCount":$count,"requestCount":1,"workflowCount":1,"workflowsAvailable":true
                    }""")
                }
                RemoteRequestMethod.DesktopSsh -> {
                    assertNull(request.sessionId)
                    val data = request.payload as JsonObject
                    if (data.getValue("action").jsonPrimitive.content == "list") {
                        assertEquals(buildJsonObject { put("action", "list") }, data)
                        Json.parseToJsonElement("""{"status":"ready","revision":"one","hosts":[
                            {"id":"h","target":"dev","status":"connected","label":"Dev","projectCount":0,"targetEditable":true}
                        ],"forwards":[]}""")
                    } else {
                        assertEquals(Json.parseToJsonElement("""{"action":"addProject","revision":"one","hostId":"h","remotePath":"/work"}"""), data)
                        kotlinx.coroutines.delay(45_000)
                        Json.parseToJsonElement("""{"status":"changed"}""")
                    }
                }
                else -> return@handler fallback(this, request)
            }
            respond(request.requestId, response)
        }
        desktop.emit(RemoteEventName.DeviceStatus, status(false))
        assertTrue(eventually { vm.state.value.link.desktop?.desktopSsh == true })
        assertNull(vm.diagnostics("s1"))
        assertEquals(SettingsReply.Failed, settings.ssh())
        assertFalse(desktop.requests.any { it.method == RemoteRequestMethod.DesktopSsh || it.method == RemoteRequestMethod.SessionDiagnostics })
        desktop.emit(RemoteEventName.DeviceStatus, status(true))
        assertTrue(eventually { vm.state.value.link.desktop?.canManageSsh == true })
        val diagnostics = assertNotNull(vm.diagnostics("s1"))
        assertEquals(121, diagnostics.toolCount)
        assertEquals(31L, diagnostics.tools.single().durationMs)
        assertEquals("Report", diagnostics.workflows.single().title)
        assertEquals(5L, diagnostics.requests.single().cacheRead)
        invalid = true
        assertNull(vm.diagnostics("s1"))
        val catalog = (settings.ssh() as SettingsReply.Loaded).value
        assertEquals(SettingsReply.Changed, settings.changeSsh(catalog, SshAction.Project(catalog.hosts.single(), "/work")))
        desktop.emit(RemoteEventName.DeviceStatus, status(false))
        assertTrue(eventually { vm.state.value.link.desktop?.canManageSsh == false })
        assertEquals(SettingsReply.Failed, settings.changeSsh(catalog, SshAction.Remove(catalog.hosts.single())))
    }

    @Test
    fun searchesTheActiveSessionAndPagesThroughOlderHistoryToTheSelectedHit() =
        runTest(dispatcher) {
            val (desktop, vm) = paired()
            val fallback = desktop.handler
            assertNull(vm.timeline("s1", "needle"))
            desktop.handler = { request ->
                val before = (request.payload as? JsonObject)?.get("before")?.jsonPrimitive?.content
                when (request.method) {
                    RemoteRequestMethod.SessionHistory -> respond(request.requestId, buildJsonObject {
                        val key = when (before) {
                            "new" -> "middle"
                            "middle" -> "old"
                            else -> "new"
                        }
                        putJsonArray("entries") {
                            add(buildJsonObject {
                                put("kind", "user")
                                put("id", key)
                                put("text", "needle $key")
                                put("at", 1)
                            })
                        }
                        put("hasMore", key != "old")
                        putJsonObject("state") { put("status", "idle") }
                    })
                    RemoteRequestMethod.SessionTimeline -> respond(request.requestId, buildJsonObject {
                        assertEquals("s1", request.sessionId)
                        assertEquals("needle", (request.payload as JsonObject)["query"]?.jsonPrimitive?.content)
                        val key = if (before == "new") "old" else "new"
                        put("hasMore", true)
                        putJsonArray("hits") {
                            add(buildJsonObject {
                                put("kind", "user")
                                put("id", key)
                                put("snippet", "needle $key")
                            })
                        }
                    })
                    else -> fallback(this, request)
                }
            }
            desktop.emit(RemoteEventName.DeviceStatus, buildJsonObject { put("deviceName", "Desk"); put("sessionTimeline", true) })
            assertTrue(eventually { vm.state.value.link.desktop?.sessionTimeline == true })
            vm.open("s1")
            vm.setDraft("s1", PromptDraft("still typing"))
            assertTrue(eventually { vm.state.value.transcript("s1").olderBefore == "new" })
            val head = assertNotNull(vm.timeline("s1", "needle"))
            assertNull(vm.timeline("s1", "different", head))
            val page = assertNotNull(vm.timeline("s1", "needle", head))
            assertEquals(listOf("new", "old"), page.hits.map { it.id })
            assertNull(vm.timeline("s1", "needle", page), "a repeated cursor must not be appended")
            assertTrue(vm.locateMessage("s1", page.hits.last()))
            assertEquals(listOf("old", "middle", "new"), vm.state.value.transcript("s1").items.map { it.id })
            assertEquals("still typing", vm.drafts.value["s1"]?.text)
        }

    @Test
    fun deletesOnlyTheReviewedPromptAndReloadsHistoryWithoutLosingTheDraft() =
        runTest(dispatcher) {
            val (desktop, vm) = paired()
            val fallback = desktop.handler
            var removed = false
            desktop.handler = { request ->
                when (request.method) {
                    RemoteRequestMethod.SessionHistory -> respond(request.requestId, buildJsonObject {
                        putJsonArray("entries") {
                            if (!removed) add(buildJsonObject {
                                put("kind", "user")
                                put("id", "saved")
                                put("text", "original")
                                put("at", 1)
                            })
                            add(buildJsonObject {
                                put("kind", "user")
                                put("id", "later")
                                put("text", "follow up")
                                put("at", 2)
                            })
                        }
                        putJsonObject("state") { put("status", "idle") }
                    })
                    RemoteRequestMethod.SessionVersions -> respond(request.requestId, buildJsonObject {
                        put("status", "ready")
                        put("version", "reviewed")
                        put("hasMore", false)
                        putJsonArray("messages") {
                            for (id in listOf("later", "saved")) add(buildJsonObject {
                                put("entryId", id)
                                put("text", if (id == "saved") "original" else "follow up")
                                put("index", 0)
                                put("count", 1)
                                put("canEdit", id == "saved")
                            })
                        }
                    })
                    RemoteRequestMethod.SessionVersionsChange -> {
                        assertEquals("s1", request.sessionId)
                        assertEquals(buildJsonObject {
                            put("version", "reviewed")
                            put("entryId", "saved")
                            put("action", "delete")
                        }, request.payload)
                        removed = true
                        respond(request.requestId, buildJsonObject { put("status", "changed") })
                    }
                    else -> fallback(this, request)
                }
            }
            desktop.emit(RemoteEventName.DeviceStatus, buildJsonObject { put("deviceName", "Desk"); put("messageVersions", true) })
            assertTrue(eventually { vm.state.value.link.desktop?.messageVersions == true })
            vm.open("s1")
            vm.setDraft("s1", PromptDraft("still typing"))
            fun ids() = vm.state.value.transcript("s1").items.map { it.id }
            assertTrue(eventually { ids() == listOf("saved", "later") })
            val page = (vm.messageVersions("s1") as MessageVersionResult.Ready).page
            suspend fun remove(index: Int) = vm.changeMessageVersion("s1", page, page.messages[index], MessageVersionAction.Delete)
            assertEquals(MessageVersionResult.Failed, remove(1))
            desktop.emit(RemoteEventName.DeviceStatus, buildJsonObject {
                put("deviceName", "Desk")
                put("messageVersions", true)
                put("messageDeletion", true)
            })
            assertTrue(eventually { vm.state.value.link.desktop?.messageDeletion == true })
            assertEquals(MessageVersionResult.Failed, remove(0))
            assertFalse(desktop.requests.any { it.method == RemoteRequestMethod.SessionVersionsChange })
            assertEquals(MessageVersionResult.Changed, remove(1))
            desktop.emit(RemoteEventName.SessionState, buildJsonObject { put("status", "idle"); put("historyChanged", true) }, "s1")
            assertTrue(eventually { ids() == listOf("later") })
            assertEquals("still typing", vm.drafts.value["s1"]?.text)
        }

    @Test
    fun restoresQueueMaterialsAndKeepsReferencesOnRejectedSend() =
        runTest(dispatcher) {
            val (desktop, vm) = paired()
            val fallback = desktop.handler
            val attempts = mutableListOf<JsonObject>()
            var malformed = true
            var removals = 0
            val queue = buildJsonObject {
                put("paused", false)
                putJsonArray("entries") {
                    add(buildJsonObject {
                        put("id", "b"); put("behavior", "followUp"); put("kind", "message"); put("displayText", "Review")
                    })
                }
            }
            desktop.handler = { request ->
                when (request.method) {
                    RemoteRequestMethod.SessionQueueDraft -> {
                        assertEquals("true", (request.payload as JsonObject)["includeAttachments"]?.jsonPrimitive?.content)
                        respond(request.requestId, buildJsonObject {
                            put("itemId", "b"); put("text", "")
                            put("materials", buildJsonObject {
                                put("id", "original")
                                if (!malformed) {
                                    putJsonArray("files") {
                                        add(buildJsonObject { put("kind", "file"); put("name", "report.md") })
                                        add(buildJsonObject { put("kind", "directory"); put("name", "docs") })
                                    }
                                    put("imageCount", 1); put("contextCount", 2); put("resourceCount", 1)
                                }
                            })
                        })
                    }
                    RemoteRequestMethod.SessionQueue -> {
                        assertEquals("original", vm.drafts.value["s1"]?.materials?.id)
                        assertEquals("original", (request.payload as JsonObject)["draftId"]?.jsonPrimitive?.content)
                        removals++
                        respond(request.requestId, buildJsonObject { put("paused", false); putJsonArray("entries") {} })
                    }
                    RemoteRequestMethod.SessionPromptRecalled -> {
                        attempts += request.payload as JsonObject
                        if (attempts.size == 1) fail(request.requestId, RemoteErrorCode.NotFound, "expired")
                        else respond(request.requestId, buildJsonObject { put("accepted", true) })
                    }
                    else -> fallback(this, request)
                }
            }
            desktop.emit(RemoteEventName.DeviceStatus, buildJsonObject {
                put("deviceName", "Desk"); put("sessionQueue", true); put("queueEditing", true); put("queueAttachments", true)
            })
            desktop.emit(RemoteEventName.SessionState, buildJsonObject { put("status", "running"); put("queue", queue) }, "s1")
            assertTrue(eventually { vm.state.value.link.desktop?.queueAttachments == true && vm.state.value.canFollowUp("s1") &&
                vm.state.value.transcript("s1").sessionState.queue?.entries?.size == 1 })
            assertEquals(QueueRecall.Failed, vm.recallFollowUp("s1", "b"))
            assertEquals(0, removals)
            malformed = false
            assertEquals(QueueRecall.Restored, vm.recallFollowUp("s1", "b"))
            assertEquals(1, removals)
            val restored = checkNotNull(vm.drafts.value["s1"])
            assertTrue(restored.text.isEmpty() && !restored.isEmpty && !restored.canSend)
            val draft = restored.copy(text = "edited")
            assertFalse(draft.canStartGoal)
            assertEquals(listOf("report.md", "docs/"), draft.materials?.files?.map { it.name })
            assertEquals(2, draft.materials?.contextCount)
            vm.setDraft("s1", draft)
            vm.followUp("s1", draft)
            assertTrue(eventually { vm.state.value.lastError == MirrorError.RecalledUnavailable })
            assertEquals(draft, vm.drafts.value["s1"])
            assertEquals(buildJsonObject { put("text", "edited"); put("draftId", "original"); put("streamingBehavior", "followUp") }, attempts.first())
            vm.clearError()
            desktop.emit(RemoteEventName.SessionState, buildJsonObject { put("status", "idle") }, "s1")
            assertTrue(eventually { !vm.state.value.canFollowUp("s1") })
            vm.send("s1", draft)
            assertTrue(eventually { attempts.size == 2 && vm.drafts.value["s1"] == null })
            assertEquals(buildJsonObject { put("text", "edited"); put("draftId", "original") }, attempts.last())
        }

    @Test
    fun reordersAndRestoresOnlyAfterCheckingTheOriginalDraftAgain() =
        runTest(dispatcher) {
            val (desktop, vm) = paired()
            val fallback = desktop.handler
            val full = "line\n".repeat(180) + "tail"
            val started = CompletableDeferred<Unit>()
            val reply = CompletableDeferred<Unit>()
            val commands = mutableListOf<String>()
            var rejectRemoval = true
            fun queue(vararg ids: String) = buildJsonObject {
                put("paused", true)
                putJsonArray("entries") {
                    ids.forEach { id ->
                        add(buildJsonObject {
                            put("id", id)
                            put("behavior", "followUp")
                            put("kind", "message")
                            put("displayText", "Preview")
                        })
                    }
                }
            }
            desktop.handler = { request ->
                when (request.method) {
                    RemoteRequestMethod.SessionQueueDraft -> {
                        assertEquals("s1", request.sessionId)
                        started.complete(Unit)
                        reply.await()
                        respond(request.requestId, buildJsonObject { put("itemId", "b"); put("text", full) })
                    }
                    RemoteRequestMethod.SessionQueue -> {
                        val payload = request.payload as JsonObject
                        val action = payload.getValue("action").jsonPrimitive.content
                        commands += action
                        if (action == "swap") {
                            assertEquals("a", payload.getValue("firstId").jsonPrimitive.content)
                            assertEquals("b", payload.getValue("secondId").jsonPrimitive.content)
                            respond(request.requestId, queue("b", "a"))
                        } else {
                            assertEquals(full, vm.drafts.value["s1"]?.text)
                            assertEquals("b", payload.getValue("itemId").jsonPrimitive.content)
                            if (rejectRemoval) fail(request.requestId, RemoteErrorCode.Busy, "Busy")
                            else respond(request.requestId, queue("a"))
                        }
                    }
                    else -> fallback(this, request)
                }
            }
            desktop.emit(RemoteEventName.DeviceStatus, buildJsonObject { put("deviceName", "Desk"); put("sessionQueue", true) })
            desktop.emit(RemoteEventName.SessionState, buildJsonObject { put("status", "running"); put("queue", queue("a", "b")) }, "s1")
            fun entries() = vm.state.value.transcript("s1").sessionState.queue?.entries?.map { it.id }
            assertTrue(eventually { entries() == listOf("a", "b") })
            assertFalse(vm.swapQueued("s1", "a", "b"))
            assertEquals(QueueRecall.Failed, vm.recallFollowUp("s1", "b"))
            desktop.emit(RemoteEventName.DeviceStatus, buildJsonObject {
                put("deviceName", "Desk"); put("sessionQueue", true); put("queueEditing", true)
            })
            assertTrue(eventually { vm.state.value.link.desktop?.queueEditing == true })
            assertTrue(vm.swapQueued("s1", "a", "b"))
            assertFalse(vm.swapQueued("s1", "a", "b"))
            assertEquals(listOf("b", "a"), entries())
            val pending = async { vm.recallFollowUp("s1", "b") }
            assertTrue(eventually { started.isCompleted })
            vm.setDraft("s1", PromptDraft("typed"))
            reply.complete(Unit)
            assertEquals(QueueRecall.Occupied, pending.await())
            assertEquals("typed", vm.drafts.value["s1"]?.text)
            assertEquals(listOf("swap"), commands)
            vm.setDraft("s1", PromptDraft())
            assertEquals(QueueRecall.Uncertain, vm.recallFollowUp("s1", "b"))
            assertEquals(full, vm.drafts.value["s1"]?.text)
            vm.clearError()
            vm.setDraft("s1", PromptDraft())
            rejectRemoval = false
            assertEquals(QueueRecall.Restored, vm.recallFollowUp("s1", "b"))
            assertEquals(listOf("a"), entries())
            assertEquals(full, vm.drafts.value["s1"]?.text)
        }

    @Test
    fun aRunningChatQueuesOnlyAfterAcceptanceAndDisplaysOnlyRealUserEvents() =
        runTest(dispatcher) {
            val (desktop, vm) = paired()
            val fallback = desktop.handler
            val draft = PromptDraft("Include yesterday")
            var reject = true
            val pausedRead = CompletableDeferred<Unit>()
            val finishRead = CompletableDeferred<Unit>()
            val finishSend = CompletableDeferred<Unit>()
            var holdSend = false
            val actions = mutableListOf<String>()
            fun queue(paused: Boolean = false, steer: Boolean = false, empty: Boolean = false) = buildJsonObject {
                put("paused", paused)
                putJsonArray("entries") {
                    if (!empty) add(buildJsonObject {
                        put("id", "q1")
                        put("behavior", if (steer) "steer" else "followUp")
                        put("kind", "message")
                        put("displayText", draft.text)
                    })
                }
            }
            suspend fun publish(snapshot: JsonObject? = null, status: String = "running") {
                desktop.emit(RemoteEventName.SessionState, buildJsonObject {
                    put("status", status)
                    if (snapshot != null) put("queue", snapshot)
                }, "s1")
            }
            desktop.handler = { request ->
                when (request.method) {
                    RemoteRequestMethod.SessionPrompt -> {
                        val payload = request.payload as JsonObject
                        assertEquals("s1", request.sessionId)
                        assertEquals("followUp", payload["streamingBehavior"]?.jsonPrimitive?.content)
                        assertEquals(draft.text, payload["text"]?.jsonPrimitive?.content)
                        if (holdSend) finishSend.await()
                        if (reject) fail(request.requestId, RemoteErrorCode.Busy, "Busy")
                        else respond(request.requestId, buildJsonObject {
                            put("accepted", true)
                            put("queued", true)
                            put("queue", queue())
                        })
                    }
                    RemoteRequestMethod.SessionQueue -> {
                        val payload = request.payload as JsonObject
                        val action = payload.getValue("action").jsonPrimitive.content
                        actions += action
                        assertEquals("s1", request.sessionId)
                        if (action == "guide" || action == "remove") assertEquals("q1", payload["itemId"]?.jsonPrimitive?.content)
                        else assertNull(payload["itemId"])
                        if (action == "list") {
                            pausedRead.complete(Unit)
                            finishRead.await()
                        }
                        respond(request.requestId, queue(steer = action == "guide", empty = action == "remove"))
                    }
                    else -> fallback(this, request)
                }
            }
            fun chat() = vm.state.value.transcript("s1")
            publish()
            assertTrue(eventually { chat().sessionState.status == RemoteSessionStatus.Running })
            vm.setDraft("s1", draft)
            vm.followUp("s1", draft)
            vm.changeQueue("s1", QueueAction.List)
            assertTrue(eventually { true })
            assertTrue(desktop.requests.none { it.method == RemoteRequestMethod.SessionPrompt || it.method == RemoteRequestMethod.SessionQueue })

            desktop.emit(RemoteEventName.DeviceStatus, buildJsonObject { put("deviceName", "Desk"); put("sessionQueue", true) })
            assertTrue(eventually { vm.state.value.link.desktop?.sessionQueue == true })
            vm.followUp("s1", draft)
            assertTrue(eventually { vm.state.value.lastError != null })
            assertEquals(draft, vm.drafts.value["s1"])
            assertTrue(chat().items.isEmpty())
            vm.clearError()
            reject = false
            vm.followUp("s1", draft)
            vm.followUp("s1", draft)
            assertTrue(eventually { chat().sessionState.queue?.entries?.singleOrNull()?.id == "q1" })
            assertNull(vm.drafts.value["s1"])
            assertEquals(2, desktop.requests.count { it.method == RemoteRequestMethod.SessionPrompt })
            assertTrue(chat().items.isEmpty())
            publish(status = "thinking")
            assertTrue(eventually { chat().sessionState.status == RemoteSessionStatus.Thinking })
            assertEquals(draft.text, chat().sessionState.queue?.entries?.single()?.displayText)
            vm.changeQueue("s1", QueueAction.Guide, "q1")
            assertTrue(eventually { chat().sessionState.queue?.entries?.single()?.steering == true })
            vm.changeQueue("s1", QueueAction.List)
            assertTrue(eventually { pausedRead.isCompleted })
            publish(queue(paused = true))
            assertTrue(eventually { chat().sessionState.queue?.paused == true })
            finishRead.complete(Unit)
            assertTrue(eventually { vm.state.value.updatingQueues.isEmpty() })
            assertTrue(chat().sessionState.queue?.paused == true)
            vm.changeQueue("s1", QueueAction.Guide, "q1")
            vm.changeQueue("s1", QueueAction.Resume)
            assertTrue(eventually { chat().sessionState.queue?.paused == false })
            vm.changeQueue("s1", QueueAction.Remove, "q1")
            assertTrue(eventually { chat().sessionState.queue?.entries?.isEmpty() == true })
            assertEquals(listOf("guide", "list", "resume", "remove"), actions)
            assertTrue(chat().items.isEmpty())
            publish(queue())
            desktop.emit(RemoteEventName.SessionMessage, buildJsonObject { put("kind", "user"); put("text", draft.text) }, "s1")
            publish(queue(empty = true))
            assertTrue(eventually { chat().items.size == 1 && chat().sessionState.queue?.entries?.isEmpty() == true })
            holdSend = true
            vm.setDraft("s1", draft)
            vm.followUp("s1", draft)
            assertTrue(eventually { "s1" in vm.state.value.updatingQueues })
            val next = PromptDraft("A new draft")
            vm.setDraft("s1", next)
            finishSend.complete(Unit)
            assertTrue(eventually { vm.state.value.updatingQueues.isEmpty() })
            assertEquals(next, vm.drafts.value["s1"])
            publish(status = "waiting_input")
            assertTrue(eventually { chat().sessionState.status == RemoteSessionStatus.WaitingInput })
            vm.followUp("s1", next)
            assertTrue(eventually { true })
            assertEquals(next, vm.drafts.value["s1"])
            assertEquals(3, desktop.requests.count { it.method == RemoteRequestMethod.SessionPrompt })
        }

    @Test
    fun aFollowUpChecksTheSessionAgainWhenTheAttachmentFinishesUploading() =
        runTest(dispatcher) {
            val (desktop, vm) = paired()
            val fallback = desktop.handler
            val draft = PromptDraft("Review the document").adding(
                PromptAttachment(AttachmentKind.File, "notes.txt", "text/plain", byteArrayOf(1)),
            )
            var receipt = CompletableDeferred<Unit>()
            var uploads = 0
            var submitted = 0
            desktop.handler = { request ->
                when (request.method) {
                    RemoteRequestMethod.SessionUpload -> {
                        uploads++
                        receipt.await()
                        respond(request.requestId, buildJsonObject { put("uploadId", "u") })
                    }
                    RemoteRequestMethod.SessionPrompt -> {
                        submitted++
                        val body = request.payload as JsonObject
                        assertEquals("followUp", body["streamingBehavior"]?.jsonPrimitive?.content)
                        assertEquals("u", (body["attachments"] as JsonArray).single().jsonPrimitive.content)
                        respond(request.requestId, buildJsonObject { put("accepted", true) })
                    }
                    else -> fallback(this, request)
                }
            }
            suspend fun publish(status: String, paused: Boolean = false, plan: Boolean = false) {
                desktop.emit(RemoteEventName.SessionState, buildJsonObject {
                    put("status", status)
                    put("pendingPlanReview", plan)
                    putJsonObject("queue") {
                        put("paused", paused)
                        putJsonArray("entries") {}
                    }
                }, "s1")
            }
            suspend fun beginUpload() {
                receipt = CompletableDeferred()
                publish("running")
                assertTrue(eventually { vm.state.value.canFollowUp("s1") })
                val before = uploads
                vm.setDraft("s1", draft)
                vm.followUp("s1", draft)
                assertTrue(eventually { uploads > before })
            }
            desktop.emit(RemoteEventName.DeviceStatus, buildJsonObject { put("deviceName", "Desk"); put("sessionQueue", true) })
            for (change in listOf("aborted", "error", "paused", "waiting_input", "review", "completed")) {
                beginUpload()
                when (change) {
                    "paused" -> publish("running", paused = true)
                    "review" -> publish("waiting_input", plan = true)
                    else -> publish(change)
                }
                assertTrue(eventually { !vm.state.value.canFollowUp("s1") })
                receipt.complete(Unit)
                assertTrue(eventually { vm.state.value.updatingQueues.isEmpty() })
                if (change == "completed") {
                    assertEquals(1, submitted)
                    assertNull(vm.drafts.value["s1"])
                } else {
                    assertEquals(0, submitted, change)
                    assertEquals(draft, vm.drafts.value["s1"], change)
                }
            }

            beginUpload()
            desktop.emit(RemoteEventName.SessionResync, buildJsonObject {})
            assertTrue(eventually { vm.state.value.transcript("s1").stale })
            receipt.complete(Unit)
            assertTrue(eventually { vm.state.value.updatingQueues.isEmpty() })
            assertFalse(vm.state.value.canFollowUp("s1"))
            assertEquals(draft, vm.drafts.value["s1"])
            assertEquals(1, submitted)
        }

    @Test
    fun tappingSendAgainWhileThePromptIsOnItsWaySendsItOnce() =
        runTest(dispatcher) {
            val (desktop, vm) = paired()
            vm.setDraft("s1", PromptDraft("写周报"))
            vm.send("s1", PromptDraft("写周报"))
            vm.send("s1", PromptDraft("写周报"))
            vm.send("s1", PromptDraft("写周报"))
            assertNull(vm.drafts.value["s1"], "the composer clears at once")
            assertTrue(eventually { desktop.requests.any { it.method == RemoteRequestMethod.SessionPrompt } })
            assertTrue(eventually { true })
            assertEquals(1, desktop.requests.count { it.method == RemoteRequestMethod.SessionPrompt })

            vm.send("s1", PromptDraft("再来一条"))
            assertTrue(eventually { desktop.requests.count { it.method == RemoteRequestMethod.SessionPrompt } == 2 }, "once it went out, the next prompt can go")
        }

    @Test
    fun choosesALibraryExpertThenSendsOnlyAfterCheckingTheBinding() =
        runTest(dispatcher) {
            val (desktop, vm) = paired()
            assertNull(vm.sessionAgents())
            assertFalse(desktop.requests.any { it.method == RemoteRequestMethod.SessionAgents })
            val fallback = desktop.handler
            var library = true
            var available = true
            var correct = true
            desktop.handler = { request ->
                when (request.method) {
                    RemoteRequestMethod.SessionAgents -> respond(request.requestId, buildJsonObject {
                        putJsonArray("agents") {
                            add(buildJsonObject {
                                put("id", "writer")
                                put("name", "Writer")
                                if (library) put("libraryHandle", "editor")
                            })
                        }
                    })
                    RemoteRequestMethod.SessionAgentCreate -> {
                        val fields = request.payload as JsonObject
                        assertEquals("writer", fields["agentProfileId"]?.jsonPrimitive?.content)
                        if (!available) fail(request.requestId, RemoteErrorCode.NotFound, "removed")
                        else respond(request.requestId, buildJsonObject {
                            put("agentProfileId", if (correct) "writer" else "other")
                            put("session", summary("expert-chat") {})
                        })
                    }
                    else -> fallback(this, request)
                }
            }
            desktop.emit(RemoteEventName.DeviceStatus, buildJsonObject { put("deviceName", "Desk"); put("sessionAgents", true) })
            assertTrue(eventually { vm.state.value.link.desktop?.sessionAgents == true })
            library = false
            assertNull(vm.sessionAgents())
            library = true
            val agent = assertNotNull(vm.sessionAgents()).single()
            val start = NewSessionStart(PromptDraft("Review docs"), ProjectScope.Project("/code/astravia"), ModelChoice(), agent = agent)
            for (reason in listOf("removed", "wrong receipt")) {
                available = reason != "removed"
                correct = false
                var restored = false
                val local = assertNotNull(vm.startSession(start) { restored = true })
                assertTrue(eventually { restored })
                assertEquals(start.draft, vm.drafts.value[WorkViewModel.NEW_SESSION_DRAFT])
                assertEquals(start, vm.takeFailedStart())
                assertEquals(local, vm.state.value.resolve(local))
                assertEquals(MirrorError.AgentUnavailable, vm.state.value.lastError)
            }
            assertFalse(desktop.requests.any { it.method == RemoteRequestMethod.SessionCreate || it.method == RemoteRequestMethod.SessionPrompt })
            correct = true
            val local = assertNotNull(vm.startSession(start) {})
            assertTrue(vm.state.value.isStarting(local))
            assertTrue(eventually { vm.state.value.resolve(local) == "expert-chat" && !vm.state.value.isStarting(local) })
            val create = desktop.requests.last { it.method == RemoteRequestMethod.SessionAgentCreate }
            assertEquals(buildJsonObject { put("projectCwd", "/code/astravia"); put("agentProfileId", "writer") }, create.payload)
            assertEquals("expert-chat", desktop.requests.single { it.method == RemoteRequestMethod.SessionPrompt }.sessionId)
        }

    @Test
    fun aChatStartedOnALocalIdClearsItsOwnDraftWhenSending() =
        runTest(dispatcher) {
            val (desktop, vm) = paired()
            val localId = vm.startSession(NewSessionStart(PromptDraft("开个头"), ProjectScope.Conversations(), ModelChoice(null, null))) {}
            assertTrue(localId != null)
            assertTrue(eventually { vm.state.value.resolve(localId!!) != localId && !vm.state.value.isStarting(localId) })

            vm.setDraft(localId!!, PromptDraft("接着说"))
            vm.send(localId, PromptDraft("接着说"))
            assertNull(vm.drafts.value[localId], "the draft kept under the chat's own id is the one cleared")
            assertTrue(eventually { desktop.requests.count { it.method == RemoteRequestMethod.SessionPrompt } == 2 })
            assertEquals(vm.state.value.resolve(localId), desktop.requests.last { it.method == RemoteRequestMethod.SessionPrompt }.sessionId)
        }

    @Test
    fun anImmediatelyRejectedShareDoesNotOpenAnAlreadyFailedChat() =
        runTest(dispatcher) {
            val desktop = FakeDesktop(backgroundScope)
            val mirror = DesktopMirror(
                MirrorPlatform(MapSettings(), SettingsSecretStore(MapSettings()), MemorySessionCache(), desktop.createTransport, "Pixel", { testScheduler.currentTime }),
                backgroundScope + UnconfinedTestDispatcher(testScheduler),
            ).also { it.start() }
            assertTrue(mirror.pairWithCode(desktop.invite()))
            assertTrue(eventually { mirror.state.value.online })
            val vm = WorkViewModel(mirror)
            val file = PromptAttachment(AttachmentKind.File, "report.pdf", "application/pdf", ByteArray(RemoteApi.MAX_UPLOAD_BYTES + 1))
            assertTrue(vm.importShare(IncomingShare("Read", listOf(file)), desktop.identityKey))
            val key = WorkViewModel.NEW_SESSION_DRAFT
            val draft = requireNotNull(vm.drafts.value[key])
            val start = NewSessionStart(draft, ProjectScope.Conversations(), ModelChoice())
            assertNull(vm.startSession(start) {})
            assertEquals(MirrorError.DesktopUpdateRequired, vm.state.value.lastError)
            assertEquals(draft, vm.drafts.value[key])
            assertTrue(desktop.requests.none { it.method == RemoteRequestMethod.SessionCreate })
        }

    @Test
    fun aFailedStartRestoresBeforeShareImportAndOverflowLeavesTheWholeDraftIntact() =
        runTest(dispatcher) {
            val (desktop, vm) = paired()
            val fallback = desktop.handler
            desktop.handler = { request ->
                if (request.method == RemoteRequestMethod.SessionCreate) fail(request.requestId, RemoteErrorCode.Busy, "busy")
                else fallback(this, request)
            }
            val key = WorkViewModel.NEW_SESSION_DRAFT
            val original = PromptDraft("Review", List(PromptDraft.MAX_ATTACHMENTS) {
                PromptAttachment(AttachmentKind.File, "file-$it.txt", "text/plain", byteArrayOf(1))
            })
            val start = NewSessionStart(original, ProjectScope.Project("/code/astravia"), ModelChoice("zai/glm-5", "max"))
            var failed = false
            vm.setDraft(key, original)
            assertNotNull(vm.startSession(start) { failed = true })
            assertTrue(eventually { failed })
            val file = PromptAttachment(AttachmentKind.File, "latest.txt", "text/plain", byteArrayOf(2))
            val share = IncomingShare("Also this", listOf(file))
            assertFalse(vm.importShare(share, desktop.identityKey))
            assertEquals(original, vm.drafts.value[key])
            vm.setDraft(key, original.removing(original.attachments.first().id))
            assertTrue(vm.importShare(share, desktop.identityKey))
            val expected = PromptDraft("Review\nAlso this", original.attachments.drop(1) + file)
            assertEquals(expected, vm.drafts.value[key])
            assertEquals(start.copy(draft = expected), vm.takeFailedStart())
            assertNull(vm.takeFailedStart())
        }

    @Test
    fun aLateStartFailureDoesNotReplaceNewEditsOrAReceivedShare() =
        runTest(dispatcher) {
            val (desktop, vm) = paired()
            val fallback = desktop.handler
            val resume = CompletableDeferred<Unit>()
            desktop.handler = { request ->
                if (request.method == RemoteRequestMethod.SessionCreate) {
                    resume.await()
                    fail(request.requestId, RemoteErrorCode.Busy, "busy")
                } else fallback(this, request)
            }
            val key = WorkViewModel.NEW_SESSION_DRAFT
            val start = NewSessionStart(PromptDraft("Original"), ProjectScope.Conversations(), ModelChoice())
            var failed = false
            assertNotNull(vm.startSession(start) { failed = true })
            assertTrue(eventually { desktop.requests.any { it.method == RemoteRequestMethod.SessionCreate } })
            vm.setDraft(key, PromptDraft("New text"))
            val file = PromptAttachment(AttachmentKind.File, "new.md", "text/markdown", byteArrayOf(3))
            assertTrue(vm.importShare(IncomingShare("Shared", listOf(file)), desktop.identityKey))
            resume.complete(Unit)
            assertTrue(eventually { failed })
            assertEquals(PromptDraft("New text\nShared", listOf(file)), vm.drafts.value[key])
            assertNull(vm.takeFailedStart())
        }

    @Test
    fun aStartThatFailsIsKeptOnceForNewSessionToPutBack() =
        runTest(dispatcher) {
            val desktop = FakeDesktop(backgroundScope)
            desktop.reachable = false
            val mirror =
                DesktopMirror(
                    MirrorPlatform(MapSettings(), SettingsSecretStore(MapSettings()), MemorySessionCache(), desktop.createTransport, "Pixel", { testScheduler.currentTime }),
                    backgroundScope,
                ).also { it.start() }
            val vm = WorkViewModel(mirror)
            vm.setDraft(WorkViewModel.NEW_SESSION_DRAFT, PromptDraft("你好"))
            val start = NewSessionStart(PromptDraft("你好"), ProjectScope.Project("/code/astravia"), ModelChoice("zai/glm-5", "max"))
            var failed = false

            val localId = vm.startSession(start) { failed = true }
            assertTrue(localId != null)
            assertNull(vm.drafts.value[WorkViewModel.NEW_SESSION_DRAFT], "New Session's composer clears once the chat opens")
            assertTrue(eventually { failed })
            assertEquals(start, vm.takeFailedStart())
            assertNull(vm.takeFailedStart(), "put back once, not every time New Session opens")
            assertNull(vm.startSession(start.copy(draft = PromptDraft("  "))) {})
        }

    @Test
    fun aSessionWhoseWorktreeWasDeletedIsNotOpenedAndCanBeDeleted() =
        runTest(dispatcher) {
            val desktop = FakeDesktop(backgroundScope)
            val sessions =
                mutableListOf(
                    summary("gone") { putJsonObject("worktree") { put("removed", true) } },
                    summary("branch") { putJsonObject("worktree") { put("branch", "feat/login") } },
                )
            desktop.handler = { request ->
                when (request.method) {
                    RemoteRequestMethod.SessionList -> respond(request.requestId, buildJsonObject { put("sessions", JsonArray(sessions)) })
                    RemoteRequestMethod.SessionDelete -> {
                        sessions.removeAll { it["id"]?.jsonPrimitive?.content == request.sessionId }
                        respond(request.requestId, buildJsonObject { put("deleted", true) })
                    }
                    else -> respond(request.requestId, buildJsonObject {})
                }
            }
            val mirror =
                DesktopMirror(
                    MirrorPlatform(MapSettings(), SettingsSecretStore(MapSettings()), MemorySessionCache(), desktop.createTransport, "Pixel", { testScheduler.currentTime }),
                    backgroundScope,
                ).also { it.start() }
            assertTrue(mirror.pairWithCode(desktop.invite()))
            assertTrue(eventually { mirror.state.value.sessions.size == 2 })
            val vm = WorkViewModel(mirror)

            assertTrue(vm.state.value.worktreeRemoved("gone"), "the chat is replaced by why it cannot open")
            assertFalse(vm.state.value.worktreeRemoved("branch"), "a worktree that still exists opens as any session")

            vm.delete("gone")
            assertTrue(eventually { vm.state.value.sessions.map { it.id } == listOf("branch") })
            assertTrue(desktop.requests.any { it.method == RemoteRequestMethod.SessionDelete && it.sessionId == "gone" })        }

    private fun summary(id: String, extra: JsonObjectBuilder.() -> Unit): JsonObject =
        buildJsonObject {
            put("id", id)
            put("projectCwd", "/code/astravia")
            put("title", id)
            put("updatedAt", 1)
            put("status", "idle")
            extra()
        }

    @Test
    fun unpairingKeepsTheSessionsAndTheDrafts() =
        runTest(dispatcher) {
            val (_, vm) = paired()
            vm.setDraft("s1", PromptDraft("写到一半"))
            vm.setPreferences { it.copy(haptics = false) }
            assertEquals(false, vm.state.value.preferences.haptics)

            vm.unpair()
            assertEquals(PromptDraft("写到一半"), vm.drafts.value["s1"], "nothing typed is lost")
            assertTrue(!vm.state.value.paired && vm.state.value.sessions.isNotEmpty())
        }
}

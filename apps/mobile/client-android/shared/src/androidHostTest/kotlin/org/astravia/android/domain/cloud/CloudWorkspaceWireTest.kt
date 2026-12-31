package org.astravia.android.domain.cloud

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.util.concurrent.LinkedBlockingQueue
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.JsonPrimitive

class CloudWorkspaceWireTest {
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    private val base = "http://127.0.0.1:${server.address.port}"
    private val workspace = """{"id":"cws_a","name":"Reports","instructions":"Brief","revision":1,"created_at":1,"updated_at":1}"""
    private val chat = """{"id":"chat","workspace_id":"cws_a"}"""
    private val requests = LinkedBlockingQueue<Pair<String, String>>()
    private val replies = LinkedBlockingQueue<String>()
    private val bundles = LinkedBlockingQueue<ByteArray>()
    private fun reply(data: String) { replies.add("""{"code":0,"data":$data}""") }
    private fun body(route: String): Map<String, String> {
        val (actual, raw) = requests.remove()
        assertEquals(route, actual)
        return Json.parseToJsonElement(raw).jsonObject.mapValues { (it.value as? JsonPrimitive)?.content.orEmpty() }
    }
    private val client = CloudApiClient()
    @Volatile private var scheduleAuthorized = true

    @BeforeTest
    fun start() {
        server.createContext("/") { exchange ->
            requests.add("${exchange.requestMethod} ${exchange.requestURI.path}" to exchange.requestBody.reader().readText())
            if (exchange.requestURI.query != null) requests.add("query" to exchange.requestURI.rawQuery)
            if (exchange.requestURI.path.startsWith("/api/v1/cloud-schedule-push/") &&
                exchange.requestHeaders.getFirst("Authorization") != "Bearer test") scheduleAuthorized = false
            val bundle = bundles.poll()
            if (bundle != null) exchange.responseHeaders.add("Content-Type", CLOUD_GIT_BUNDLE_TYPE)
            val raw = bundle ?: replies.poll().orEmpty().encodeToByteArray()
            exchange.sendResponseHeaders(200, raw.size.toLong())
            exchange.responseBody.use { it.write(raw) }
        }
        server.start()
    }

    @AfterTest
    fun stop() { server.stop(0) }

    @Test
    fun realHttpClientScopesWorkspaceChangesAndRunsButSupportsAnOlderServer() = runBlocking {
        reply("""{"conversations":[]}""")
        assertNull(client.listConversations(base, "test").workspaces)
        assertEquals("GET /api/v1/cloud-chats", requests.remove().first)
        assertEquals(setOf("include_workspaces=1", "limit=50", "offset=0"), requests.remove().second.split('&').toSet())
        reply(workspace)
        val saved = client.saveWorkspace(base, "test", CloudWorkspaceChange.Save(null, " Reports ", " Brief "))
        assertEquals(mapOf("name" to "Reports", "instructions" to "Brief"), body("POST /api/v1/cloud-workspaces"))
        reply("""{"conversations":[$chat],"workspaces":[$workspace]}""")
        val page = client.listConversations(base, "test", workspaceId = saved.id, offset = 50)
        assertEquals(listOf(saved), page.workspaces)
        assertEquals(saved.id, page.conversations.single().workspaceId)
        assertEquals("GET /api/v1/cloud-chats", requests.remove().first)
        assertEquals(setOf("include_workspaces=1", "limit=50", "offset=50", "workspace_id=cws_a"), requests.remove().second.split('&').toSet())
        reply(chat)
        val created = client.createConversation(base, "test", "model", workspaceId = saved.id)
        assertEquals(saved.id, body("POST /api/v1/cloud-chats")["workspace_id"])
        replies.add("event: done\ndata: {\"finish_reason\":\"stop\"}\n\n")
        val events = mutableListOf<CloudAgentEvent>()
        client.streamCloudAgentRun(
            base, "test", created.id, "model", CloudAgentMode.Agent,
            listOf(CloudMessage("input", role = "user", content = "Question")), "Local prompt",
            CloudReasoningEffort.Auto, false, CloudMediaOptions(), "input", "answer", saved.id, events::add,
        )
        assertEquals(CloudAgentEvent.Done("stop"), events.single())
        val run = body("POST /api/v1/cloud-agent/runs")
        assertEquals(saved.id, run["workspace_id"])
        assertEquals(created.id, run["conversation_id"])
        assertEquals("Local prompt", run["system_prompt"])
        reply("""{"id":"chat"}""")
        val moved = client.moveConversation(base, "test", CloudWorkspaceChange.Move(created, ""))
        assertEquals("", moved.workspaceId)
        assertEquals(mapOf("previous_workspace_id" to saved.id, "workspace_id" to ""), body("PATCH /api/v1/cloud-chats/chat"))
        reply(workspace.replace("Brief", "Short").replace("\"revision\":1", "\"revision\":2"))
        val edited = client.saveWorkspace(base, "test", CloudWorkspaceChange.Save(saved, instructions = "Short"))
        assertEquals("1", body("PATCH /api/v1/cloud-workspaces/cws_a")["revision"])
        reply("""{"deleted":true}""")
        assertTrue(client.deleteWorkspace(base, "test", edited))
        assertEquals("DELETE /api/v1/cloud-workspaces/cws_a", requests.remove().first)
        assertEquals("revision=2", requests.remove().second)
        reply("""{"conversations":[],"workspaces":[{"id":"missing-revision"}]}""")
        assertFailsWith<IllegalArgumentException> { client.listConversations(base, "test") }
        Unit
    }

    @Test
    fun schedulePushUsesItsOwnAuthenticatedRouteAndDoesNotSendDesktopProviderFields() = runBlocking {
        val route = "sp_" + "a".repeat(32)
        val path = "/api/v1/cloud-schedule-push/$route/android"
        reply("""{"conversations":[],"workspaces":[],"workspace_schedule_push":true}""")
        val page = client.listConversations(base, "test")
        assertTrue(page.workspaceSchedulePush)
        assertFalse(page.workspaceSchedules)
        requests.remove()
        requests.remove()
        reply("""{"registered":false,"delivery_enabled":true}""")
        assertEquals(CloudSchedulePushStatus(false, true), client.schedulePushStatus(base, "test", route))
        assertEquals("GET $path", requests.remove().first)
        reply("""{"registered":true,"delivery_enabled":true}""")
        assertTrue(client.registerSchedulePush(base, "test", route, "local-fake", "zh").registered)
        assertEquals(mapOf("token" to "local-fake", "language" to "zh"), body("PUT $path"))
        reply("""{"registered":false,"delivery_enabled":false}""")
        assertEquals(CloudSchedulePushStatus(false, false), client.removeSchedulePush(base, "test", route))
        assertEquals("DELETE $path" to "", requests.remove())
        assertTrue(scheduleAuthorized)
        reply("""{"registered":true}""")
        assertFailsWith<IllegalArgumentException> { client.schedulePushStatus(base, "test", route) }
        requests.remove()
        assertFailsWith<IllegalArgumentException> { client.registerSchedulePush(base, "test", route, "local-fake", "de") }
        assertFailsWith<IllegalArgumentException> { client.removeSchedulePush(base, "test", "pr_" + "a".repeat(32)) }
        assertTrue(requests.isEmpty())
    }

    @Test
    fun refreshingUnreadRequiresOnlyTheReminderRouteAndTheCompleteCounters() = runBlocking {
        val route = "GET /api/v1/cloud-schedule-reminders"
        reply("""{"workspace_schedules":true,"schedule_enabled":false,"schedule_unread":{"cws_a":2}}""")
        assertEquals(CloudScheduleReminders(true, false, mapOf("cws_a" to 2)), client.scheduleReminders(base, "test"))
        assertEquals(route, requests.remove().first)
        reply("""{"workspace_schedules":false,"schedule_enabled":false,"schedule_unread":{}}""")
        assertFalse(client.scheduleReminders(base, "test").workspaceSchedules)
        assertEquals(route, requests.remove().first)
        reply("""{"workspace_schedules":true,"schedule_enabled":true}""")
        assertFailsWith<IllegalArgumentException> { client.scheduleReminders(base, "test") }
        assertEquals(route, requests.remove().first)
        assertTrue(requests.isEmpty())
    }

    @Test
    fun schedulesUseExactFileVersionsAndOnlyMarkAnExplicitRunAsRead() = runBlocking {
        suspend fun page(flags: String): CloudConversationPage {
            reply("""{"conversations":[],"workspaces":[$workspace],$flags}""")
            val result = client.listConversations(base, "test")
            assertEquals("GET /api/v1/cloud-chats", requests.remove().first)
            requests.remove()
            return result
        }
        assertFalse(page(""""workspace_files":true""").workspaceSchedules)
        assertFalse(page(""""workspace_schedules":true""").workspaceSchedules)
        val disabled = page(""""workspace_files":true,"workspace_schedules":true,"schedule_enabled":false,"schedule_unread":{"cws_a":1}""")
        assertTrue(disabled.workspaceSchedules)
        assertFalse(disabled.scheduleEnabled)
        assertFalse(disabled.workspaceRun)
        assertEquals(mapOf("cws_a" to 1), disabled.scheduleUnread)
        assertTrue(page(""""workspace_files":true,"workspace_schedules":true,"schedule_enabled":true,"schedule_unread":{}""").scheduleEnabled)

        val route = "/api/v1/cloud-workspaces/cws_a/schedules"
        val time = System.currentTimeMillis() + 3_600_000
        fun row(revision: Int, state: String, next: Long = time) = """{
            "id":"task","workspace_id":"cws_a","name":"Daily","file_id":"script","file_revision":2,"path":"src/任务.ts",
            "stdin":"  早安  ","files":[{"id":"input","path":"a+b.txt","revision":6}],"cycle":"daily","state":"$state",
            "next_at":$next,"started_at":0,"revision":$revision,"created_at":1,"unread":0}"""
        reply(row(1, "active"))
        val created = client.createSchedule(base, "test", "cws_a", " Daily ", "script", 2, "  早安  ",
            listOf(CloudRunInput("input", 6)), "daily", time)
        val (post, raw) = requests.remove()
        assertEquals("POST $route", post)
        assertEquals(Json.parseToJsonElement("""{"name":"Daily","file_id":"script","file_revision":2,
            "stdin":"  早安  ","files":[{"id":"input","revision":6}],"cycle":"daily","next_at":$time}"""),
            Json.parseToJsonElement(raw))
        reply("""{"items":[${row(1, "active")}]}""")
        assertEquals(created, client.listSchedules(base, "test", "cws_a").single())
        assertEquals("GET $route", requests.remove().first)
        reply(row(2, "paused"))
        val paused = client.updateSchedule(base, "test", "cws_a", created.id, created.revision)
        assertEquals(mapOf("state" to "paused", "revision" to "1"), body("PATCH $route/task"))
        reply(row(3, "active", time + 3000))
        val resumed = client.updateSchedule(base, "test", "cws_a", created.id, paused.revision, time + 3000)
        assertEquals(mapOf("state" to "active", "revision" to "2", "next_at" to (time + 3000).toString()), body("PATCH $route/task"))
        val run = """{"id":"r","schedule_id":"task","workspace_id":"cws_a","status":"busy","stdout":"partial",
            "stderr":"error","truncated":true,"duration_ms":13,"due_at":123,"started_at":124,"unread":true}"""
        reply("""{"items":[$run]}""")
        val record = client.listScheduleRuns(base, "test", "cws_a", "task").single()
        assertTrue(record.unread && record.truncated)
        assertEquals("busy", record.status)
        assertEquals("GET $route/task/runs", requests.remove().first)
        assertTrue(requests.isEmpty())
        reply("""{"read":true}""")
        assertTrue(client.markScheduleRead(base, "test", "cws_a", "task", record.id))
        assertEquals(emptyMap(), body("POST $route/task/runs/r/read"))
        reply("""{"deleted":true}""")
        assertTrue(client.deleteSchedule(base, "test", "cws_a", "task", resumed.revision))
        assertEquals("DELETE $route/task", requests.remove().first)
        assertEquals("revision=3", requests.remove().second)

        for (invalid in listOf(run.replace("busy", "unknown"), run.replace("task", "other"), run.replace("cws_a", "cws_b"))) {
            reply("""{"items":[$invalid]}""")
            assertFailsWith<IllegalArgumentException> { client.listScheduleRuns(base, "test", "cws_a", "task") }
            requests.remove()
        }
        assertFailsWith<IllegalArgumentException> {
            client.createSchedule(base, "test", "cws_a", "Daily", "script", 2, "", listOf(CloudRunInput("script", 1)), "daily", time)
        }
        assertFailsWith<IllegalArgumentException> { client.updateSchedule(base, "test", "cws_a", "task", 1, 1) }
        assertTrue(requests.isEmpty())
    }

    @Test
    fun runsOnlyExplicitRevisionsAndRejectsMismatchedOrMalformedResults() = runBlocking {
        reply("""{"conversations":[],"workspaces":[$workspace],"workspace_run":true}""")
        assertFalse(client.listConversations(base, "test").workspaceRun)
        requests.clear()
        reply("""{"conversations":[],"workspaces":[$workspace],"workspace_run":true,"workspace_files":true}""")
        val page = client.listConversations(base, "test")
        assertTrue(page.workspaceRun)
        assertFalse(page.workspaceGit)
        val space = page.workspaces!!.single().id
        requests.clear()
        val data = """{"file_id":"main","revision":2,"status":"runtime_error","stdout":"hi\u0000\n","stderr":"error","truncated":true,"duration_ms":187}"""
        reply(data)
        val result = client.runWorkspaceScript(base, "test", space, "main", 2, "猫\n", listOf(CloudRunInput("file", 7)))
        val (route, request) = requests.remove()
        assertEquals("POST /api/v1/cloud-workspaces/cws_a/files/main/run", route)
        assertEquals(Json.parseToJsonElement("""{"revision":2,"stdin":"猫\n","files":[{"id":"file","revision":7}]}"""),
            Json.parseToJsonElement(request))
        assertEquals(CloudRunResult("main", 2, "runtime_error", "hi\u0000\n", "error", true, 187L), result)
        for (invalid in listOf(
            data.replace("main", "another"), data.replace("\"revision\":2", "\"revision\":3"),
            data.replace("runtime_error", "unknown"), data.replace("187", "-1"), data.replace("\"truncated\":true,", ""),
        )) {
            reply(invalid)
            assertFailsWith<IllegalArgumentException> { client.runWorkspaceScript(base, "test", space, "main", 2) }
            assertEquals(route, requests.remove().first)
        }
        val ref = CloudRunInput("input", 5)
        for (files in listOf(listOf(ref, ref), listOf(CloudRunInput("main", 2)), List(5) { CloudRunInput("ref$it", 1) })) {
            assertFailsWith<IllegalArgumentException> { client.runWorkspaceScript(base, "test", space, "main", 2, files = files) }
        }
        assertFailsWith<IllegalArgumentException> { client.runWorkspaceScript(base, "test", space, "main", 2, "\u0000") }
        assertTrue(requests.isEmpty())
    }

    @Test
    fun gitRequiresBothFlagsAndKeepsTheExactReviewedPathsVersionsAndBundleBytes() = runBlocking {
        val api = "/api/v1/cloud-workspaces/cws_a/git"
        val path = "项目/C++ #1 & more.md"
        val snapshot = "current+tree/1="
        val oid = "ab".repeat(20)
        val entry = """{"oid":"$oid","parent":"","sequence":1,"message":"Initial","created_at":1735689600123,"changed":1}"""
        val row = """{"path":"$path","status":"added"}"""
        fun received(route: String) = assertEquals(route, requests.remove().first)
        fun query() = requests.remove().second.split('&').map { URLDecoder.decode(it, "UTF-8") }.toSet()
        reply("""{"conversations":[],"workspaces":[$workspace],"workspace_git":true}""")
        assertFalse(client.listConversations(base, "test").workspaceGit)
        received("GET /api/v1/cloud-chats")
        query()
        reply("""{"conversations":[],"workspaces":[$workspace],"workspace_git":true,"workspace_files":true}""")
        val page = client.listConversations(base, "test")
        assertTrue(page.workspaceGit)
        received("GET /api/v1/cloud-chats")
        query()
        val space = page.workspaces!!.single()
        reply("""{"head":"","snapshot":"$snapshot","changes":[$row],"excluded_assets":3,"history":[]}""")
        val review = client.workspaceGit(base, "test", space.id)
        received("GET $api")
        assertEquals(3, review.excludedAssets)
        val current = review.changes.single()
        reply("""{"path":"$path","status":"added","after":""}""")
        val empty = client.workspaceGitChange(base, "test", space.id, current.path, snapshot = review.snapshot)
        received("GET $api/change")
        assertEquals(setOf("path=$path", "snapshot=$snapshot"), query())
        assertNull(empty.before)
        assertEquals("", empty.after)
        reply(entry)
        val saved = client.commitWorkspaceGit(base, "test", space.id, review.snapshot, " Initial ")
        assertEquals(mapOf("message" to "Initial", "snapshot" to snapshot), body("POST $api/commits"))
        reply("""{"head":"$oid","snapshot":"next","changes":[],"excluded_assets":3,"history":[$entry]}""")
        val updated = client.workspaceGit(base, "test", space.id)
        received("GET $api")
        assertEquals(saved, updated.history.single())
        reply("""{"commit":$entry,"changes":[$row]}""")
        val previous = client.workspaceGitCommit(base, "test", space.id, updated.head)
        received("GET $api/commits/$oid")
        assertEquals(current, previous.changes.single())
        reply("""{"path":"$path","status":"added","after":""}""")
        assertEquals(empty, client.workspaceGitChange(base, "test", space.id, path, oid = saved.oid))
        received("GET $api/change")
        assertEquals(setOf("path=$path", "oid=$oid"), query())
        val blocked = """{"head":"$oid","snapshot":"","changes":[],"excluded_assets":3,"history":[$entry]"""
        reply("""$blocked,"blocked_reason":"invalid_path","blocked_path":".git/config"}""")
        val invalid = client.workspaceGit(base, "test", space.id)
        received("GET $api")
        assertEquals(".git/config", invalid.blockedPath)
        assertEquals(saved, invalid.history.single())
        reply("""$blocked,"blocked_reason":"too_large"}""")
        val large = client.workspaceGit(base, "test", space.id)
        received("GET $api")
        assertEquals("too_large", large.blockedReason)
        assertEquals(updated.head, large.head)
        reply("$blocked}")
        assertFailsWith<IllegalArgumentException> { client.workspaceGit(base, "test", space.id) }
        received("GET $api")
        // The transport must preserve arbitrary binary data beyond the checked bundle references.
        val bytes = "# v2 git bundle\n$oid refs/heads/main\n$oid HEAD\n\nPACK".encodeToByteArray() + ByteArray(256) { it.toByte() }
        bundles.add(bytes)
        assertContentEquals(bytes, client.workspaceGitBundle(base, "test", space.id, updated.head))
        received("GET $api/bundle")
        assertEquals(setOf("head=$oid"), query())
        bundles.add(bytes)
        assertFailsWith<IllegalArgumentException> { client.workspaceGitBundle(base, "test", space.id, "c".repeat(40)) }
        received("GET $api/bundle")
        query()
        reply("""{"deleted":true}""")
        assertTrue(client.deleteWorkspace(base, "test", space, deleteFiles = true, deleteGit = true))
        received("DELETE /api/v1/cloud-workspaces/cws_a")
        assertEquals(setOf("delete_git=true", "delete_files=true", "revision=1"), query())
        reply("""{"path":"$path","status":"modified","after":"x"}""")
        assertFailsWith<IllegalArgumentException> { client.workspaceGitChange(base, "test", space.id, path, oid = saved.oid) }
        assertFailsWith<IllegalArgumentException> { client.workspaceGitChange(base, "test", space.id, path, snapshot, saved.oid) }
        assertFailsWith<IllegalArgumentException> { client.commitWorkspaceGit(base, "test", space.id, snapshot, "a\nb") }
        Unit
    }

    @Test
    fun roundTripsTextAndLinkedAssetsAndConfirmsDeletionOnlyForFileAwareWorkspaces() = runBlocking {
        reply("""{"conversations":[],"workspaces":[$workspace],"workspace_files":true}""")
        val page = client.listConversations(base, "test")
        assertTrue(page.workspaceFiles)
        val saved = page.workspaces!!.single()
        assertEquals("GET /api/v1/cloud-chats", requests.remove().first)
        requests.remove()
        val files = "/api/v1/cloud-workspaces/cws_a/files"
        val text = """{"id":"f","workspace_id":"cws_a","path":"docs/a.xyz","kind":"text","size_bytes":4,"revision":1,"created_at":1,"updated_at":1,"mime_type":"text/plain"}"""
        reply(text)
        val note = client.saveWorkspaceFile(base, "test", saved.id, CloudFileSave("docs/a.xyz", content = "猫\n"))
        assertEquals(mapOf("path" to note.path, "content" to "猫\n"), body("POST $files"))
        reply("""{"files":[$text]}""")
        assertEquals(listOf(note), client.listWorkspaceFiles(base, "test", saved.id))
        assertEquals("GET $files", requests.remove().first)
        reply("""{"file":$text,"content":"猫\n"}""")
        assertEquals("猫\n", client.readWorkspaceFile(base, "test", saved.id, note.id).content)
        assertEquals("GET $files/f", requests.remove().first)
        val changed = text.replace("docs/a.xyz", "b").replace("\"revision\":1", "\"revision\":2").replace("bytes\":4", "bytes\":0")
        reply(changed)
        val updated = client.saveWorkspaceFile(base, "test", saved.id, CloudFileSave("b", content = "", original = note))
        assertEquals(mapOf("path" to "b", "content" to "", "revision" to "1"), body("PATCH $files/f"))
        reply("""{"deleted":true}""")
        assertTrue(client.deleteWorkspaceFile(base, "test", updated))
        assertEquals("DELETE $files/f", requests.remove().first)
        assertEquals("revision=2", requests.remove().second)
        val asset = text.replace("\"kind\":\"text\"", "\"kind\":\"asset\",\"asset_id\":\"casset_a\"")
        reply(asset)
        val link = client.saveWorkspaceFile(base, "test", saved.id, CloudFileSave(note.path, assetId = "casset_a"))
        assertEquals(mapOf("path" to note.path, "asset_id" to "casset_a"), body("POST $files"))
        val attachment = """{"asset_id":"casset_a","asset_url":"https://example.test/a","name":"a","kind":"file","mime_type":"text/plain","size_bytes":4,"text_content":"text"}"""
        reply("""{"file":$asset,"attachment":$attachment}""")
        assertEquals("text", client.readWorkspaceFile(base, "test", saved.id, link.id).attachment?.textContent)
        assertEquals("GET $files/f", requests.remove().first)
        reply(asset.replace("docs/a.xyz", "other").replace("\"revision\":1", "\"revision\":2"))
        client.saveWorkspaceFile(base, "test", saved.id, CloudFileSave("other", original = link))
        assertEquals(mapOf("path" to "other", "revision" to "1"), body("PATCH $files/f"))
        reply("""{"deleted":true}""")
        assertTrue(client.deleteWorkspace(base, "test", saved, deleteFiles = true))
        assertEquals("DELETE /api/v1/cloud-workspaces/cws_a", requests.remove().first)
        assertEquals(setOf("delete_files=true", "revision=1"), requests.remove().second.split('&').toSet())
        reply("""{"file":$asset,"attachment":$attachment}""".replace("cws_a", "other"))
        assertFailsWith<IllegalArgumentException> { client.readWorkspaceFile(base, "test", saved.id, note.id) }
        reply("""{"file":$text}""")
        assertFailsWith<IllegalArgumentException> { client.readWorkspaceFile(base, "test", saved.id, note.id) }
        Unit
    }
}

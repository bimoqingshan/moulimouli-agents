package org.astravia.android.domain.cloud

import com.russhwolf.settings.MapSettings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.astravia.android.domain.remote.pairing.SettingsSecretStore

@OptIn(ExperimentalCoroutinesApi::class)
class CloudWorkspaceRunTest {
    private val a = CloudWorkspace("cws_a", "A", "", 1, 1, 1)
    private val b = CloudWorkspace("cws_b", "B", "", 1, 1, 1)
    private val script = CloudWorkspaceFile("script", a.id, "project/test.TS", "text", 10, 3, 1, 1, "text/plain")
    private val input = script.copy(id = "note", path = "examples/notes.txt", revision = 7)

    @Test
    fun runsOnlyReviewedTextAndCancelsActiveRequestsWhenLeavingTheWorkspaceOrAccount() = runTest {
        val fake = FakeCloudApi().apply { spaces = mutableListOf(a, b); workspaceFiles = true }
        var attempts = 0
        var cancelled = 0
        val api = object : CloudApi by fake {
            override suspend fun runWorkspaceScript(
                serverUrl: String, accessToken: String, workspaceId: String, fileId: String, revision: Int,
                stdin: String, files: List<CloudRunInput>,
            ): CloudRunResult {
                attempts++
                assertEquals(a.id, workspaceId)
                assertEquals(script.id, fileId)
                assertEquals(3, revision)
                assertEquals(listOf(CloudRunInput(input.id, 7)), files)
                if (stdin == "unauthorized") throw CloudApiException(401, 40100, "Unauthorized")
                if (stdin == "wait") {
                    try { awaitCancellation() } finally { cancelled++ }
                }
                return CloudRunResult(fileId, revision, "ok", stdin, "", false, 1)
            }
        }
        val store = CloudChatStore(SettingsSecretStore(MapSettings()), MapSettings(), api, this)
        store.login("user", "test")
        runCurrent()
        store.selectWorkspace(a.id)
        runCurrent()
        assertNull(store.openWorkspaceFiles(a.id)!!.runner)
        fake.workspaceRun = true
        store.refreshConversations()
        runCurrent()
        val runner = store.openWorkspaceFiles(a.id)!!.runner!!
        assertFailsWith<IllegalArgumentException> { runner.run(input, "", emptyList()) }
        assertFailsWith<IllegalArgumentException> { runner.run(script, "", listOf(input.copy(kind = "asset"))) }
        assertFailsWith<IllegalArgumentException> { runner.run(script, "", listOf(input.copy(workspaceId = b.id))) }
        assertEquals("test", runner.run(script, "test", listOf(input)).stdout)
        assertFailsWith<CloudApiException> { runner.run(script, "unauthorized", listOf(input)) }
        assertEquals(2, attempts)
        assertEquals(0, fake.refreshCalls)
        val pending = async { runner.run(script, "wait", listOf(input)) }
        runCurrent()
        store.selectWorkspace(b.id)
        runCurrent()
        assertTrue(pending.isCancelled)
        assertEquals(1, cancelled)
        assertFailsWith<CancellationException> { runner.run(script, "late", listOf(input)) }
        store.selectWorkspace(a.id)
        runCurrent()
        val next = store.openWorkspaceFiles(a.id)!!.runner!!
        val after = async { next.run(script, "wait", listOf(input)) }
        runCurrent()
        store.signOut()
        runCurrent()
        assertTrue(after.isCancelled)
        assertEquals(2, cancelled)
        assertEquals(4, attempts)
        assertTrue(fake.agentHistory.isEmpty())
    }

    @Test
    fun limitsScriptAndInputTypesAndTreatsStderrAndNulAsOutput() {
        assertTrue(script.runnable)
        assertTrue(script.copy(path = "test.jS").runnable)
        listOf("file.D.Ts", "code.jsx", "code.tsx", "file.js.md").forEach { assertFalse(script.copy(path = it).runnable) }
        assertFalse(script.copy(kind = "asset").runnable)
        val text = "🦉".repeat(4096)
        assertTrue(validWorkspaceStdin(text))
        assertFalse(validWorkspaceStdin(text + " "))
        assertFalse(validWorkspaceStdin("a\u0000b"))
        for (status in listOf("ok", "compile_error", "runtime_error", "timeout", "memory_limit")) {
            val output = CloudRunResult("file", 1, status, "a\u0000b", "error", false, 1)
            assertEquals("a\u0000b", output.stdout)
            assertFalse(validWorkspaceText(output.stdout))
        }
        assertFailsWith<IllegalArgumentException> { CloudRunResult("file", 1, "ok", "x".repeat(65536), "x", false, 0) }
    }
}

package org.astravia.android.ui.cloud

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.awaitCancellation
import org.astravia.android.app.ThemeMode
import org.astravia.android.domain.cloud.CloudApiException
import org.astravia.android.domain.cloud.CloudRunResult
import org.astravia.android.domain.cloud.CloudWorkspaceFile
import org.astravia.android.domain.cloud.CloudWorkspaceFileDetail
import org.astravia.android.domain.cloud.CloudWorkspaceRunner
import org.astravia.android.ui.theme.AstraviaTheme
import org.junit.Rule
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CloudWorkspaceRunFlowTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private var supported by mutableStateOf(true)
    private val script = CloudWorkspaceFile("main", "cws_a", "00-main.TS", "text", 18, 7, 1, 1, "text/plain")
    private val printed = CloudRunResult(script.id, 7, "ok", "Line one\n", "warning", true, 42)
    private var attempts = 0
    private var cancelled = 0
    private var waiting = false
    private var stale = false
    private var output = printed
    private var sent = ""
    private var read = emptyList<CloudWorkspaceFile>()
    private val runner = CloudWorkspaceRunner { source, stdin, inputs ->
        attempts++
        assertEquals(script, source)
        sent = stdin
        read = inputs
        if (waiting) {
            try { awaitCancellation() } finally { cancelled++ }
        }
        if (stale) throw CloudApiException(409, 40900, "Changed")
        output
    }
    private val files = FileFixture(runner = runner).apply {
        saved[script.id] = CloudWorkspaceFileDetail(script, "console.log(stdin)")
        saved["defs"] = CloudWorkspaceFileDetail(script.copy(id = "defs", path = "01-decl.d.ts"), "type A = string")
        for (n in 1..5) {
            val file = script.copy(id = "f$n", path = "docs/input$n.txt", revision = n)
            saved[file.id] = CloudWorkspaceFileDetail(file, "Content")
        }
        val asset = script.copy(id = "asset", path = "02-linked.js", kind = "asset", assetId = "casset_a")
        saved[asset.id] = CloudWorkspaceFileDetail(asset)
    }

    private fun node(tag: String) = rule.onNodeWithTag("cloud.run." + tag)
    private fun file(tag: String) = rule.onNodeWithTag("cloud.files." + tag)
    private fun tap(tag: String) { node(tag).performClick() }
    private fun input(id: String) = node("list").performScrollToNode(hasTestTag("cloud.run.input.$id")).let { node("input.$id") }
    private fun execute() { tap("start"); tap("confirm") }
    private fun render() {
        val legacy = FileFixture().also { it.saved.putAll(files.saved) }
        rule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                CloudWorkspaceFilesDialog(if (supported) files else legacy, "Space", true, {}, {})
            }
        }
        file("row.main").performClick()
    }

    @Test
    fun confirmsOnlySelectedInputVersionsThenSavesOutputWithoutReplacingTheScript() {
        supported = false
        render()
        node("open").assertDoesNotExist()
        file("back").performClick()
        rule.runOnIdle { supported = true }
        file("row.defs").performClick()
        node("open").assertDoesNotExist()
        file("back").performClick()
        file("row.main").performClick()
        tap("open")
        node("version").assertTextContains(script.path, substring = true)
        node("stdin").performTextReplacement("Read these")
        for (id in 1..4) input("f$id").performClick()
        input("f5").assertIsNotEnabled()
        tap("start")
        node("confirm.version").assertTextContains("7", substring = true)
        node("confirm.stdin").assertTextContains("Read these")
        tap("cancel")
        assertEquals(0, attempts)
        execute()
        node("status").assertTextContains("42", substring = true)
        node("truncated").assertIsDisplayed()
        node("stdout").assertTextContains("Line one", substring = true)
        node("stderr").assertTextContains("warning")
        assertEquals("Read these", sent)
        assertEquals((1..4).map { "docs/input$it.txt" }, read.map { it.path })
        assertEquals(listOf(1, 2, 3, 4), read.map { it.revision })
        tap("save")
        file("save").assertIsNotEnabled()
        file("content").performScrollTo().assertTextContains("Line one", substring = true)
        file("path").performTextReplacement("results/first.txt")
        file("save").performClick()
        rule.runOnIdle {
            assertEquals(printed.stdout, files.saved.values.single { it.file.path == "results/first.txt" }.content)
            assertEquals("console.log(stdin)", files.saved.getValue(script.id).content)
            assertEquals(1, attempts)
        }
    }

    @Test
    fun stopAndLeavingCancelPendingRunsAndRerunRequiresNewConfirmation() {
        waiting = true
        render()
        tap("open")
        execute()
        node("running").assertIsDisplayed()
        tap("stop")
        node("stopped").assertIsDisplayed()
        assertEquals(1, cancelled)
        rule.runOnIdle { waiting = false; output = printed.copy(status = "runtime_error", stdout = "no\u0000save") }
        tap("start")
        assertEquals(1, attempts)
        tap("confirm")
        node("nul").assertIsDisplayed()
        node("save").assertDoesNotExist()
        rule.runOnIdle { waiting = true }
        execute()
        tap("back")
        node("open").assertIsDisplayed()
        rule.runOnIdle { assertEquals(2, cancelled) }
    }

    @Test
    fun conflictRequiresReloadingTheSavedVersion() {
        stale = true
        render()
        tap("open")
        execute()
        node("problem").assertIsDisplayed()
        node("start").assertDoesNotExist()
        tap("refresh")
        file("row.main").assertIsDisplayed()
        assertTrue(read.isEmpty())
        assertEquals(1, attempts)
    }
}

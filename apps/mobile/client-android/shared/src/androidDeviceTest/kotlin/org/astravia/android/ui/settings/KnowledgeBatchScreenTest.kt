package org.astravia.android.ui.settings

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.astravia.android.app.ThemeMode
import org.astravia.android.domain.remote.RemoteDeviceStatus
import org.astravia.android.domain.remote.KnowledgeRecordResult
import org.astravia.android.domain.remote.RemoteKnowledgeBase
import org.astravia.android.domain.remote.RemoteKnowledgeEntry
import org.astravia.android.domain.remote.link.LinkSnapshot
import org.astravia.android.domain.remote.link.LinkStatus
import org.astravia.android.domain.remote.pairing.StoredDesktop
import org.astravia.android.domain.work.KnowledgeBatch
import org.astravia.android.domain.work.KnowledgeBatchResult
import org.astravia.android.domain.work.KnowledgeChange
import org.astravia.android.domain.work.MirrorState
import org.astravia.android.ui.theme.AstraviaTheme
import org.junit.Rule
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class KnowledgeBatchScreenTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val guide = RemoteKnowledgeEntry("guide.md", "guide.md", hasWiki = true, revision = "a".repeat(64))
    private val note = RemoteKnowledgeEntry("note.txt", "note.txt", revision = "b".repeat(64))
    private var rows = listOf(guide, note)
    private var failedLoad = false
    private val sent = mutableListOf<KnowledgeBatch>()

    private fun render(
        enabled: Boolean = true,
        readRecord: (suspend (String?) -> KnowledgeRecordResult)? = null,
    ) {
        val state = MirrorState(
            ready = true,
            paired = true,
            desktop = StoredDesktop("key", "desk", "pair"),
            link = LinkSnapshot(
                LinkStatus.Online,
                peerOnline = true,
                desktop = RemoteDeviceStatus("desk", null, emptyList(), false, 0, knowledge = true, knowledgeBatch = enabled, knowledgeRecords = enabled),
            ),
            knowledgeBases = listOf(RemoteKnowledgeBase("lib", "Library")),
        )
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                KnowledgeBaseScreen(
                    workState = state,
                    onRefresh = {},
                    onScan = { error("refresh must not start organizing") },
                    onCreateBase = {},
                    onDelete = { _, _, _ -> error("unexpected legacy delete") },
                    onListDir = { kb, path ->
                        assertEquals("lib", kb)
                        assertEquals("", path)
                        if (failedLoad) null else rows
                    },
                    onRecord = readRecord,
                    onBatch = { batch ->
                        sent += batch
                        val failed = if (batch.entries.size == 2) setOf(note.id) else emptySet()
                        val applied = batch.entries.filterNot { it.id in failed }
                        rows = when (batch.action) {
                            KnowledgeChange.DeleteWiki -> rows.map { if (it in applied) it.copy(hasWiki = false, revision = "c".repeat(64)) else it }
                            KnowledgeChange.DeleteEntries -> rows - applied.toSet()
                        }
                        KnowledgeBatchResult.Confirmed(failed)
                    },
                    onReadFile = { _, _, _ -> null },
                    onBack = {},
                )
            }
        }
        composeRule.onNodeWithText("Library").performClick()
        composeRule.onNodeWithText(guide.name).assertIsDisplayed()
    }

    private fun node(key: String) = composeRule.onNodeWithTag("knowledge.$key")
    private fun click(key: String) = node(key).performClick()

    @Test
    fun readsProcessingRecordsRetriesAndReturnsToTheSameDirectory() {
        val reads = mutableListOf<String?>()
        render { id ->
            reads.add(id)
            when {
                id == "old" && reads.size == 2 -> KnowledgeRecordResult.Failed
                id == "old" -> KnowledgeRecordResult.Record(
                    "old", 100, "new", null, false, listOf(KnowledgeRecordResult.Item(KnowledgeRecordResult.Kind.Reply, "Earlier details")),
                )
                else -> KnowledgeRecordResult.Record(
                    "new", 200, null, "old", false, listOf(KnowledgeRecordResult.Item(KnowledgeRecordResult.Kind.Tool, "convert")),
                )
            }
        }
        click("records")
        composeRule.onNodeWithText("convert").assertIsDisplayed()
        node("records.newer").assertIsNotEnabled()
        click("records.older")
        composeRule.onNodeWithText("convert").assertIsDisplayed()
        click("records.retry")
        composeRule.onNodeWithText("Earlier details").assertIsDisplayed()
        node("records.older").assertIsNotEnabled()
        click("records.newer")
        composeRule.onNodeWithText("convert").assertIsDisplayed()
        click("records.close")
        composeRule.onNodeWithText(guide.name).assertIsDisplayed()
        composeRule.runOnIdle {
            assertEquals(listOf(null, "old", "old", "new"), reads)
            assertTrue(sent.isEmpty())
        }
    }

    @Test
    fun clearsOnlyWikiThenReviewsAndRetriesFailedSources() {
        render()
        click("select")
        click("pick.note.txt")
        node("wiki").assertIsNotEnabled()
        click("pick.guide.md")
        click("wiki")
        click("cancelConfirm")
        composeRule.runOnIdle { assertTrue(sent.isEmpty()) }
        click("wiki")
        click("confirm")
        node("notice").assertIsDisplayed()
        composeRule.runOnIdle {
            assertEquals(KnowledgeChange.DeleteWiki, sent.single().action)
            assertEquals(listOf(guide), sent.single().entries)
        }
        composeRule.onNodeWithText(guide.name).assertIsDisplayed()
        click("select")
        click("all")
        node("wiki").assertIsNotEnabled()
        click("sources")
        click("confirm")
        node("notice").assertIsDisplayed()
        node("pick.note.txt").assertIsOn()
        node("pick.guide.md").assertDoesNotExist()
        click("sources")
        click("confirm")
        node("notice").assertIsDisplayed()
        composeRule.onNodeWithText(note.name).assertDoesNotExist()
        composeRule.runOnIdle {
            assertEquals(KnowledgeChange.DeleteEntries, sent.last().action)
            assertEquals(listOf(note), sent.last().entries)
            assertTrue(rows.isEmpty())
        }
    }

    @Test
    fun refreshFailureKeepsTheListAndBlocksSelectionUntilRetry() {
        render()
        composeRule.runOnIdle { failedLoad = true }
        click("refresh")
        composeRule.onNodeWithText(guide.name).assertIsDisplayed()
        node("select").assertIsNotEnabled()
        composeRule.runOnIdle { failedLoad = false }
        click("retry")
        click("select")
        node("pick.guide.md").assertIsOff()
        click("cancel")
        node("select").assertIsDisplayed()
    }

    @Test
    fun hidesBulkActionsForOlderDesktops() {
        render(enabled = false) { error("unsupported") }
        node("records").assertDoesNotExist()
        node("select").assertDoesNotExist()
        node("wiki").assertDoesNotExist()
        node("sources").assertDoesNotExist()
    }
}

package org.astravia.android.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.lifecycleScope
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.astravia.android.app.ThemeMode
import org.astravia.android.domain.cloud.AppMode
import org.astravia.android.domain.cloud.MAX_CLOUD_ATTACHMENTS
import org.astravia.android.domain.remote.AttachmentKind
import org.astravia.android.domain.work.IncomingShare
import org.astravia.android.domain.work.PromptAttachment
import org.astravia.android.domain.work.PromptDraft
import org.astravia.android.domain.work.ShareInbox
import org.astravia.android.resources.Res
import org.astravia.android.resources.share_busy
import org.astravia.android.resources.share_connect
import org.astravia.android.resources.share_overflow
import org.astravia.android.ui.theme.AstraviaTheme
import org.junit.Rule
import org.junit.runner.RunWith
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.fail

@RunWith(AndroidJUnit4::class)
class SharedDraftPromptTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun defersCancelsAndDiscardsOnlyTheVisibleShare() {
        val inbox = ShareInbox(composeRule.activity.lifecycleScope)
        inbox.enqueue { IncomingShare("First item") }
        inbox.enqueue { IncomingShare("Second item") }
        var connected by mutableStateOf(false)
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                val pending by inbox.current.collectAsState()
                pending?.let { entry ->
                    SharedDraftPrompt(
                        entry, authenticated = connected, preparing = connected, paired = connected, online = false,
                        onImport = { fail("An unavailable target must never receive a share") },
                        onDiscard = { inbox.dismiss(entry) },
                    )
                }
            }
        }

        composeRule.onNodeWithText("First item").assertIsDisplayed()
        composeRule.onNodeWithText(str(Res.string.share_connect)).assertIsDisplayed()
        composeRule.onNodeWithTag("share.cloud").assertDoesNotExist()
        composeRule.onNodeWithTag("share.computer").assertDoesNotExist()
        composeRule.onNodeWithTag("share.later").performClick()
        composeRule.onNodeWithText("First item").assertDoesNotExist()
        composeRule.runOnIdle { connected = true }
        composeRule.onNodeWithTag("share.pending").performClick()
        composeRule.onNodeWithText(str(Res.string.share_busy)).assertIsDisplayed()
        composeRule.onNodeWithTag("share.cloud").assertIsNotEnabled()
        composeRule.onNodeWithTag("share.computer").assertIsNotEnabled()
        Espresso.pressBack()
        composeRule.onNodeWithTag("share.pending").performClick()
        composeRule.onNodeWithText("First item").assertIsDisplayed()
        composeRule.onNodeWithTag("share.discard").performClick()
        composeRule.onNodeWithText("First item").assertDoesNotExist()
        composeRule.onNodeWithText("Second item").assertIsDisplayed()
        composeRule.onNodeWithTag("share.discard").performClick()
        composeRule.onNodeWithTag("share.pending").assertDoesNotExist()
        composeRule.runOnIdle { assertNull(inbox.current.value) }
    }

    @Test
    fun keepsBothDraftsOnOverflowAndImportsIntoTheChosenDestination() {
        fun file(name: String) = PromptAttachment(AttachmentKind.File, name, "text/plain", byteArrayOf(1))
        val cloud = PromptDraft("Cloud draft", List(MAX_CLOUD_ATTACHMENTS) { file("cloud-$it.txt") })
        val computer = PromptDraft("Computer draft", List(PromptDraft.MAX_ATTACHMENTS) { file("computer-$it.txt") })
        val drafts = mutableMapOf(AppMode.Cloud to cloud, AppMode.Computer to computer)
        val attachment = file("shared.txt")
        val inbox = ShareInbox(composeRule.activity.lifecycleScope)
        inbox.enqueue { IncomingShare("Read this", listOf(attachment)) }
        inbox.enqueue { IncomingShare("Another item") }
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                val pending by inbox.current.collectAsState()
                pending?.let { entry ->
                    SharedDraftPrompt(
                        entry, authenticated = true, preparing = false, paired = true, online = true,
                        onImport = { mode ->
                            val limit = if (mode == AppMode.Cloud) MAX_CLOUD_ATTACHMENTS else PromptDraft.MAX_ATTACHMENTS
                            val merged = entry.share.into(drafts.getValue(mode), limit)
                            if (merged != null) {
                                drafts[mode] = merged
                                inbox.dismiss(entry)
                            }
                            merged != null
                        },
                        onDiscard = { fail("An overflow must not discard the share") },
                    )
                }
            }
        }

        composeRule.onNodeWithText("shared.txt").assertIsDisplayed()
        composeRule.onNodeWithTag("share.cloud").performScrollTo().performClick()
        composeRule.onNodeWithTag("share.limit").performScrollTo().assertTextEquals(str(Res.string.share_overflow, MAX_CLOUD_ATTACHMENTS))
        composeRule.onNodeWithTag("share.computer").performScrollTo().performClick()
        composeRule.onNodeWithTag("share.limit").performScrollTo().assertTextEquals(str(Res.string.share_overflow, PromptDraft.MAX_ATTACHMENTS))
        composeRule.onNodeWithTag("share.later").performClick()
        composeRule.runOnIdle {
            assertEquals(cloud, drafts[AppMode.Cloud])
            assertEquals(computer, drafts[AppMode.Computer])
            drafts[AppMode.Computer] = computer.removing(computer.attachments.first().id)
        }
        composeRule.onNodeWithTag("share.pending").performClick()
        composeRule.onNodeWithTag("share.limit").assertDoesNotExist()
        composeRule.onNodeWithText("Read this").assertIsDisplayed()
        composeRule.onNodeWithTag("share.computer").performScrollTo().performClick()
        composeRule.onNodeWithText("Another item").assertIsDisplayed()
        composeRule.onNodeWithTag("share.cloud").performScrollTo().performClick()
        composeRule.onNodeWithTag("share.cloud").assertDoesNotExist()
        composeRule.runOnIdle {
            assertNull(inbox.current.value)
            assertEquals(cloud.copy(text = "Cloud draft\nAnother item"), drafts[AppMode.Cloud])
            assertEquals(
                PromptDraft("Computer draft\nRead this", computer.attachments.drop(1) + attachment),
                drafts[AppMode.Computer],
            )
        }
    }
}

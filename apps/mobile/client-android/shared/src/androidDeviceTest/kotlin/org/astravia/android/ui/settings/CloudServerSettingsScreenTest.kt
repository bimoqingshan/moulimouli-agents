package org.astravia.android.ui.settings

import androidx.activity.ComponentActivity
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.lifecycleScope
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.russhwolf.settings.MapSettings
import kotlinx.coroutines.runBlocking
import org.astravia.android.app.ThemeMode
import org.astravia.android.domain.cloud.CloudChatStore
import org.astravia.android.domain.cloud.DEFAULT_CLOUD_SERVER_URL
import org.astravia.android.domain.cloud.FakeCloudApi
import org.astravia.android.domain.remote.AttachmentKind
import org.astravia.android.domain.remote.pairing.SettingsSecretStore
import org.astravia.android.domain.work.IncomingShare
import org.astravia.android.domain.work.PromptAttachment
import org.astravia.android.resources.Res
import org.astravia.android.resources.cancel
import org.astravia.android.resources.cloud_agent_server_reset
import org.astravia.android.resources.cloud_agent_server_switch_confirm
import org.astravia.android.resources.cloud_agent_server_switch_message
import org.astravia.android.ui.str
import org.astravia.android.ui.theme.AstraviaTheme
import org.junit.Rule
import org.junit.runner.RunWith
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(AndroidJUnit4::class)
class CloudServerSettingsScreenTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun saveAndResetProtectASharedDraftUntilTheServerChangeIsConfirmed() {
        val store = CloudChatStore(SettingsSecretStore(MapSettings()), MapSettings(), FakeCloudApi(), composeRule.activity.lifecycleScope)
        val original = "https://original.example"
        val next = "https://next.example"
        val file = PromptAttachment(AttachmentKind.File, "notes.txt", "text/plain", byteArrayOf(1))
        runBlocking { store.login("alice", "example", original) }
        assertTrue(store.stageShareForCloud(IncomingShare("Read", listOf(file))))
        composeRule.setContent {
            val state by store.state.collectAsState()
            AstraviaTheme(ThemeMode.Light) {
                CloudAgentSettingsScreen(
                    state, onBack = {},
                    onSetDefaultTextModel = store::setDefaultTextModel,
                    onSetDefaultImageModel = store::setDefaultImageModel,
                    onSetDefaultVideoModel = store::setDefaultVideoModel,
                    onReasoningEffort = store::setReasoningEffort,
                    onAutoExpandThinking = store::setAutoExpandThinking,
                    onDefaultSystemPrompt = store::setDefaultSystemPrompt,
                    onChangeServer = store::updateServerUrl,
                )
            }
        }

        val field = composeRule.onNodeWithTag("agent.server.url")
        val reset = composeRule.onNodeWithText(str(Res.string.cloud_agent_server_reset))
        val confirm = composeRule.onNodeWithText(str(Res.string.cloud_agent_server_switch_confirm))
        fun save(url: String) {
            field.performScrollTo().performTextReplacement(url)
            Espresso.closeSoftKeyboard()
            composeRule.onNodeWithTag("agent.server.save").performScrollTo().performClick()
        }

        save("$original/")
        confirm.assertDoesNotExist()
        field.assertTextContains(original)
        reset.performScrollTo().performClick()
        composeRule.onNodeWithText(str(Res.string.cloud_agent_server_switch_message, DEFAULT_CLOUD_SERVER_URL)).assertIsDisplayed()
        composeRule.onNodeWithText(str(Res.string.cancel)).performClick()
        field.assertTextContains(original)
        save("$next/")
        composeRule.onNodeWithText(str(Res.string.cloud_agent_server_switch_message, next)).assertIsDisplayed()
        composeRule.runOnIdle {
            assertEquals(original, store.state.value.serverUrl)
            assertTrue(store.state.value.authenticated)
            assertEquals("Read", store.state.value.draftText)
            assertEquals(listOf(file), store.state.value.draftAttachments)
        }
        confirm.performClick()
        composeRule.runOnIdle {
            assertEquals(next, store.state.value.serverUrl)
            assertFalse(store.state.value.authenticated)
            assertTrue(store.state.value.draftText.isEmpty() && store.state.value.draftAttachments.isEmpty())
        }
        reset.performScrollTo().performClick()
        confirm.assertDoesNotExist()
        composeRule.runOnIdle { assertEquals(DEFAULT_CLOUD_SERVER_URL, store.state.value.serverUrl) }
    }
}

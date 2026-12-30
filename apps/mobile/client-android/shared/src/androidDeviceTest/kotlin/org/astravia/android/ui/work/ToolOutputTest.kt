package org.astravia.android.ui.work

import android.content.ClipboardManager
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.astravia.android.app.ThemeMode
import org.astravia.android.domain.remote.ToolCard
import org.astravia.android.domain.remote.ToolCardStatus
import org.astravia.android.domain.work.ToolOutput
import org.astravia.android.resources.Res
import org.astravia.android.resources.copied
import org.astravia.android.ui.str
import org.astravia.android.ui.theme.AstraviaTheme
import org.junit.Rule
import org.junit.runner.RunWith
import kotlin.test.Test
import kotlin.test.assertEquals

@RunWith(AndroidJUnit4::class)
class ToolOutputTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun expandsPreviewAndSearchesFullResult() {
        val fullText = "start\n" + "line\n".repeat(300) + "Last match"
        val loader = ToolOutputLoader { ToolOutput(fullText, true) }
        compose.setContent {
            AstraviaTheme(ThemeMode.Dark) {
                CompositionLocalProvider(LocalToolOutput provides loader) {
                    ToolCardView(ToolCard("job", "build", ToolCardStatus.Failed, result = "preview"))
                }
            }
        }
        compose.onNodeWithText("build").performClick()
        compose.onNodeWithText("preview").assertExists()
        compose.onNodeWithTag("tool.output.open").performClick()
        compose.onNodeWithTag("tool.output.search").performTextInput("last")
        compose.waitUntil(5_000) { compose.onNodeWithText("Last match").isDisplayed() }
        compose.onNodeWithTag("tool.output.copy").performClick()
        compose.onNodeWithText(str(Res.string.copied)).assertExists()
        val clipboard = compose.activity.getSystemService(ClipboardManager::class.java)
        compose.runOnIdle {
            assertEquals(fullText, clipboard?.primaryClip?.getItemAt(0)?.text?.toString())
        }
    }
}

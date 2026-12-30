package org.astravia.android.ui.cloud

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.astravia.android.app.ThemeMode
import org.astravia.android.domain.cloud.CloudAttachment
import org.astravia.android.resources.Res
import org.astravia.android.resources.cloud_document_no_text
import org.astravia.android.resources.cloud_document_partial
import org.astravia.android.resources.cloud_document_preview
import org.astravia.android.ui.str
import org.astravia.android.ui.theme.AstraviaTheme
import org.junit.Rule
import org.junit.runner.RunWith
import kotlin.test.Test

@RunWith(AndroidJUnit4::class)
class CloudDocumentTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun partialTextShowsItsRangeAndOpensPlainText() {
        val file = CloudAttachment("file", "sales.xlsx", textContent = "文📝", assetId = "1", textStatus = "partial")
        compose.setContent { AstraviaTheme(ThemeMode.Dark) { CloudDocumentChip(file) } }
        compose.onNodeWithText(str(Res.string.cloud_document_partial, 2)).assertExists()
        compose.onNodeWithText(str(Res.string.cloud_document_preview)).performClick()
        compose.waitUntil(5_000) { compose.onNodeWithText("文📝").isDisplayed() }
    }

    @Test
    fun scannedPageExplainsWhyNoPreviewIsAvailable() {
        val scan = CloudAttachment("file", "scan.pdf", assetId = "2", textStatus = "no_text")
        compose.setContent { AstraviaTheme(ThemeMode.Dark) { CloudDocumentChip(scan) } }
        compose.onNodeWithText(str(Res.string.cloud_document_no_text)).assertExists()
        compose.onNodeWithText(str(Res.string.cloud_document_preview)).assertDoesNotExist()
    }
}

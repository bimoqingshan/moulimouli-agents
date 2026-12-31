package org.astravia.android.ui.cloud

import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import org.astravia.android.app.ThemeMode
import org.astravia.android.domain.cloud.CloudApiException
import org.astravia.android.domain.cloud.CloudAttachment
import org.astravia.android.domain.cloud.CloudFileSave
import org.astravia.android.domain.cloud.CloudResourceAsset
import org.astravia.android.domain.cloud.CloudResourceListResult
import org.astravia.android.domain.cloud.CloudSchedules
import org.astravia.android.domain.cloud.CloudState
import org.astravia.android.domain.cloud.CloudUser
import org.astravia.android.domain.cloud.CloudWorkspace
import org.astravia.android.domain.cloud.CloudWorkspaceFile
import org.astravia.android.domain.cloud.CloudWorkspaceFileDetail
import org.astravia.android.domain.cloud.CloudWorkspaceFiles
import org.astravia.android.domain.cloud.CloudWorkspaceGit
import org.astravia.android.domain.cloud.CloudWorkspaceRunner
import org.astravia.android.domain.cloud.FileDraftResult
import org.astravia.android.domain.cloud.workspaceText
import org.astravia.android.domain.work.PromptAttachment
import org.astravia.android.ui.theme.AstraviaTheme
import org.astravia.android.ui.work.AttachmentPick
import org.astravia.android.ui.work.AttachmentReader
import org.junit.Rule
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CloudWorkspaceFilesFlowTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val space = CloudWorkspace("cws_a", "Reports", "", 1, 1, 1)
    private val api = FileFixture()
    private var state by mutableStateOf(
        CloudState(
            ready = true, authenticated = true, user = CloudUser(1, "User"),
            workspaces = listOf(space), workspaceFilterId = space.id,
        ),
    )
    private var opened by mutableStateOf(false)
    private var active by mutableStateOf(true)
    private fun node(name: String) = rule.onNodeWithTag("cloud.files." + name)
    private fun tap(name: String) { node(name).performClick() }
    private fun render() {
        rule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                CloudChatHeading(state) { opened = true }
                if (opened) CloudWorkspaceFilesDialog(
                    api, space.name, active, onAdded = { opened = false }, onDismiss = { opened = false },
                )
            }
        }
    }

    @Test
    fun createsFindsEditsAndMovesTextKeepsConflictingEditsAndAddsOnlyViewedCopy() {
        render()
        node("open").assertDoesNotExist()
        rule.runOnIdle { state = state.copy(workspaceFiles = true) }
        tap("open")
        tap("add")
        tap("new")
        node("path").performTextReplacement("../bad")
        node("save").assertIsNotEnabled()
        node("path").performTextReplacement("docs/today.xyz")
        node("content").performScrollTo().performTextReplacement("Original")
        tap("save")
        node("search").performTextReplacement("missing")
        node("row.1").assertDoesNotExist()
        node("search").performTextReplacement("DOCS")
        tap("row.1")
        node("preview").assertTextContains("Original")
        tap("edit")
        node("path").performTextReplacement("notes/week.xyz")
        node("content").performTextReplacement("Review")
        tap("save")
        node("row.1").assertTextContains("week.xyz")
        tap("row.1")
        node("title").assertTextContains("notes/week.xyz")
        tap("edit")
        node("content").performTextReplacement("New copy")
        rule.runOnIdle { api.conflict = true }
        tap("save")
        node("problem").assertIsDisplayed()
        node("content").assertTextContains("New copy")
        tap("copy")
        node("path").performTextReplacement("notes/copy.xyz")
        tap("save")
        tap("row.2")
        node("preview").assertTextContains("New copy")
        assertNull(api.attached)
        tap("attach")
        node("open").assertIsDisplayed()
        assertEquals("New copy", api.attached?.content)
        assertEquals("Review", api.saved["1"]?.content)
    }

    @Test
    fun referencesRealResourcesOnlyAndConfirmsLinkRemovalWithoutDeletingTheOriginal() {
        state = state.copy(workspaceFiles = true)
        active = false
        render()
        tap("open")
        tap("refresh")
        tap("add")
        tap("library")
        node("asset.inline").assertDoesNotExist()
        tap("asset.casset_a")
        node("path").performTextReplacement("docs/brief.pdf")
        node("content").assertDoesNotExist()
        tap("save")
        tap("row.1")
        node("attach").assertIsNotEnabled()
        node("preview").assertTextContains("Extract")
        rule.runOnIdle { active = true }
        tap("attach")
        node("open").assertIsDisplayed()
        assertEquals("casset_a", api.attached?.attachment?.assetId)
        tap("open")
        tap("row.1")
        tap("delete")
        tap("cancel")
        node("title").assertTextContains("docs/brief.pdf")
        tap("delete")
        tap("confirm")
        node("row.1").assertDoesNotExist()
        tap("add")
        tap("library")
        node("asset.casset_a").assertIsDisplayed()
    }

    @Test
    fun localImportKeepsTheOriginalAndReadsEmptyText() {
        val context = rule.activity
        val original = File.createTempFile("workspace", ".png", context.cacheDir)
        fun read() = assertIs<AttachmentPick.Picked>(
            AttachmentReader.read(context, Uri.fromFile(original), original = true)
        ).attachments.single()
        try {
            assertEquals("", read().workspaceText())
            val data = byteArrayOf(0, 11, 12, -9)
            original.writeBytes(data)
            assertContentEquals(data, read().data)
            assertNull(read().workspaceText())
        } finally {
            original.delete()
        }
    }
}

internal class FileFixture(
    override val git: CloudWorkspaceGit? = null,
    override val runner: CloudWorkspaceRunner? = null,
    override val schedules: CloudSchedules? = null,
) : CloudWorkspaceFiles {
    override val workspaceId = "cws_a"
    val saved = mutableMapOf<String, CloudWorkspaceFileDetail>()
    var attached: CloudWorkspaceFileDetail? = null
    var conflict = false
    override suspend fun list() = saved.values.map { it.file }
    override suspend fun read(id: String) = saved.getValue(id)
    override suspend fun save(change: CloudFileSave): CloudWorkspaceFile {
        if (conflict) {
            conflict = false
            throw CloudApiException(409, 40900, "Changed")
        }
        val id = change.original?.id ?: (saved.size + 1).toString()
        val content = change.content ?: saved[id]?.content
        val link = change.assetId?.let { CloudAttachment("file", "brief.pdf", "application/pdf", assetId = it, textContent = "Extract") }
        val file = CloudWorkspaceFile(
            id, workspaceId, change.path, if (link == null) "text" else "asset",
            content?.length?.toLong() ?: 100L, (change.original?.revision ?: 0) + 1, 1, 1,
            link?.mimeType ?: "text/plain", link?.assetId.orEmpty(),
        )
        saved[id] = CloudWorkspaceFileDetail(file, content, link)
        return file
    }
    override suspend fun delete(file: CloudWorkspaceFile) { saved.remove(file.id) }
    override suspend fun resources(query: String, offset: Int) = CloudResourceListResult(
        listOf(CloudResourceAsset("inline", name = "Inline"), CloudResourceAsset("casset_a", name = "brief.pdf", deletable = false)),
        total = 2,
    )
    override suspend fun upload(file: PromptAttachment): CloudAttachment = error("Unexpected upload")
    override suspend fun download(file: CloudWorkspaceFile): ByteArray = error("Unexpected download")
    override fun attach(detail: CloudWorkspaceFileDetail): FileDraftResult {
        attached = detail
        return FileDraftResult.Added
    }
}

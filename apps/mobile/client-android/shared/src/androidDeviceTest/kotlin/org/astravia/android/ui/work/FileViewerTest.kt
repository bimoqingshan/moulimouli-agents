package org.astravia.android.ui.work

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.runner.RunWith
import org.astravia.android.app.ThemeMode
import org.astravia.android.domain.remote.RemoteFileEntry
import org.astravia.android.domain.remote.RemoteFileInfo
import org.astravia.android.domain.remote.RemoteGitStatusEntry
import org.astravia.android.domain.remote.RemoteGitStatusResponse
import org.astravia.android.domain.remote.RemoteSessionActivitySnapshot
import org.astravia.android.domain.work.FileCommand
import org.astravia.android.domain.work.FileManagementResult
import org.astravia.android.domain.work.FileContent
import org.astravia.android.domain.work.FileEditOwner
import org.astravia.android.domain.work.FileEditSnapshot
import org.astravia.android.domain.work.GitFileDiff
import org.astravia.android.domain.work.FileViewError
import org.astravia.android.domain.work.FileViewException
import org.astravia.android.resources.Res
import org.astravia.android.resources.files_edit_conflict
import org.astravia.android.resources.files_edit_permission
import org.astravia.android.resources.files_error_forbidden
import org.astravia.android.resources.panel_git_diff_binary
import org.astravia.android.resources.panel_git_diff_empty
import org.astravia.android.resources.panel_git_diff_partial
import org.astravia.android.resources.panel_git_diff_staged
import org.astravia.android.resources.panel_git_diff_unstaged
import org.astravia.android.resources.panel_git_status_partial
import org.astravia.android.resources.files_no_app
import org.astravia.android.ui.str
import org.astravia.android.ui.theme.AstraviaTheme
import kotlin.test.Test
import kotlin.test.assertEquals

@RunWith(AndroidJUnit4::class)
class FileViewerTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val source =
        object : FileSource {
            override suspend fun list(path: String): List<RemoteFileEntry> =
                if (path.isEmpty()) {
                    listOf(RemoteFileEntry("src", "src", true, 0, 0.0), RemoteFileEntry("notes.txt", "notes.txt", false, 12, 0.0))
                } else {
                    listOf(RemoteFileEntry("main.kt", "src/main.kt", false, 30, 0.0))
                }

            override suspend fun stat(href: String): RemoteFileInfo {
                if (href.startsWith("/etc")) throw FileViewException(FileViewError.Forbidden)
                return RemoteFileInfo("notes.txt", "notes.txt", false, 12, 1.0, "text/plain", "~/astravia/notes.txt")
            }

            override suspend fun read(info: RemoteFileInfo) = FileContent("记得写周报".encodeToByteArray(), "text/plain", 1.0)
        }

    @Test
    fun createsRenamesCopiesMovesAndConfirmsTrashFromTheFileList() {
        val owner = FileEditOwner()
        val items = mutableListOf(RemoteFileEntry("docs", "docs", true, 0, 1.0))
        val writable = object : FileSource by source {
            override suspend fun list(path: String) = items.filter { it.path.substringBeforeLast("/", "") == path }
            override suspend fun manage(command: FileCommand): FileManagementResult {
                fun put(directory: String, name: String, folder: Boolean = false): FileManagementResult {
                    val path = if (directory.isEmpty()) name else "$directory/$name"
                    if (items.any { it.path == path }) return FileManagementResult.Problem.Exists
                    items += RemoteFileEntry(name, path, folder, 0, 1.0)
                    return FileManagementResult.Changed(path)
                }
                return when (command) {
                    is FileCommand.Inspect -> FileManagementResult.Ready(owner, "s", command.entry, "a".repeat(64), 1, 0)
                    is FileCommand.Create -> put(command.directory, command.name, command.folder)
                    is FileCommand.Rename -> {
                        items.remove(command.selection.entry)
                        put("", command.name)
                    }
                    is FileCommand.Move -> {
                        items.remove(command.selection.entry)
                        put(command.directory, command.selection.entry.name)
                    }
                    is FileCommand.Copy -> put(command.directory, command.name)
                    is FileCommand.Trash -> {
                        check(command.confirmed)
                        items.remove(command.selection.entry)
                        FileManagementResult.Changed(command.selection.entry.path)
                    }
                }
            }
        }
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                FilesPanelContent(source = writable, onOpenFile = { error("Action opened preview") }, management = true)
            }
        }
        fun tap(tag: String) = composeRule.onNodeWithTag(tag).performClick()
        fun text(name: String) = composeRule.onNodeWithTag("fileAction.name").performTextReplacement(name)
        tap("files.create")
        tap("files.createFile")
        text("../x")
        composeRule.onNodeWithTag("fileAction.submit").assertIsNotEnabled()
        text("docs")
        tap("fileAction.submit")
        composeRule.onNodeWithTag("fileAction.error").assertExists()
        text("a.md")
        tap("fileAction.submit")
        tap("files.actions.a.md")
        tap("files.rename")
        text("b.md")
        tap("fileAction.submit")
        composeRule.onNodeWithTag("files.entry.a.md").assertDoesNotExist()
        tap("files.actions.b.md")
        tap("files.copy")
        composeRule.onNodeWithTag("fileAction.submit").assertIsNotEnabled()
        text("copy.md")
        tap("fileAction.submit")
        composeRule.onNodeWithTag("files.entry.copy.md").assertExists()
        tap("files.actions.b.md")
        tap("files.move")
        composeRule.onNodeWithTag("fileAction.folder.docs").performScrollTo().performClick()
        tap("fileAction.submit")
        composeRule.onNodeWithTag("files.receipt").assertExists()
        composeRule.onNodeWithTag("files.entry.b.md").assertDoesNotExist()
        tap("files.entry.docs")
        tap("files.actions.docs/b.md")
        tap("files.trash")
        tap("fileAction.submit")
        tap("fileAction.keep")
        composeRule.runOnIdle { assertEquals(3, items.size) }
        tap("fileAction.submit")
        tap("fileAction.confirm")
        composeRule.onNodeWithTag("files.entry.docs/b.md").assertDoesNotExist()
        tap("files.up")
        composeRule.onNodeWithTag("files.entry.copy.md").assertExists()
        composeRule.runOnIdle { assertEquals(listOf("docs", "copy.md"), items.map { it.path }) }
    }

    @Test
    fun revokingManagementClosesTheFormAndKeepsBrowsingAvailable() {
        var allowed by mutableStateOf<Boolean?>(null)
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) { FilesPanelContent(source, {}, management = allowed) }
        }
        composeRule.onNodeWithTag("files.create").assertDoesNotExist()
        composeRule.onNodeWithTag("files.manage.lock").assertDoesNotExist()
        composeRule.runOnIdle { allowed = true }
        composeRule.onNodeWithTag("files.create").performClick()
        composeRule.onNodeWithTag("files.createFolder").performClick()
        composeRule.onNodeWithTag("fileAction.name").performTextReplacement("docs")
        composeRule.runOnIdle { allowed = false }
        composeRule.onNodeWithTag("fileAction.submit").assertDoesNotExist()
        composeRule.onNodeWithTag("files.manage.lock").assertExists()
        composeRule.onNodeWithTag("files.actions.src").assertDoesNotExist()
        composeRule.onNodeWithTag("files.entry.src").performClick()
        composeRule.onNodeWithText("main.kt").assertExists()
    }

    @Test
    fun browsesFoldersAndOpensAFile() {
        val opened = mutableListOf<String>()
        composeRule.setContent { AstraviaTheme(ThemeMode.Light) { FilesPanel(source, onOpenFile = { opened += it }, onDismiss = {}) } }
        composeRule.onNodeWithTag("files.entry.src").performClick()
        composeRule.onNodeWithText("main.kt").assertExists()
        composeRule.onNodeWithTag("files.up").performClick()
        composeRule.onNodeWithTag("files.entry.notes.txt").performClick()
        assertEquals(listOf("notes.txt"), opened)
    }

    @Test
    fun previewsTextAndExplainsAFileItMayNotRead() {
        composeRule.setContent { AstraviaTheme(ThemeMode.Light) { FilePreviewScreen(source, "notes.txt", onDismiss = {}) } }
        composeRule.onNodeWithText("记得写周报").assertExists()
        composeRule.onNodeWithTag("files.preview.edit").assertDoesNotExist()
        composeRule.onNodeWithTag("files.preview.lock").assertDoesNotExist()
        composeRule.onNodeWithText("~/astravia/notes.txt").assertExists()
    }

    @Test
    fun explainsTheDisabledPermissionWithoutRequestingAnEdit() {
        var requests = 0
        val disabled = object : FileSource by source {
            override suspend fun edit(path: String): FileEditSnapshot {
                requests++
                throw FileViewException(FileViewError.Forbidden)
            }
        }
        composeRule.setContent { AstraviaTheme(ThemeMode.Light) { FilePreviewScreen(disabled, "notes.txt", onDismiss = {}, canEdit = false) } }
        composeRule.onNodeWithTag("files.preview.edit").assertDoesNotExist()
        composeRule.onNodeWithTag("files.preview.lock").performClick()
        composeRule.onNodeWithText(str(Res.string.files_edit_permission)).assertExists()
        composeRule.onNodeWithTag("files.permission.close").performClick()
        composeRule.runOnIdle { assertEquals(0, requests) }
    }

    @Test
    fun keepsTheDraftOnConflictThenReloadsExplicitlyAndRefreshesThePreviewAfterSaving() {
        var text = "original"
        var version = "a".repeat(64)
        val editable =
            object : FileSource by source {
                override suspend fun read(info: RemoteFileInfo) = FileContent(text.encodeToByteArray(), "text/plain", 1.0)

                override suspend fun edit(path: String) = FileEditSnapshot(FileEditOwner(), "s", path, version, text)

                override suspend fun save(snapshot: FileEditSnapshot, text: String): String {
                    if (snapshot.version != version) throw FileViewException(FileViewError.Changed)
                    return write(text)
                }

                private fun write(next: String): String {
                    text = next
                    return "c".repeat(64)
                }
            }
        var canEdit by mutableStateOf(true)
        composeRule.setContent { AstraviaTheme(ThemeMode.Light) { FilePreviewScreen(editable, "notes.txt", onDismiss = {}, canEdit = canEdit) } }
        composeRule.onNodeWithTag("files.preview.edit").performClick()
        composeRule.onNodeWithTag("files.editor.text").performTextReplacement("my draft")
        composeRule.runOnIdle { canEdit = false }
        composeRule.onNodeWithTag("files.editor.save").assertIsNotEnabled()
        composeRule.onNodeWithTag("files.editor.text").assertTextEquals("my draft")
        composeRule.runOnIdle {
            version = "b".repeat(64)
            text = "desktop edit"
            canEdit = true
        }
        composeRule.onNodeWithTag("files.editor.save").performClick()
        composeRule.onNodeWithText(str(Res.string.files_edit_conflict)).assertExists()
        composeRule.onNodeWithTag("files.editor.text").assertTextEquals("my draft")
        composeRule.onNodeWithTag("files.editor.save").assertIsNotEnabled()
        composeRule.onNodeWithTag("files.editor.reload").performClick()
        composeRule.onNodeWithTag("files.editor.confirm").performClick()
        composeRule.onNodeWithTag("files.editor.text").assertTextEquals("desktop edit").performTextReplacement("final")
        composeRule.onNodeWithTag("files.editor.save").performClick()
        composeRule.onNodeWithTag("files.editor.text").assertDoesNotExist()
        composeRule.onNodeWithText("final").assertExists()
        composeRule.runOnIdle { assertEquals("final", text) }
    }

    @Test
    fun gitRowsKeepTheOriginalFileRouteAndShowBothSidesOrBinaryAndEmptyStates() {
        val opened = mutableListOf<String>()
        val entries = listOf(
            RemoteGitStatusEntry("notes.txt", "MM"),
            RemoteGitStatusEntry("old.png", " D"),
            RemoteGitStatusEntry("empty.txt", "??"),
        )
        val git = object : FileSource by source {
            override suspend fun diff(path: String) = when (path) {
                "notes.txt" -> GitFileDiff(path, "+staged", "-unstaged", binary = false, truncated = true)
                else -> GitFileDiff(path, "", "", binary = path == "old.png", truncated = false)
            }
        }
        var supported by mutableStateOf(false)
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                SessionActivitySheet(
                    fileSource = git,
                    onOpenFile = { opened += it },
                    onLoadActivity = { RemoteSessionActivitySnapshot() },
                    onLoadGitStatus = { RemoteGitStatusResponse(true, "main", entries, truncated = true) },
                    onDismiss = {},
                    gitDiff = supported,
                )
            }
        }
        composeRule.onNodeWithTag("panel.git").performClick()
        composeRule.onNodeWithText(str(Res.string.panel_git_status_partial)).assertExists()
        composeRule.onNodeWithText("notes.txt").performClick()
        composeRule.runOnIdle { assertEquals(listOf("notes.txt"), opened); supported = true }
        composeRule.onNodeWithText("notes.txt").performClick()
        composeRule.onNodeWithText(str(Res.string.panel_git_diff_partial)).assertExists()
        composeRule.onNodeWithText(str(Res.string.panel_git_diff_staged)).assertExists()
        composeRule.onNodeWithText("+staged").assertExists()
        composeRule.onNodeWithText(str(Res.string.panel_git_diff_unstaged)).assertExists()
        composeRule.onNodeWithText("-unstaged").assertExists()
        composeRule.onNodeWithTag("git.diff.open").performClick()
        composeRule.runOnIdle { assertEquals(listOf("notes.txt", "notes.txt"), opened) }
        composeRule.onNodeWithText("old.png").performClick()
        composeRule.onNodeWithText(str(Res.string.panel_git_diff_binary)).assertExists()
        composeRule.onNodeWithTag("git.diff.open").assertDoesNotExist()
        composeRule.onNodeWithTag("git.diff.close").performClick()
        composeRule.onNodeWithText("empty.txt").performClick()
        composeRule.onNodeWithText(str(Res.string.panel_git_diff_empty)).assertExists()
    }

    @Test
    fun saysWhyAFileCannotBeShown() {
        composeRule.setContent { AstraviaTheme(ThemeMode.Light) { FilePreviewScreen(source, "/etc/passwd", onDismiss = {}) } }
        composeRule.onNodeWithText(str(Res.string.files_error_forbidden)).assertExists()
        composeRule.onNodeWithTag("files.retry").assertDoesNotExist()
    }

    @Test
    fun offersToTryAgainWhenTheComputerDropsOff() {
        var offline = true
        val flaky =
            object : FileSource by source {
                override suspend fun list(path: String): List<RemoteFileEntry> {
                    if (offline) throw FileViewException(FileViewError.Offline)
                    return source.list(path)
                }
            }
        composeRule.setContent { AstraviaTheme(ThemeMode.Light) { FilesPanel(flaky, onOpenFile = {}, onDismiss = {}) } }
        offline = false
        composeRule.onNodeWithTag("files.retry").performClick()
        composeRule.onNodeWithTag("files.entry.notes.txt").assertExists()
    }

    @Test
    fun handsAFileItCannotShowToAnotherApp() {
        val binary =
            object : FileSource by source {
                override suspend fun stat(href: String) = RemoteFileInfo("model.bin", "model.bin", false, 3, 1.0, "application/octet-stream", "~/astravia/model.bin")

                override suspend fun read(info: RemoteFileInfo) = FileContent(byteArrayOf(1, 0, 2), "application/octet-stream", 1.0)
            }
        val handed = mutableListOf<String>()
        val export =
            object : FileExport {
                override suspend fun share(name: String, mimeType: String, data: ByteArray): Boolean {
                    handed += "share $name"
                    return true
                }

                override suspend fun open(name: String, mimeType: String, data: ByteArray): Boolean {
                    handed += "open $name"
                    return false
                }
            }
        composeRule.setContent { AstraviaTheme(ThemeMode.Light) { FilePreviewScreen(binary, "model.bin", onDismiss = {}, export = export) } }
        composeRule.onNodeWithTag("files.unsupported.open").performClick()
        composeRule.onNodeWithText(str(Res.string.files_no_app)).assertExists()
        composeRule.onNodeWithTag("files.preview.share").performClick()
        composeRule.runOnIdle { assertEquals(listOf("open model.bin", "share model.bin"), handed) }
    }

    private fun single(name: String, bytes: ByteArray) =
        object : FileSource by source {
            override suspend fun stat(href: String) = RemoteFileInfo(name, name, false, bytes.size.toLong(), 1.0, "application/octet-stream", "~/astravia/$name")

            override suspend fun read(info: RemoteFileInfo) = FileContent(bytes, "application/octet-stream", 1.0)
        }

    @Test
    fun drawsATableAsAPageAndHandsOnADocumentItCannotRead() {
        var file by mutableStateOf(single("stock.csv", "名称,数量\n键盘,3\n".encodeToByteArray()))
        composeRule.setContent { AstraviaTheme(ThemeMode.Light) { key(file) { FilePreviewScreen(file, "x", onDismiss = {}) } } }
        composeRule.waitUntil(5_000) { composeRule.onAllNodesWithTag("files.html").fetchSemanticsNodes().isNotEmpty() }
        composeRule.onNodeWithTag("files.message").assertDoesNotExist()

        file = single("broken.docx", "not a zip".encodeToByteArray())
        composeRule.waitUntil(5_000) { composeRule.onAllNodesWithTag("files.unsupported.open").fetchSemanticsNodes().isNotEmpty() }
        composeRule.onNodeWithTag("files.html").assertDoesNotExist()
    }

    @Test
    fun showsAPictureItCanZoomAndDrawsAnSvg() {
        val png = java.util.Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==")
        var file by mutableStateOf(single("dot.png", png))
        composeRule.setContent { AstraviaTheme(ThemeMode.Light) { key(file) { FilePreviewScreen(file, "x", onDismiss = {}) } } }
        composeRule.waitUntil(5_000) { composeRule.onAllNodesWithTag("files.image").fetchSemanticsNodes().isNotEmpty() }

        file = single("logo.svg", "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"10\" height=\"10\"/>".encodeToByteArray())
        composeRule.waitUntil(5_000) { composeRule.onAllNodesWithTag("files.html").fetchSemanticsNodes().isNotEmpty() }
        composeRule.onNodeWithTag("files.text").assertDoesNotExist()
    }

    /** A small but real PDF: `pages` pages, each saying its number. */
    private fun pdf(pages: Int): ByteArray {
        val objects = ArrayList<String>()
        objects += "<< /Type /Catalog /Pages 2 0 R >>"
        objects += "<< /Type /Pages /Kids [${(0 until pages).joinToString(" ") { "${4 + it * 2} 0 R" }}] /Count $pages >>"
        objects += "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>"
        for (i in 1..pages) {
            val stream = "BT /F1 48 Tf 72 700 Td (Page $i) Tj ET"
            objects += "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] /Resources << /Font << /F1 3 0 R >> >> /Contents ${5 + (i - 1) * 2} 0 R >>"
            objects += "<< /Length ${stream.length} >>\nstream\n$stream\nendstream"
        }
        val out = StringBuilder("%PDF-1.4\n")
        val offsets = objects.mapIndexed { i, body ->
            val at = out.length
            out.append("${i + 1} 0 obj\n$body\nendobj\n")
            at
        }
        val xref = out.length
        out.append("xref\n0 ${objects.size + 1}\n0000000000 65535 f \n")
        offsets.forEach { out.append(it.toString().padStart(10, '0')).append(" 00000 n \n") }
        out.append("trailer\n<< /Size ${objects.size + 1} /Root 1 0 R >>\nstartxref\n$xref\n%%EOF\n")
        return out.toString().encodeToByteArray()
    }

    @Test
    fun drawsAPdfPageByPageAndHandsOnOneItCannotOpen() {
        var file by mutableStateOf(single("paper.pdf", pdf(2)))
        composeRule.setContent { AstraviaTheme(ThemeMode.Light) { key(file) { FilePreviewScreen(file, "x", onDismiss = {}) } } }
        composeRule.waitUntil(5_000) { composeRule.onAllNodesWithText("1 / 2").fetchSemanticsNodes().isNotEmpty() }

        file = single("broken.pdf", "%PDF-1.4 nothing".encodeToByteArray())
        composeRule.waitUntil(5_000) { composeRule.onAllNodesWithTag("files.unsupported.open").fetchSemanticsNodes().isNotEmpty() }
    }

    /** Half a second of silence as a 16-bit mono WAV. */
    private fun wav(): ByteArray {
        val samples = 8000 / 2
        val buffer = java.nio.ByteBuffer.allocate(44 + samples * 2).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        buffer.put("RIFF".encodeToByteArray()).putInt(36 + samples * 2).put("WAVE".encodeToByteArray())
        buffer.put("fmt ".encodeToByteArray()).putInt(16).putShort(1).putShort(1).putInt(8000).putInt(16000).putShort(2).putShort(16)
        buffer.put("data".encodeToByteArray()).putInt(samples * 2)
        return buffer.array()
    }

    @Test
    fun playsSoundAndHandsOnAClipItCannotPlay() {
        var file by mutableStateOf(single("memo.wav", wav()))
        composeRule.setContent { AstraviaTheme(ThemeMode.Light) { key(file) { FilePreviewScreen(file, "x", onDismiss = {}) } } }
        composeRule.waitUntil(5_000) { composeRule.onAllNodesWithTag("files.media").fetchSemanticsNodes().isNotEmpty() }
        Thread.sleep(1_000)
        composeRule.onNodeWithTag("files.unsupported.open").assertDoesNotExist()

        file = single("clip.mp4", "not a video".encodeToByteArray())
        composeRule.waitUntil(5_000) { composeRule.onAllNodesWithTag("files.unsupported.open").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun showsWhatTheAgentWroteOnceItsTurnEnds() {
        var written = listOf(RemoteFileEntry("notes.txt", "notes.txt", false, 12, 0.0))
        var version = 1.0
        val desktop =
            object : FileSource by source {
                override suspend fun list(path: String) = written

                override suspend fun stat(href: String) = RemoteFileInfo("notes.txt", "notes.txt", false, 12, version, "text/plain", "~/astravia/notes.txt")

                override suspend fun read(info: RemoteFileInfo) = FileContent("第 ${info.modifiedAt.toInt()} 版".encodeToByteArray(), "text/plain", info.modifiedAt)
            }
        var active by mutableStateOf(true)
        var previewing by mutableStateOf(false)
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                if (previewing) FilePreviewScreen(desktop, "notes.txt", onDismiss = {}, active = active) else FilesPanel(desktop, onOpenFile = {}, onDismiss = {}, active = active)
            }
        }
        composeRule.onNodeWithTag("files.entry.notes.txt").assertExists()
        written = written + RemoteFileEntry("report.md", "report.md", false, 40, 0.0)
        active = false
        composeRule.waitUntil(5_000) { composeRule.onAllNodesWithTag("files.entry.report.md").fetchSemanticsNodes().isNotEmpty() }

        active = true
        previewing = true
        composeRule.waitUntil(5_000) { composeRule.onAllNodesWithText("第 1 版").fetchSemanticsNodes().isNotEmpty() }
        version = 2.0
        active = false
        composeRule.waitUntil(5_000) { composeRule.onAllNodesWithTag("files.preview.changed").fetchSemanticsNodes().isNotEmpty() }
        composeRule.onNodeWithText("第 1 版").assertExists()
        composeRule.onNodeWithTag("files.preview.changed").performClick()
        composeRule.waitUntil(5_000) { composeRule.onAllNodesWithText("第 2 版").fetchSemanticsNodes().isNotEmpty() }
        composeRule.onNodeWithTag("files.preview.changed").assertDoesNotExist()
    }

    @Test
    fun opensALongLogAtOnce() {
        val log = (1..150_000).joinToString("\n") { "2026-09-29 12:00:00 INFO request $it served" }
        composeRule.setContent { AstraviaTheme(ThemeMode.Light) { FilePreviewScreen(single("server.log", log.encodeToByteArray()), "x", onDismiss = {}) } }
        composeRule.waitUntil(3_000) { composeRule.onAllNodesWithText("request 1 served", substring = true).fetchSemanticsNodes().isNotEmpty() }
    }
}

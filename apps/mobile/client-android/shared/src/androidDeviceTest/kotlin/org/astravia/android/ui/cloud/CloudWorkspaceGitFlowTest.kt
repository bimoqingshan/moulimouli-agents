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
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull
import org.astravia.android.app.ThemeMode
import org.astravia.android.domain.cloud.CloudApiException
import org.astravia.android.domain.cloud.CloudGitChange
import org.astravia.android.domain.cloud.CloudGitChangeDetail
import org.astravia.android.domain.cloud.CloudGitCommit
import org.astravia.android.domain.cloud.CloudGitCommitDetail
import org.astravia.android.domain.cloud.CloudGitStatus
import org.astravia.android.domain.cloud.CloudWorkspaceGit
import org.astravia.android.ui.theme.AstraviaTheme
import org.astravia.android.ui.work.FileExport
import org.junit.Rule
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CloudWorkspaceGitFlowTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val git = GitFixture()
    private val files = FileFixture(git)
    private var supported by mutableStateOf(true)
    private var shared: ByteArray? = null
    private fun node(name: String) = rule.onNodeWithTag("cloud.git." + name)
    private fun click(name: String) { node(name).performClick() }
    private fun render() {
        val legacy = FileFixture()
        val export = object : FileExport {
            override suspend fun open(name: String, mimeType: String, data: ByteArray): Boolean = error("Unexpected open")
            override suspend fun share(name: String, mimeType: String, data: ByteArray): Boolean {
                assertEquals("workspace.bundle", name)
                assertEquals("application/x-git-bundle", mimeType)
                shared = data
                return true
            }
        }
        rule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                CloudWorkspaceFilesDialog(if (supported) files else legacy, "Notes", true, {}, {}, export)
            }
        }
    }

    @Test
    fun reviewsSavedTextCommitsAndSharesOnlyAfterConfirmationThenRestoresOneVersionAsACopy() {
        supported = false
        render()
        node("open").assertDoesNotExist()
        rule.runOnIdle { supported = true }
        click("open")
        node("export").assertIsNotEnabled()
        click("path.notes/file")
        node("before").assertTextContains("Previous")
        node("after").assertTextContains("Updated")
        node("restore.before").assertDoesNotExist()
        click("back")
        click("commit")
        node("confirm").assertIsNotEnabled()
        node("message").performTextReplacement("  Review  ")
        assertNull(git.saved)
        click("confirm")
        node("saved").assertTextContains(git.oid.take(8), substring = true)
        node("commit").assertIsNotEnabled()
        assertEquals("Review", git.saved?.message)
        click("export")
        click("cancel")
        assertNull(shared)
        click("export")
        click("confirm")
        rule.runOnIdle { assertContentEquals(git.bytes, shared) }
        node("list").performScrollToNode(hasTestTag("cloud.git.history." + git.oid))
        click("history." + git.oid)
        click("path.notes/file")
        node("before").assertTextContains("Previous")
        node("after").assertTextContains("Updated")
        click("restore.before")
        rule.onNodeWithTag("cloud.files.save").assertIsNotEnabled()
        rule.onNodeWithTag("cloud.files.content").performScrollTo().assertTextContains("Previous")
        rule.onNodeWithTag("cloud.files.path").performTextReplacement("copies/old.txt")
        rule.onNodeWithTag("cloud.files.save").performClick()
        rule.onNodeWithTag("cloud.files.row.1").assertTextContains("old.txt")
        assertEquals("Previous", files.saved.values.single().content)
        assertEquals("copies/old.txt", files.saved.values.single().file.path)
    }

    @Test
    fun blockedProjectStillShowsTheCommittedHistoryAndExportsTheBundle() {
        git.saved = CloudGitCommit(git.oid, "", 1, "Earlier", 1735689600123L, 1)
        git.blocked = true
        render()
        click("open")
        node("blocked").assertTextContains(".git/config", substring = true)
        node("commit").assertDoesNotExist()
        click("export")
        click("confirm")
        rule.runOnIdle { assertContentEquals(git.bytes, shared) }
        node("list").performScrollToNode(hasTestTag("cloud.git.history." + git.oid))
        click("history." + git.oid)
        click("path.notes/file")
        node("after").assertTextContains("Updated")
    }

    @Test
    fun rejectedSnapshotRequiresRefreshAndPreservesTheCommitMessage() {
        git.conflict = true
        render()
        click("open")
        click("commit")
        node("message").performTextReplacement("Notes")
        click("confirm")
        node("problem").assertIsDisplayed()
        node("commit").assertIsNotEnabled()
        assertNull(git.saved)
        click("refresh")
        click("commit")
        node("message").assertTextContains("Notes")
        click("confirm")
        node("saved").assertIsDisplayed()
        assertEquals("Notes", git.saved?.message)
    }
}

private class GitFixture : CloudWorkspaceGit {
    val oid = "a".repeat(40)
    val bytes = byteArrayOf(0, 1, 2, -1, -2)
    private var revision = 1
    private val row = CloudGitChange("notes/file", "modified")
    var conflict = false
    var blocked = false
    var saved: CloudGitCommit? = null
    override suspend fun status() = if (blocked) {
        CloudGitStatus(oid, "", emptyList(), 2, listOfNotNull(saved), "invalid_path", ".git/config")
    } else CloudGitStatus(saved?.oid.orEmpty(), revision.toString(),
        if (saved == null) listOf(row) else emptyList(), 2, listOfNotNull(saved))
    override suspend fun history(oid: String) = CloudGitCommitDetail(checkNotNull(saved), listOf(row))
    override suspend fun change(path: String, snapshot: String?, oid: String?): CloudGitChangeDetail {
        if (oid == null) assertEquals(revision.toString(), snapshot)
        else { assertEquals(this.oid, oid); assertNull(snapshot) }
        return CloudGitChangeDetail(path, "modified", before = "Previous", after = "Updated")
    }
    override suspend fun commit(snapshot: String, message: String): CloudGitCommit {
        assertEquals(revision.toString(), snapshot)
        if (conflict) {
            revision++
            conflict = false
            throw CloudApiException(409, 40900, "Changed elsewhere")
        }
        return CloudGitCommit(oid, "", 1, message, 1735689600123L, 1).also { saved = it }
    }
    override suspend fun bundle(head: String): ByteArray {
        assertEquals(oid, head)
        return bytes
    }
}

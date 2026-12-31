package org.astravia.android.domain.cloud

import com.russhwolf.settings.MapSettings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.astravia.android.domain.remote.pairing.SettingsSecretStore

@OptIn(ExperimentalCoroutinesApi::class)
class CloudWorkspaceGitTest {
    private val a = CloudWorkspace("cws_a", "A", "", 1, 1, 1)
    private val b = CloudWorkspace("cws_b", "B", "", 1, 1, 1)

    @Test
    fun hiddenUntilSupportedAndDiscardsLateCommitAndBundleAcrossTargetsAndAccounts() = runTest {
        val posted = CompletableDeferred<CloudGitCommit>()
        val download = CompletableDeferred<ByteArray>()
        val fake = FakeCloudApi().apply { spaces = mutableListOf(a, b); workspaceFiles = true }
        val api = object : CloudApi by fake {
            override suspend fun workspaceGit(serverUrl: String, accessToken: String, workspaceId: String) =
                CloudGitStatus("", workspaceId, listOf(CloudGitChange("file", "added")), 1, emptyList())
            override suspend fun commitWorkspaceGit(
                serverUrl: String, accessToken: String, workspaceId: String, snapshot: String, message: String,
            ): CloudGitCommit {
                assertEquals(a.id, workspaceId)
                assertEquals(a.id, snapshot)
                return posted.await()
            }
            override suspend fun workspaceGitBundle(
                serverUrl: String, accessToken: String, workspaceId: String, head: String,
            ): ByteArray {
                assertEquals(b.id, workspaceId)
                return download.await()
            }
        }
        val store = CloudChatStore(SettingsSecretStore(MapSettings()), MapSettings(), api, this)
        store.login("user", "test")
        runCurrent()
        store.selectWorkspace(a.id)
        runCurrent()
        assertNull(store.openWorkspaceFiles(a.id)!!.git)
        fake.workspaceGit = true
        store.refreshConversations()
        runCurrent()
        val session = store.openWorkspaceFiles(a.id)!!.git!!
        val status = session.status()
        val committing = async { session.commit(status.snapshot, "First") }
        runCurrent()
        store.selectWorkspace(b.id)
        runCurrent()
        val commit = CloudGitCommit("a".repeat(40), "", 1, "First", 1, 1)
        posted.complete(commit)
        assertFailsWith<CancellationException> { committing.await() }
        assertFailsWith<CancellationException> { session.status() }
        val other = store.openWorkspaceFiles(b.id)!!.git!!
        val exporting = async { other.bundle(commit.oid) }
        runCurrent()
        store.signOut()
        store.login("different", "test", "https://example.test")
        runCurrent()
        store.selectWorkspace(b.id)
        runCurrent()
        download.complete(byteArrayOf(1))
        assertFailsWith<CancellationException> { exporting.await() }
        assertFailsWith<CancellationException> { other.status() }
        assertEquals(CloudWorkspaceResult.Applied, store.changeWorkspace(CloudWorkspaceChange.Delete(b)))
        runCurrent()
        assertTrue(fake.deletedGit)
        assertNull(store.openWorkspaceFiles(b.id))
    }

    @Test
    fun countsUnicodeCommitMessagesAndDistinguishesMissingTextFromEmptyFiles() {
        assertTrue(validCloudCommitMessage(" " + "🛠".repeat(200) + "\n"))
        assertFalse(validCloudCommitMessage("a\tb"))
        assertFalse(validCloudCommitMessage("x\u0000"))
        assertFalse(validCloudCommitMessage(" "))
        assertFalse(validCloudCommitMessage("🛠".repeat(201)))
        assertEquals("", CloudGitChangeDetail("a", "deleted", before = "").before)
        assertEquals("", CloudGitChangeDetail("a", "modified", before = "x", after = "").after)
        assertFailsWith<IllegalArgumentException> { CloudGitChangeDetail("a", "added", before = "") }
        assertFailsWith<IllegalArgumentException> { CloudGitChangeDetail("a", "deleted", before = "x", after = "") }
        assertFailsWith<IllegalArgumentException> { CloudGitChange("../path", "added") }
        assertFailsWith<IllegalArgumentException> { CloudGitChange("a", "unknown") }
    }
}

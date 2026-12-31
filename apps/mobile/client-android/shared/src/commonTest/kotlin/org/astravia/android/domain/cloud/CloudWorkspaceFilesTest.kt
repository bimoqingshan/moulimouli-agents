package org.astravia.android.domain.cloud

import com.russhwolf.settings.MapSettings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.astravia.android.domain.remote.AttachmentKind
import org.astravia.android.domain.remote.pairing.SettingsSecretStore
import org.astravia.android.domain.work.PromptAttachment

@OptIn(ExperimentalCoroutinesApi::class)
class CloudWorkspaceFilesTest {
    private val a = CloudWorkspace("cws_a", "A", "", 1, 1, 1)
    private val b = CloudWorkspace("cws_b", "B", "", 1, 1, 1)
    private val text = "  Hi\n"
    private val note = CloudWorkspaceFileDetail(
        CloudWorkspaceFile("note", a.id, "notes/item.xyz", "text", 5, 1, 1, 1, "text/plain"), text,
    )
    private val resource = CloudWorkspaceFileDetail(
        CloudWorkspaceFile("linked", a.id, "docs/linked.pdf", "asset", 7, 1, 1, 1, "application/pdf", "casset_a"),
        attachment = CloudAttachment("file", "source.pdf", "application/pdf", assetId = "casset_a", textContent = "Extract"),
    )

    @Test
    fun sendsOnlyExplicitSnapshotsAfterSwitchingSpacesWithoutUploadingTheResourceAgain() = runTest {
        val api = FakeCloudApi().apply { spaces = mutableListOf(a, b) }
        val store = CloudChatStore(SettingsSecretStore(MapSettings()), MapSettings(), api, this)
        store.login("person", "test")
        runCurrent()
        store.selectWorkspace(a.id)
        runCurrent()
        assertNull(store.openWorkspaceFiles(a.id))
        api.workspaceFiles = true
        store.refreshConversations()
        runCurrent()
        assertNull(store.openWorkspaceFiles(b.id))
        val files = store.openWorkspaceFiles(a.id)!!
        assertEquals(FileDraftResult.Empty, files.attach(note.copy(content = "  ")))
        assertEquals(FileDraftResult.Unavailable, files.attach(note.copy(file = note.file.copy(workspaceId = b.id))))
        store.setDraftText("Check both files")
        assertEquals(FileDraftResult.Added, files.attach(note))
        assertEquals(FileDraftResult.Added, files.attach(resource))
        assertTrue(api.agentHistory.isEmpty() && api.uploaded.isEmpty())
        store.selectWorkspace(b.id)
        runCurrent()
        assertTrue(store.state.value.workspaceAttachments.isEmpty())
        assertTrue(store.state.value.draftAttachments.isEmpty())
        assertEquals(FileDraftResult.Unavailable, files.attach(note))
        store.selectWorkspace(a.id)
        runCurrent()
        assertEquals("Check both files", store.state.value.draftText)
        assertEquals(listOf("item.xyz", "linked.pdf"), store.state.value.draftAttachments.map { it.name })
        assertEquals(CloudDraftResult.Accepted, store.sendDraft())
        runCurrent()
        assertTrue(api.uploaded.isEmpty())
        assertEquals(listOf(a.id), api.agentSpaces)
        val sent = api.agentHistory.single()
        assertEquals(note.file.path, sent.attachments.first().name)
        assertEquals(text, sent.attachments.first().textContent)
        assertEquals(resource.attachment, sent.attachments.last())
        assertTrue(store.state.value.workspaceAttachments.isEmpty())
        assertTrue(store.state.value.draftAttachments.isEmpty())
    }

    @Test
    fun countsExtractedResourceTextAndEscapedSnapshotTextBeforeSending() = runTest {
        val api = FakeCloudApi().apply { spaces = mutableListOf(a); workspaceFiles = true }
        val store = CloudChatStore(SettingsSecretStore(MapSettings()), MapSettings(), api, this)
        store.login("person", "test")
        runCurrent()
        store.selectWorkspace(a.id)
        runCurrent()
        val files = store.openWorkspaceFiles(a.id)!!
        val escaped = note.copy(content = "<".repeat(110_000))
        repeat(3) { assertEquals(FileDraftResult.Added, files.attach(escaped)) }
        val linked = resource.copy(attachment = resource.attachment!!.copy(textContent = "x".repeat(10_000)))
        assertEquals(FileDraftResult.Added, files.attach(linked))
        assertEquals(CloudDraftResult.TooLarge, store.sendDraft())
        assertTrue(api.uploaded.isEmpty() && api.agentHistory.isEmpty())
        assertEquals(4, store.state.value.draftAttachments.size)
        store.removeDraftAttachment(store.state.value.draftAttachments.last().id)
        assertEquals(CloudDraftResult.Accepted, store.sendDraft())
        runCurrent()
        assertEquals(3, api.agentHistory.single().attachments.size)
    }

    @Test
    fun rejectsLateReadsAndOldDraftTargetsAcrossSpacesAndSessions() = runTest {
        val deferred = CompletableDeferred<List<CloudWorkspaceFile>>()
        val api = FakeCloudApi().apply { spaces = mutableListOf(a, b); workspaceFiles = true; fileList = { deferred.await() } }
        val store = CloudChatStore(SettingsSecretStore(MapSettings()), MapSettings(), api, this)
        store.login("person", "test")
        runCurrent()
        store.selectWorkspace(a.id)
        runCurrent()
        val original = store.openWorkspaceFiles(a.id)!!
        val pending = async { original.list() }
        runCurrent()
        store.selectWorkspace(b.id)
        store.selectWorkspace(a.id)
        deferred.complete(listOf(note.file))
        runCurrent()
        assertFailsWith<CancellationException> { pending.await() }
        val current = store.openWorkspaceFiles(a.id)!!
        repeat(MAX_CLOUD_ATTACHMENTS) { assertEquals(FileDraftResult.Added, current.attach(note)) }
        assertEquals(FileDraftResult.Full, current.attach(resource))
        store.removeDraftAttachment(store.state.value.draftAttachments.first().id)
        assertEquals(MAX_CLOUD_ATTACHMENTS - 1, store.state.value.workspaceAttachments.size)
        assertEquals(FileDraftResult.Added, current.attach(resource))
        store.signOut()
        store.login("another", "test", "https://example.test")
        runCurrent()
        store.selectWorkspace(a.id)
        runCurrent()
        assertEquals(FileDraftResult.Unavailable, current.attach(note))
        assertFailsWith<CancellationException> { current.list() }
        assertTrue(store.state.value.workspaceAttachments.isEmpty())
        assertTrue(store.state.value.draftAttachments.isEmpty())
    }

    @Test
    fun enforcesUtf8PathAndContentLimitsAndImportsUnknownExtensionsLosslessly() {
        val segment = "猫".repeat(40)
        assertTrue(validWorkspacePath(segment + "/" + "a".repeat(119)))
        listOf("", "/", "/abs", "dir/", "a//b", "./b", "a/../b", "a\\b", "a/ b", "a /b", "a\tb", "a\u007fb",
            segment + "x", segment + "/" + segment).forEach { assertFalse(validWorkspacePath(it), it) }
        fun file(data: ByteArray) = PromptAttachment(AttachmentKind.File, "x.bin", "application/octet-stream", data)
        assertEquals("", file(byteArrayOf()).workspaceText())
        val body = "猫".repeat(40_000)
        assertEquals(body, file(body.encodeToByteArray()).workspaceText())
        assertNull(file((body + "x").encodeToByteArray()).workspaceText())
        assertNull(file(byteArrayOf(0)).workspaceText())
        assertNull(file(byteArrayOf(-1)).workspaceText())
        assertTrue(CloudFileSave("ok", content = body).valid)
        assertFalse(CloudFileSave("ok", content = body + "x").valid)
        assertFalse(CloudFileSave("ok", content = "\u0000").valid)
        assertFalse(CloudFileSave("ok", content = "", original = resource.file).valid)
        assertTrue(CloudFileSave("ok", original = resource.file).valid)
    }
}

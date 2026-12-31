package org.astravia.android.domain.work

import org.astravia.android.domain.remote.AttachmentKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.assertNull

class IncomingShareTest {
    private fun file(name: String, bytes: Int = 10) = PromptAttachment(AttachmentKind.File, name, "text/plain", ByteArray(bytes))

    @Test
    fun sharedTextStartsAnEmptyDraftOrGoesOnItsOwnLineAfterWhatWasTyped() {
        assertEquals(PromptDraft("看看这篇文章 https://example.com"), IncomingShare("  看看这篇文章 https://example.com ").into(PromptDraft()))
        assertEquals(PromptDraft("总结一下\nhttps://example.com"), IncomingShare("https://example.com").into(PromptDraft("总结一下  ")))
    }

    @Test
    fun roomIsCheckedBeforeAnyContentIsMerged() {
        val full = (1..PromptDraft.MAX_ATTACHMENTS).fold(PromptDraft()) { draft, n -> draft.adding(file("a$n")) }
        val incoming = IncomingShare("new", listOf(file("x"), file("y")))
        val roomForOne = full.removing(full.attachments.first().id)
        assertNull(incoming.into(roomForOne))
        assertEquals("", roomForOne.text)
        val merged = incoming.into(roomForOne.removing(roomForOne.attachments.first().id))
        assertEquals(listOf("x", "y"), merged?.attachments?.takeLast(2)?.map { it.name })
        assertEquals("new", merged?.text)
        assertNull(IncomingShare(skipped = 1).into(PromptDraft()))
    }

    @Test
    fun emptyOnlyWhenNothingCameAtAll() {
        assertTrue(IncomingShare().isEmpty)
        assertTrue(!IncomingShare(skipped = 1).isEmpty, "a share that could not be read still deserves a word")
    }
}

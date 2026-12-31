package org.astravia.android.domain.work

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Unreadable or excess items are counted at the picker boundary and shown before import. */
data class IncomingShare(
    val text: String = "",
    val attachments: List<PromptAttachment> = emptyList(),
    val skipped: Int = 0,
) {
    val hasContent: Boolean get() = text.isNotBlank() || attachments.isNotEmpty()
    val isEmpty: Boolean get() = !hasContent && skipped == 0

    /** The original draft and pending share both survive when the destination is full. */
    fun into(draft: PromptDraft, limit: Int = PromptDraft.MAX_ATTACHMENTS): PromptDraft? {
        if (!hasContent || draft.attachments.size + attachments.size > limit) return null
        val shared = text.trim()
        val merged = when {
            shared.isEmpty() -> draft.text
            draft.text.isBlank() -> shared
            else -> draft.text.trimEnd() + "\n" + shared
        }
        return try {
            attachments.fold(draft.copy(text = merged)) { next, file -> next.adding(file) }
        } catch (_: PromptAttachmentError) {
            null
        }
    }
}

/** Process-scoped, like the chat stores. Only one set of attachment bytes is loaded at a time. */
class ShareInbox(private val scope: CoroutineScope) {
    class Entry(val share: IncomingShare)
    private val readers = Mutex()
    private val pending = MutableStateFlow<Entry?>(null)
    val current = pending.asStateFlow()

    fun enqueue(read: suspend () -> IncomingShare?) {
        scope.launch {
            readers.withLock {
                val share = read() ?: return@withLock
                if (share.isEmpty) return@withLock
                pending.value = Entry(share)
                pending.first { it == null }
            }
        }
    }

    fun dismiss(entry: Entry) {
        pending.compareAndSet(entry, null)
    }
}

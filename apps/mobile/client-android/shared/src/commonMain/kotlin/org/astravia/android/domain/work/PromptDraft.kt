package org.astravia.android.domain.work

import kotlin.random.Random
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.astravia.android.domain.remote.AttachmentKind
import org.astravia.android.domain.remote.GoalAction
import org.astravia.android.domain.remote.RemoteSkillOption
import org.astravia.android.domain.remote.TranscriptAttachment

/** One picture or file the user attached to a prompt, held in memory until it is sent. */
class PromptAttachment(
    val kind: AttachmentKind,
    val name: String,
    val mimeType: String,
    val data: ByteArray,
    val id: String = newAttachmentId(),
) {
    /** Metadata repeated on every upload frame. */
    fun uploadFields(): JsonObject =
        buildJsonObject {
            put("kind", kind.wire)
            put("name", name)
            put("mimeType", mimeType)
        }

    fun toTranscript(): TranscriptAttachment = TranscriptAttachment(kind, name)

    override fun equals(other: Any?): Boolean =
        other is PromptAttachment &&
            other.id == id &&
            other.kind == kind &&
            other.name == name &&
            other.mimeType == mimeType &&
            other.data.contentEquals(data)

    override fun hashCode(): Int = id.hashCode()

    override fun toString(): String = "PromptAttachment(id=$id, kind=$kind, name=$name, bytes=${data.size})"

    private companion object {
        fun newAttachmentId(): String = "attachment-${Random.nextLong().toULong().toString(36)}"
    }
}

sealed class PromptAttachmentError : Exception() {
    data class TooLarge(val name: String) : PromptAttachmentError()

    data object TooMany : PromptAttachmentError()
}

/** Only the desktop retains the original paths, inline images and context. */
data class RecalledMaterials internal constructor(
    internal val id: String,
    val files: List<TranscriptAttachment>,
    val imageCount: Int,
    val contextCount: Int,
    val resourceCount: Int,
) {
    companion object {
        internal fun read(value: JsonElement): RecalledMaterials? {
            val obj = value as? JsonObject ?: return null
            fun count(key: String): Int? = (obj[key] as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull?.takeIf { it in 0..100 }
            fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
            val id = obj.text("id")?.takeIf { it.length in 1..256 } ?: return null
            val images = count("imageCount") ?: return null
            val context = count("contextCount") ?: return null
            val resources = count("resourceCount") ?: return null
            val items = obj["files"] as? JsonArray ?: return null
            if (items.size + images + context + resources !in 1..100) return null
            val files = items.map { raw ->
                val item = raw as? JsonObject ?: return null
                val name = item.text("name")?.takeIf { it.length in 1..256 && '/' !in it && '\\' !in it } ?: return null
                when (item.text("kind")) {
                    "file" -> TranscriptAttachment(AttachmentKind.File, name)
                    "image" -> TranscriptAttachment(AttachmentKind.Image, name)
                    "directory" -> TranscriptAttachment(AttachmentKind.File, "$name/")
                    else -> return null
                }
            }
            return RecalledMaterials(id, files, images, context, resources)
        }
    }
}

internal class RecalledDraftUnavailable : Exception()

/**
 * What the composer holds before sending: text, attachments and referenced skills,
 * within the limits the link can carry in one encrypted frame.
 */
data class PromptDraft(
    val text: String = "",
    val attachments: List<PromptAttachment> = emptyList(),
    /** In the order they were picked; at most one scene, as on the desktop. */
    val skills: List<SkillReference> = emptyList(),
    val references: List<ProjectReference> = emptyList(),
    val materials: RecalledMaterials? = null,
) {
    val trimmedText: String
        get() = text.trim()

    /** What goes to the desktop: the skill tokens, then the words. */
    val promptText: String
        get() = SkillTokens.prompt(skills, trimmedText)

    /**
     * A prompt needs words or a skill, which is often a whole instruction by itself;
     * attachments ride along with them.
     */
    val canSend: Boolean
        get() = trimmedText.isNotEmpty() || skills.isNotEmpty()

    val isPlainText: Boolean
        get() = materials == null && attachments.isEmpty() && skills.isEmpty() && references.isEmpty()

    val canStartGoal: Boolean
        get() = isPlainText && trimmedText.isNotEmpty() && trimmedText.length <= GoalAction.MAX_LENGTH

    val isEmpty: Boolean
        get() = trimmedText.isEmpty() && isPlainText

    fun toggleReference(entry: ProjectReference): PromptDraft = when {
        references.any { it.id == entry.id } -> copy(references = references.filterNot { it.id == entry.id })
        references.any { it.path == entry.path } -> copy(references = references.map { if (it.path == entry.path) entry else it })
        references.size < MAX_ATTACHMENTS -> copy(references = references + entry)
        else -> this
    }

    /** Adds a skill once. A prompt may name one scene, so a new scene replaces the old one. */
    fun addingSkill(skill: SkillReference): PromptDraft {
        if (skill in skills) return this
        val kept = if (skill.kind == RemoteSkillOption.Kind.Scene) skills.filterNot { it.kind == RemoteSkillOption.Kind.Scene } else skills
        return copy(skills = kept + skill)
    }

    fun removingSkill(id: String): PromptDraft = copy(skills = skills.filterNot { it.id == id })

    /** @throws PromptAttachmentError when the attachment cannot travel with this prompt. */
    fun adding(attachment: PromptAttachment): PromptDraft {
        if (attachments.size >= MAX_ATTACHMENTS) throw PromptAttachmentError.TooMany
        if (attachment.data.isEmpty() || attachment.data.size > MAX_ATTACHMENT_BYTES) {
            throw PromptAttachmentError.TooLarge(attachment.name)
        }
        return copy(attachments = attachments + attachment)
    }

    fun removing(id: String): PromptDraft = copy(attachments = attachments.filterNot { it.id == id })

    /**
     * Adds dictated words after what is already typed, with a space only where
     * Latin text would otherwise run together (Chinese needs none).
     */
    fun insertingDictation(dictated: String): PromptDraft {
        val words = dictated.trim()
        if (words.isEmpty()) return this
        val last = text.lastOrNull() ?: return copy(text = words)
        val first = words.first()
        val afterLatin = last.code < 128 && !last.isWhitespace()
        val startsWord = first.code < 128 && first.isLetterOrDigit()
        return copy(text = text + if (afterLatin && startsWord) " $words" else words)
    }

    companion object {
        /**
         * Per attachment, before base64. New desktops can accept multiple frames.
         */
        const val MAX_ATTACHMENT_BYTES = RemoteFileReader.MAX_FILE_BYTES
        const val MAX_ATTACHMENTS = 6
    }
}

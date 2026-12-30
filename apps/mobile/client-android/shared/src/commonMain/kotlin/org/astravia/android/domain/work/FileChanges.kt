package org.astravia.android.domain.work

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Rotated when attaching a desktop, including when the same computer is paired again. */
internal class FileEditOwner

/** A version is only meaningful on the computer, session and path that supplied it. */
class FileEditSnapshot internal constructor(
    private val owner: FileEditOwner,
    private val sessionId: String,
    val path: String,
    val version: String,
    val text: String,
) {
    internal fun belongsTo(computer: FileEditOwner, session: String): Boolean = computer === owner && session == sessionId
}

data class GitFileDiff(val path: String, val staged: String, val unstaged: String, val binary: Boolean, val truncated: Boolean)

/** Unlike viewing a link, editing is limited to a regular file relative to the session. The desktop checks the real path. */
internal object FileChanges {
    const val MAX_TEXT_BYTES = 128 * 1024
    private const val MAX_ENCODED_BYTES = 160 * 1024
    private const val MAX_DIFF_BYTES = 64 * 1024
    private val versionPattern = Regex("[0-9a-f]{64}")

    private fun relative(path: String): Boolean =
        path.isNotEmpty() && path.length <= 4096 && path.encodeToByteArray().size <= 4096 && '\uFFFD' !in path &&
            !path.startsWith('~') && ':' !in path && '\\' !in path && path.none { it.isISOControl() } &&
            path.split('/').none { it.isEmpty() || it == "." || it == ".." }

    fun editablePath(path: String): Boolean =
        relative(path) && path.split('/').none { it.startsWith('.') || it.startsWith('~') || it.endsWith('.') || it.endsWith(' ') }

    fun fitsEditor(bytes: ByteArray): Boolean {
        val hasBom = bytes.size >= 3 && bytes[0] == 0xef.toByte() && bytes[1] == 0xbb.toByte() && bytes[2] == 0xbf.toByte()
        return bytes.size <= MAX_TEXT_BYTES + (if (hasBom) 3 else 0) && 0.toByte() !in bytes
    }

    /** Android keyboards insert LF. Match CRLF-only sources without normalizing files with mixed endings. */
    private fun textForSave(draft: String, original: String): String {
        if ("\r\n" !in original) return draft
        val other = original.replace("\r\n", "")
        if ('\r' in other || '\n' in other) return draft
        return draft.replace("\r\n", "\n").replace("\n", "\r\n")
    }

    fun textIssue(text: String): FileViewError? {
        if (text.length > MAX_TEXT_BYTES) return FileViewError.TooLarge
        if ('\u0000' in text) return FileViewError.Forbidden
        val bytes = runCatching { text.encodeToByteArray(throwOnInvalidSequence = true) }.getOrNull()
            ?: return FileViewError.Forbidden
        // JSON quoting can push a tab- or quote-heavy file over the sealed data channel's budget.
        if (bytes.size > MAX_TEXT_BYTES || JsonPrimitive(text).toString().encodeToByteArray().size > MAX_ENCODED_BYTES) {
            return FileViewError.TooLarge
        }
        return null
    }

    fun editPayload(path: String): JsonObject {
        if (!editablePath(path)) throw FileViewException(FileViewError.Forbidden)
        return buildJsonObject { put("path", path) }
    }

    fun snapshot(value: JsonElement?, owner: FileEditOwner, sessionId: String, path: String): FileEditSnapshot {
        val text = (value as? JsonObject)?.string("text") ?: invalid()
        textIssue(text)?.let { throw FileViewException(it) }
        return FileEditSnapshot(owner, sessionId, path, version(value), text)
    }

    fun savePayload(owner: FileEditOwner, sessionId: String, snapshot: FileEditSnapshot, draft: String): JsonObject {
        if (!snapshot.belongsTo(owner, sessionId) || !editablePath(snapshot.path)) throw FileViewException(FileViewError.Forbidden)
        if (!versionPattern.matches(snapshot.version)) invalid()
        if (draft.length > MAX_TEXT_BYTES) throw FileViewException(FileViewError.TooLarge)
        val text = textForSave(draft, snapshot.text)
        textIssue(text)?.let { throw FileViewException(it) }
        return buildJsonObject {
            put("path", snapshot.path)
            put("version", snapshot.version)
            put("text", text)
        }
    }

    fun version(value: JsonElement?): String =
        (value as? JsonObject)?.string("version")?.takeIf(versionPattern::matches) ?: invalid()

    fun diffPayload(path: String): JsonObject {
        // The status list can include tracked dotfiles, including .gitignore.
        if (!relative(path)) throw FileViewException(FileViewError.Forbidden)
        return buildJsonObject { put("path", path) }
    }

    fun diff(value: JsonElement?, path: String): GitFileDiff {
        val obj = value as? JsonObject ?: invalid()
        if (obj.string("path") != path) invalid()
        fun section(name: String): String =
            obj.string(name)?.takeIf { it.length <= MAX_DIFF_BYTES && it.encodeToByteArray().size <= MAX_DIFF_BYTES } ?: invalid()
        return GitFileDiff(path, section("staged"), section("unstaged"), obj.flag("binary"), obj.flag("truncated"))
    }

    private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun JsonObject.flag(key: String): Boolean = (this[key] as? JsonPrimitive)?.takeUnless { it.isString }?.booleanOrNull ?: invalid()

    private fun invalid(): Nothing = throw FileViewException(FileViewError.Failed)
}

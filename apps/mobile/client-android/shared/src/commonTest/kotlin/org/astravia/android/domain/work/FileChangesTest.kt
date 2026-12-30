package org.astravia.android.domain.work

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

class FileChangesTest {
    @Test
    fun enforcesBothTextBudgetsAndRejectsMalformedOrBinaryText() {
        assertNull(FileChanges.textIssue("é".repeat(65_536)))
        assertEquals(FileViewError.TooLarge, FileChanges.textIssue("é".repeat(65_537)))
        assertNull(FileChanges.textIssue("\t".repeat(81_919)))
        assertEquals(FileViewError.TooLarge, FileChanges.textIssue("\t".repeat(81_920)))
        assertEquals(FileViewError.Forbidden, FileChanges.textIssue("a\u0000b"))
        assertEquals(FileViewError.Forbidden, FileChanges.textIssue("\uD800"))
        val text = "a".repeat(128 * 1024).encodeToByteArray()
        assertTrue(FileChanges.fitsEditor("\uFEFF".encodeToByteArray() + text))
        assertFalse(FileChanges.fitsEditor("foo".encodeToByteArray() + text))
    }

    @Test
    fun requiresAProjectFileAndTheExactSnapshotOwner() {
        for (bad in listOf("", "/x", "~/a", "C:\\x", "a/../b", ".env", "src/.hidden/a", "file:///tmp/x", "src\\..\\x", "x\r", "foo.txt.", "a/tilde ", "a/~b", "é".repeat(2049))) {
            assertFalse(FileChanges.editablePath(bad))
            assertTrue(runCatching { FileChanges.editPayload(bad) }.isFailure)
        }
        val owner = FileEditOwner()
        val path = "src/空 白.txt"
        val value = buildJsonObject { put("text", ""); put("version", "0".repeat(64)) }
        val snapshot = FileChanges.snapshot(value, owner, "s", path)
        assertEquals("", snapshot.text)
        assertTrue(runCatching { FileChanges.savePayload(FileEditOwner(), "s", snapshot, "x") }.isFailure)
        assertTrue(runCatching { FileChanges.savePayload(owner, "other", snapshot, "x") }.isFailure)
        assertEquals(JsonPrimitive(" \r\n "), FileChanges.savePayload(owner, "s", snapshot, " \r\n ")["text"])
        val crlf = FileEditSnapshot(owner, "s", path, snapshot.version, "x\r\n")
        assertEquals(JsonPrimitive("a\r\nb\r\n"), FileChanges.savePayload(owner, "s", crlf, "a\nb\r\n")["text"])
        val mixed = FileEditSnapshot(owner, "s", path, snapshot.version, "x\r\ny\n")
        assertEquals(JsonPrimitive("a\nb\r\n"), FileChanges.savePayload(owner, "s", mixed, "a\nb\r\n")["text"])
        for (wrong in listOf("a".repeat(63), "A".repeat(64), "g".repeat(64))) {
            val result = buildJsonObject { put("text", "x"); put("version", wrong) }
            assertTrue(runCatching { FileChanges.snapshot(result, owner, "s", path) }.isFailure)
        }
    }

    @Test
    fun gitDiffChecksThePathAndBoundsEachSection() {
        fun result(text: String) = buildJsonObject {
            put("path", ".gitignore")
            put("staged", "")
            put("unstaged", text)
            put("binary", false)
            put("truncated", false)
        }
        assertEquals("", FileChanges.diff(result(""), ".gitignore").unstaged)
        assertEquals("+added\n", FileChanges.diff(result("+added\n"), ".gitignore").unstaged)
        assertTrue(runCatching { FileChanges.diff(result("x"), "other") }.isFailure)
        assertTrue(runCatching { FileChanges.diff(result("é".repeat(32_769)), ".gitignore") }.isFailure)
        assertTrue(runCatching { FileChanges.diffPayload("../x") }.isFailure)
    }
}

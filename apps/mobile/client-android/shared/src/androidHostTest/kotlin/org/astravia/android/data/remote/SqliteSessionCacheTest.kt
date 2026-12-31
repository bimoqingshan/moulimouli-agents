package org.astravia.android.data.remote

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import org.astravia.android.domain.remote.AssistantTurn
import org.astravia.android.domain.remote.ToolCard
import org.astravia.android.domain.remote.ToolCardStatus
import org.astravia.android.domain.remote.TranscriptAttachment
import org.astravia.android.domain.remote.TranscriptAttachmentKind
import org.astravia.android.domain.remote.TranscriptItem
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

class SqliteSessionCacheTest {
    private val file = File.createTempFile("astravia-cache", ".sqlite").also { it.delete() }

    @AfterTest
    fun cleanUp() {
        file.delete()
    }

    @Test
    fun behavesLikeTheMemoryCacheAndSurvivesReopening() {
        SqliteSessionCache(BundledSQLiteDriver(), file.path).also(SessionCacheContract::exercise).close()

        val turn = AssistantTurn("a", "**hi**", "", listOf(ToolCard("t", "bash", ToolCardStatus.Done)), streaming = false, at = 3)
        SqliteSessionCache(BundledSQLiteDriver(), file.path).apply {
            saveTranscript("d2", "s2", listOf(TranscriptItem.Assistant(turn)))
            close()
        }
        val reopened = SqliteSessionCache(BundledSQLiteDriver(), file.path)
        assertEquals("会话 2", reopened.loadSessions("d2").first().title)
        assertEquals(listOf<TranscriptItem>(TranscriptItem.Assistant(turn)), reopened.loadTranscript("d2", "s2"))
        reopened.close()
    }

    @Test
    fun reopensLegacyFilesAndPersistsInlineImagesDirectoriesAndReferences() {
        val driver = BundledSQLiteDriver()
        SqliteSessionCache(driver, file.path).apply {
            saveSessions("d", listOf(SessionCacheContract.session(1)))
            close()
        }
        val old = """[{"type":"user","id":"u","text":"read","at":1,"attachments":[{"kind":"file","name":"a.txt"},{"kind":"image","name":"p.jpg"}]}]"""
        driver.open(file.path).use { it.execSQL("INSERT INTO transcripts VALUES ('d', 's1', '$old')") }
        val original = TranscriptItem.User("u", "read", 1, listOf(
            TranscriptAttachment(TranscriptAttachmentKind.File, "a.txt"),
            TranscriptAttachment(TranscriptAttachmentKind.Image, "p.jpg"),
        ))
        val shared = TranscriptItem.User("new", "", 2, listOf(
            TranscriptAttachment(TranscriptAttachmentKind.Image, ""),
            TranscriptAttachment(TranscriptAttachmentKind.Directory, "docs"),
            TranscriptAttachment(TranscriptAttachmentKind.Reference, "ref.md"),
        ))
        SqliteSessionCache(driver, file.path).apply {
            assertEquals(listOf<TranscriptItem>(original), loadTranscript("d", "s1"))
            saveTranscript("d", "s1", listOf(original, shared))
            close()
        }
        SqliteSessionCache(driver, file.path).apply {
            assertEquals(listOf<TranscriptItem>(original, shared), loadTranscript("d", "s1"))
            close()
        }
    }

    @Test
    fun aDatabaseThatCannotOpenLeavesTheCacheEmpty() {
        val cache = SqliteSessionCache(BundledSQLiteDriver(), File(file.parentFile, "missing-dir/x/cache.sqlite").path)
        cache.saveSessions("d1", listOf(SessionCacheContract.session(1)))
        assertEquals(emptyList(), cache.loadSessions("d1"))
    }
}

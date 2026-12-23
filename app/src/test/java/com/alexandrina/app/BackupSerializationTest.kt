package com.alexandrina.app

import com.alexandrina.app.backup.AlexandrinaBackupPayload
import com.alexandrina.app.backup.BackupManager
import com.alexandrina.app.backup.BookProgressBackup
import com.alexandrina.app.backup.BookmarkBackup
import com.alexandrina.app.data.db.BookEntity
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class BackupSerializationTest {
    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }

    @Test
    fun roundTripsBackupPayloadJson() {
        val original = AlexandrinaBackupPayload(
            version = 1,
            exportedAt = 1700000000000L,
            books = listOf(
                BookProgressBackup(
                    id = "abc123",
                    fileName = "noches_blancas.epub",
                    fileSize = 123456L,
                    title = "Noches blancas",
                    currentChapterIndex = 2,
                    currentSentenceIndex = 14,
                    currentAudioPositionMs = 0L,
                    progressPercent = 58.5f,
                    listenedSeconds = 1800L,
                    lastOpenedAt = 1700000000000L
                )
            )
        )
        val encoded = json.encodeToString(original)
        val decoded = json.decodeFromString<AlexandrinaBackupPayload>(encoded)
        assertEquals(1, decoded.books.size)
        assertEquals(58.5f, decoded.books[0].progressPercent, 0.01f)
        assertEquals("noches_blancas.epub", decoded.books[0].fileName)
    }

    @Test
    fun matchesPortableBookByFilenameAndSizeWhenIdDiffers() {
        val local = listOf(
            BookEntity(
                id = "new_uri_hash",
                sourceUri = "content://new/path",
                fileName = "Noches_Blancas.epub",
                relativePath = "Libros/Noches_Blancas.epub",
                fileSize = 123456L,
                title = "Noches blancas",
                author = "Dostoievski",
                format = "EPUB"
            )
        )
        val matched = BackupManager.matchBook(
            localBooks = local,
            id = "old_id",
            fileName = "noches_blancas.epub",
            fileSize = 123456L,
            title = "Noches blancas"
        )
        assertNotNull(matched)
        assertEquals("new_uri_hash", matched?.id)
    }

    @Test
    fun roundTripsHighlightFieldsAndDefaultsLegacyBookmarks() {
        val modern = BookmarkBackup(
            id = "bm_1",
            bookId = "book_1",
            bookTitle = "Noches blancas",
            chapterIndex = 1,
            chapterTitle = "Noche primera",
            sentenceIndex = 4,
            audioPositionMs = 0L,
            quote = "un cielo sereno y estrellado",
            note = "Imagen evocadora",
            colorTag = "WINE",
            progressPercent = 25f,
            createdAt = 1700000000000L,
            paragraphIndex = 3,
            startOffset = 10,
            endOffset = 28,
            entryType = "HIGHLIGHT"
        )
        val encoded = json.encodeToString(modern)
        val decodedModern = json.decodeFromString<BookmarkBackup>(encoded)
        assertEquals(3, decodedModern.paragraphIndex)
        assertEquals(10, decodedModern.startOffset)
        assertEquals(28, decodedModern.endOffset)
        assertEquals("HIGHLIGHT", decodedModern.entryType)

        val legacyJson = """
            {
              "id": "bm_legacy",
              "bookId": "book_1",
              "bookTitle": "Noches blancas",
              "chapterIndex": 0,
              "chapterTitle": "Inicio",
              "sentenceIndex": 2,
              "audioPositionMs": 0,
              "quote": "Frase guardada en v1",
              "note": "",
              "colorTag": "WINE",
              "progressPercent": 10.0,
              "createdAt": 1690000000000
            }
        """.trimIndent()
        val decodedLegacy = json.decodeFromString<BookmarkBackup>(legacyJson)
        assertEquals(-1, decodedLegacy.paragraphIndex)
        assertEquals(-1, decodedLegacy.startOffset)
        assertEquals(-1, decodedLegacy.endOffset)
        assertEquals("BOOKMARK", decodedLegacy.entryType)
    }
}

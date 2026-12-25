package com.alexandrina.app

import com.alexandrina.app.backup.AlexandrinaBackupPayload
import com.alexandrina.app.backup.BackupManager
import com.alexandrina.app.backup.BookProgressBackup
import com.alexandrina.app.backup.BookmarkBackup
import com.alexandrina.app.backup.CommunityExchangeBackup
import com.alexandrina.app.backup.DedicationBackup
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

    @Test
    fun roundTripsV130RatingsDedicationsAndCommunityExchangesWithLegacyDefaults() {
        val payload = AlexandrinaBackupPayload(
            version = 2,
            exportedAt = 1735000000000L,
            books = listOf(
                BookProgressBackup(
                    id = "bk_1",
                    fileName = "borges.epub",
                    fileSize = 55000L,
                    title = "Ficciones",
                    currentChapterIndex = 1,
                    currentSentenceIndex = 4,
                    currentAudioPositionMs = 0L,
                    progressPercent = 100f,
                    listenedSeconds = 4000L,
                    lastOpenedAt = 1735000000000L,
                    rating = 5
                )
            ),
            dedications = listOf(
                DedicationBackup(
                    id = "ded_1",
                    bookId = "bk_1",
                    senderAlias = "Ana",
                    recipientAlias = "Luis",
                    message = "El conocimiento florece compartido.",
                    treeRating = 5,
                    createdAt = 1735000000000L,
                    orderIndex = 0
                )
            ),
            communityExchanges = listOf(
                CommunityExchangeBackup(
                    id = "ex_1",
                    kind = "OFFER",
                    bookTitle = "Ficciones",
                    bookAuthor = "Jorge Luis Borges",
                    preferredFormat = "EPUB",
                    treeRating = 5,
                    readerAlias = "Ana",
                    isMine = true
                )
            )
        )
        val encoded = json.encodeToString(payload)
        val decoded = json.decodeFromString<AlexandrinaBackupPayload>(encoded)
        assertEquals(5, decoded.books[0].rating)
        assertEquals(1, decoded.dedications.size)
        assertEquals("Ana", decoded.dedications[0].senderAlias)
        assertEquals(1, decoded.communityExchanges.size)
        assertEquals("OFFER", decoded.communityExchanges[0].kind)

        // Verify v1.2 payload without rating/dedications/exchanges decodes seamlessly
        val legacyV12 = """{"version":1,"exportedAt":1700000000000,"books":[{"id":"old","fileName":"a.epub","fileSize":10,"title":"A","currentChapterIndex":0,"currentSentenceIndex":0,"currentAudioPositionMs":0,"progressPercent":12.0,"listenedSeconds":30,"lastOpenedAt":1700000000000}]}"""
        val decodedOld = json.decodeFromString<AlexandrinaBackupPayload>(legacyV12)
        assertEquals(0, decodedOld.books[0].rating)
        assertEquals(0, decodedOld.dedications.size)
        assertEquals(0, decodedOld.communityExchanges.size)
    }
}

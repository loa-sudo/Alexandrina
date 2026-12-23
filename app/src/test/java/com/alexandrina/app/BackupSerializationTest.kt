package com.alexandrina.app

import com.alexandrina.app.backup.AlexandrinaBackupPayload
import com.alexandrina.app.backup.BackupManager
import com.alexandrina.app.backup.BookProgressBackup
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
}

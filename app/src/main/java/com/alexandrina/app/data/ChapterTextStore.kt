package com.alexandrina.app.data

import android.content.Context
import com.alexandrina.app.data.db.AlexandrinaDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Off-SQLite chapter text storage.
 *
 * Keeping large book texts in individual UTF-8 files under filesDir/chapters/<bookId>/
 * eliminates SQLite CursorWindow (>2 MB) crashes, reduces GC churn, and keeps list queries
 * in Room instantaneous and memory-light.
 */
object ChapterTextStore {
    private val json = Json { ignoreUnknownKeys = true }

    private fun bookDir(context: Context, bookId: String): File {
        return File(context.filesDir, "chapters/$bookId")
    }

    fun chapterFile(context: Context, bookId: String, chapterIndex: Int): File {
        return File(bookDir(context, bookId), "ch_$chapterIndex.json")
    }

    fun writeChapterParagraphs(
        context: Context,
        bookId: String,
        chapterIndex: Int,
        paragraphs: List<String>
    ) {
        val dir = bookDir(context, bookId)
        if (!dir.exists()) dir.mkdirs()
        val target = File(dir, "ch_$chapterIndex.json")
        val tmp = File(dir, "ch_${chapterIndex}.json.tmp")
        tmp.writeText(json.encodeToString(paragraphs), Charsets.UTF_8)
        if (target.exists()) target.delete()
        if (!tmp.renameTo(target)) {
            target.writeText(json.encodeToString(paragraphs), Charsets.UTF_8)
            tmp.delete()
        }
    }

    suspend fun readChapterParagraphs(
        context: Context,
        db: AlexandrinaDatabase,
        bookId: String,
        chapterIndex: Int
    ): List<String> = withContext(Dispatchers.IO) {
        val file = chapterFile(context, bookId, chapterIndex)
        if (file.exists() && file.length() > 0L) {
            return@withContext runCatching {
                json.decodeFromString<List<String>>(file.readText(Charsets.UTF_8))
            }.getOrDefault(emptyList())
        }

        // Legacy v1 migration fallback: read from SQLite column once and spill to disk
        val legacyJson = runCatching {
            db.chapterDao().getParagraphsJson(bookId, chapterIndex)
        }.getOrNull()

        if (!legacyJson.isNullOrBlank()) {
            val parsed = runCatching {
                json.decodeFromString<List<String>>(legacyJson)
            }.getOrDefault(emptyList())
            if (parsed.isNotEmpty()) {
                runCatching {
                    writeChapterParagraphs(context, bookId, chapterIndex, parsed)
                    db.chapterDao().clearParagraphsJson(bookId, chapterIndex)
                }
            }
            return@withContext parsed
        }
        emptyList()
    }

    fun deleteBookChapters(context: Context, bookId: String) {
        runCatching {
            val dir = bookDir(context, bookId)
            if (dir.exists()) dir.deleteRecursively()
        }
    }
}

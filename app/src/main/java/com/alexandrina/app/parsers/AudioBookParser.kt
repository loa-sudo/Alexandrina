package com.alexandrina.app.parsers

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import java.io.File
import java.io.FileOutputStream

object AudioBookParser {
    private const val VIRTUAL_CHAPTER_MS = 15L * 60L * 1000L // 15 min chunks for long audiobooks

    fun parseFromUri(
        context: Context,
        uri: Uri,
        fileName: String,
        coverOutputDir: File,
        bookId: String
    ): ParsedBook {
        val fallbackTitle = fileName.substringBeforeLast('.').replace(Regex("[_-]+"), " ").trim()
            .ifEmpty { "Audiolibro" }
        var title = fallbackTitle
        var author = "Audiolibro local"
        var durationMs = 0L
        var coverPath: String? = null

        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                ?.trim()?.takeIf { it.isNotEmpty() }?.let { title = it }
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                ?.trim()?.takeIf { it.isNotEmpty() }?.let { author = it }
                ?: retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)
                    ?.trim()?.takeIf { it.isNotEmpty() }?.let { author = it }
            durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L

            retriever.embeddedPicture?.let { bytes ->
                val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                if (bmp != null) {
                    coverOutputDir.mkdirs()
                    val file = File(coverOutputDir, "$bookId.jpg")
                    val maxW = 480
                    val scaled = if (bmp.width > maxW) {
                        val h = ((bmp.height.toFloat() / bmp.width.toFloat()) * maxW).toInt().coerceAtLeast(1)
                        Bitmap.createScaledBitmap(bmp, maxW, h, true).also { if (it != bmp) bmp.recycle() }
                    } else bmp
                    FileOutputStream(file).use { scaled.compress(Bitmap.CompressFormat.JPEG, 82, it) }
                    scaled.recycle()
                    coverPath = file.absolutePath
                }
            }
        } catch (_: Exception) {
            // Keep safe fallbacks
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {
            }
        }

        val chapters = if (durationMs > 20L * 60L * 1000L) {
            val list = mutableListOf<ParsedChapter>()
            var start = 0L
            var idx = 1
            while (start < durationMs) {
                val end = (start + VIRTUAL_CHAPTER_MS).coerceAtMost(durationMs)
                list.add(
                    ParsedChapter(
                        title = "Parte $idx (${SentenceSegmenter.formatClock(start)}–${SentenceSegmenter.formatClock(end)})",
                        paragraphs = emptyList(),
                        audioStartMs = start,
                        audioEndMs = end
                    )
                )
                start = end
                idx++
            }
            list
        } else {
            listOf(
                ParsedChapter(
                    title = "Pista completa",
                    paragraphs = emptyList(),
                    audioStartMs = 0L,
                    audioEndMs = durationMs
                )
            )
        }

        val albumDesc = runCatching {
            val r = MediaMetadataRetriever()
            try {
                r.setDataSource(context, uri)
                val album = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)?.trim().orEmpty()
                val genre = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE)?.trim().orEmpty()
                listOfNotNull(
                    album.takeIf { it.isNotEmpty() && !it.equals(title, ignoreCase = true) }?.let { "Álbum: $it" },
                    genre.takeIf { it.isNotEmpty() }?.let { "Género: $it" }
                ).joinToString(" · ")
            } finally {
                runCatching { r.release() }
            }
        }.getOrDefault("")

        return ParsedBook(
            title = title,
            author = author,
            language = "es",
            coverPath = coverPath,
            audioDurationMs = durationMs,
            chapters = chapters,
            description = albumDesc
        )
    }
}

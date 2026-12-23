package com.alexandrina.app.parsers

import android.content.Context
import android.net.Uri
import com.alexandrina.app.data.ChapterTextStore
import com.alexandrina.app.data.db.BookEntity
import com.alexandrina.app.data.db.ChapterEntity
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import kotlin.math.abs

object BookImportEngine {
    val SUPPORTED_EXTENSIONS = setOf(
        "pdf", "epub", "docx", "fb2", "txt", "md", "markdown", "html", "htm",
        "mp3", "m4a", "m4b", "wav", "ogg", "aac", "flac"
    )

    fun detectFormat(fileName: String): String? {
        val lower = fileName.lowercase()
        return when {
            lower.endsWith(".pdf") -> "PDF"
            lower.endsWith(".epub") -> "EPUB"
            lower.endsWith(".docx") -> "DOCX"
            lower.endsWith(".fb2") || lower.endsWith(".fb2.zip") -> "FB2"
            lower.endsWith(".txt") -> "TXT"
            lower.endsWith(".md") || lower.endsWith(".markdown") -> "MD"
            lower.endsWith(".html") || lower.endsWith(".htm") -> "HTML"
            Regex("\\.(mp3|m4a|m4b|wav|ogg|aac|flac)$").containsMatchIn(lower) -> "AUDIO"
            else -> null
        }
    }

    fun deterministicBookId(relativePath: String, fileSize: Long): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("${relativePath.lowercase()}|$fileSize".toByteArray(Charsets.UTF_8))
        return digest.take(12).joinToString("") { "%02x".format(it) }
    }

    fun coversDir(context: Context): File = File(context.filesDir, "covers").apply { mkdirs() }

    fun copyUriToTemp(context: Context, uri: Uri, suffix: String): File {
        val tmp = File(context.cacheDir, "parse_${System.nanoTime()}.$suffix")
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(tmp).use { output ->
                input.copyTo(output)
            }
        } ?: throw IllegalArgumentException("No se pudo leer el archivo seleccionado")
        return tmp
    }

    fun parseFullBook(
        context: Context,
        book: BookEntity,
        onProgress: (String) -> Unit = {}
    ): Pair<BookEntity, List<ChapterEntity>> {
        val uri = Uri.parse(book.sourceUri)
        val outDir = coversDir(context)
        val parsed = when (book.format) {
            "AUDIO" -> AudioBookParser.parseFromUri(context, uri, book.fileName, outDir, book.id)
            "PDF" -> PdfBookParser.parseFromUri(context, uri, book.fileName, outDir, book.id, onProgress)
            "EPUB" -> {
                val tmp = copyUriToTemp(context, uri, "epub")
                try {
                    EpubBookParser.parseFromFile(tmp, outDir, book.id)
                } finally {
                    tmp.delete()
                }
            }
            "DOCX" -> {
                val tmp = copyUriToTemp(context, uri, "docx")
                try {
                    DocumentTextParsers.parseDocxFromFile(tmp, book.fileName)
                } finally {
                    tmp.delete()
                }
            }
            "FB2" -> {
                val text = context.contentResolver.openInputStream(uri)
                    ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                    ?: throw IllegalArgumentException("No se pudo leer el archivo FB2")
                DocumentTextParsers.parseFb2(text, book.fileName, outDir, book.id)
            }
            "HTML" -> {
                val text = context.contentResolver.openInputStream(uri)
                    ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                    ?: throw IllegalArgumentException("No se pudo leer el archivo HTML")
                DocumentTextParsers.parseHtml(text, book.fileName)
            }
            else -> {
                val text = context.contentResolver.openInputStream(uri)
                    ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                    ?: throw IllegalArgumentException("No se pudo leer el archivo de texto")
                DocumentTextParsers.parsePlainText(text, book.fileName)
            }
        }

        var totalWords = 0
        val chapters = parsed.chapters.mapIndexed { idx, ch ->
            val spans = SentenceSegmenter.buildChapterSpans(ch.paragraphs)
            val wc = ch.paragraphs.sumOf { SentenceSegmenter.countWords(it) }
            totalWords += wc
            ChapterTextStore.writeChapterParagraphs(context, book.id, idx, ch.paragraphs)
            ChapterEntity(
                bookId = book.id,
                chapterIndex = idx,
                title = ch.title,
                paragraphsJson = "",
                wordCount = wc,
                sentenceCount = spans.size.coerceAtLeast(1),
                lastSentenceIndex = 0,
                progress = 0f,
                completed = false,
                audioStartMs = ch.audioStartMs,
                audioEndMs = ch.audioEndMs
            )
        }

        val updatedBook = book.copy(
            title = parsed.title.ifBlank { book.title },
            author = parsed.author.ifBlank { book.author },
            language = parsed.language,
            coverPath = parsed.coverPath ?: book.coverPath,
            description = parsed.description.ifBlank { book.description },
            totalChapters = chapters.size.coerceAtLeast(1),
            totalWords = totalWords,
            audioDurationMs = parsed.audioDurationMs,
            isParsed = true,
            isMissingFile = false,
            coverSeed = abs(parsed.title.hashCode()) % 6
        )
        return updatedBook to chapters
    }

    fun extractLightMetadata(
        context: Context,
        uri: Uri,
        fileName: String,
        format: String,
        bookId: String
    ): LightBookMeta {
        val outDir = coversDir(context)
        val fallbackTitle = fileName.substringBeforeLast('.').replace(Regex("[_-]+"), " ").trim()
        return when (format) {
            "EPUB" -> {
                val tmp = runCatching { copyUriToTemp(context, uri, "epub") }.getOrNull()
                if (tmp != null) {
                    try {
                        EpubBookParser.extractMetadataFast(tmp, outDir, bookId)
                    } finally {
                        tmp.delete()
                    }
                } else {
                    LightBookMeta(fallbackTitle, "Autor desconocido", null, "")
                }
            }
            "PDF" -> {
                val cover = PdfBookParser.extractCoverBitmap(context, uri, outDir, bookId)
                LightBookMeta(fallbackTitle, "Documento PDF", cover, "")
            }
            "AUDIO" -> {
                val parsed = runCatching { AudioBookParser.parseFromUri(context, uri, fileName, outDir, bookId) }.getOrNull()
                if (parsed != null) LightBookMeta(parsed.title, parsed.author, parsed.coverPath, parsed.description)
                else LightBookMeta(fallbackTitle, "Audiolibro local", null, "")
            }
            else -> LightBookMeta(fallbackTitle, "Documento local", null, "")
        }
    }
}

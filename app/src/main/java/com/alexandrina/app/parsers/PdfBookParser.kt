package com.alexandrina.app.parsers

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.min

object PdfBookParser {
    private val chapterHeadingRegex = Regex(
        "^(?:cap[ií]tulo|chapter|parte|part|pr[oó]logo|prologue|ep[ií]logo|epilogue|introducci[oó]n|prefacio|secci[oó]n|libro)\\s*(?:[IVXLCDM0-9]+|uno|dos|tres|cuatro|cinco|seis|siete|ocho|nueve|diez)?(?:[\\s.:—-].*)?$",
        RegexOption.IGNORE_CASE
    )

    fun extractCoverBitmap(context: Context, uri: Uri, coverOutputDir: File, bookId: String): String? {
        return try {
            val pfd = context.contentResolver.openFileDescriptor(uri, "r") ?: return null
            pfd.use {
                val renderer = PdfRenderer(it)
                renderer.use { r ->
                    if (r.pageCount <= 0) return null
                    val page = r.openPage(0)
                    page.use { pg ->
                        val maxW = 480
                        val scale = maxW.toFloat() / max(1, pg.width).toFloat()
                        val targetW = maxW
                        val targetH = (pg.height * scale).toInt().coerceAtLeast(1)
                        val bitmap = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                        bitmap.eraseColor(Color.WHITE)
                        pg.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        coverOutputDir.mkdirs()
                        val out = File(coverOutputDir, "$bookId.jpg")
                        FileOutputStream(out).use { fos ->
                            bitmap.compress(Bitmap.CompressFormat.JPEG, 82, fos)
                        }
                        bitmap.recycle()
                        out.absolutePath
                    }
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    fun parseFromUri(
        context: Context,
        uri: Uri,
        fileName: String,
        coverOutputDir: File,
        bookId: String,
        onProgress: (String) -> Unit = {}
    ): ParsedBook {
        val coverPath = extractCoverBitmap(context, uri, coverOutputDir, bookId)
        val input = context.contentResolver.openInputStream(uri)
            ?: throw IllegalArgumentException("No se pudo abrir el archivo PDF")

        input.use { stream ->
            PDDocument.load(stream).use { doc ->
                val info = doc.documentInformation
                val fallbackTitle = fileName.removeSuffix(".pdf").removeSuffix(".PDF")
                    .replace(Regex("[_-]+"), " ").trim()
                val title = info?.title?.trim()?.takeIf { it.length > 1 }
                    ?: fallbackTitle.ifEmpty { "Documento PDF" }
                val author = info?.author?.trim()?.takeIf { it.length > 1 }
                    ?: "Autor desconocido"
                val numPages = doc.numberOfPages
                if (numPages <= 0) {
                    throw IllegalArgumentException("El PDF no contiene páginas")
                }

                // Attempt PDF outline bookmarks for true chapters
                val outlineEntries = collectOutline(doc)
                val chapters = mutableListOf<ParsedChapter>()
                val stripper = PDFTextStripper().apply {
                    sortByPosition = true
                }

                if (outlineEntries.size >= 2) {
                    for (i in outlineEntries.indices) {
                        val (chTitle, startPage) = outlineEntries[i]
                        val endPage = if (i + 1 < outlineEntries.size) {
                            max(startPage, outlineEntries[i + 1].second - 1)
                        } else {
                            numPages
                        }
                        onProgress("Extrayendo «$chTitle»…")
                        stripper.startPage = startPage.coerceIn(1, numPages)
                        stripper.endPage = endPage.coerceIn(stripper.startPage, numPages)
                        val paras = textToParagraphs(stripper.getText(doc))
                        if (paras.isNotEmpty()) {
                            chapters.add(ParsedChapter(title = chTitle.take(120), paragraphs = paras))
                        }
                    }
                }

                if (chapters.isEmpty()) {
                    // Extract pages in batches to detect headings or split evenly
                    val pageBatches = mutableListOf<List<String>>()
                    val step = if (numPages > 12) 10 else numPages
                    var p = 1
                    while (p <= numPages) {
                        val end = min(numPages, p + step - 1)
                        onProgress("Procesando páginas $p–$end de $numPages…")
                        stripper.startPage = p
                        stripper.endPage = end
                        val paras = textToParagraphs(stripper.getText(doc))
                        if (numPages <= 12) {
                            // Try heading split on short PDFs
                            chapters.addAll(splitByHeadings(paras))
                        } else {
                            pageBatches.add(paras)
                            if (paras.isNotEmpty()) {
                                chapters.add(
                                    ParsedChapter(
                                        title = "Sección ${chapters.size + 1} (págs. $p–$end)",
                                        paragraphs = paras
                                    )
                                )
                            }
                        }
                        p += step
                    }
                }

                val totalWords = chapters.sumOf { ch -> ch.paragraphs.sumOf { SentenceSegmenter.countWords(it) } }
                if (totalWords < 8) {
                    throw IllegalArgumentException(
                        "Este PDF parece ser un escaneo de imágenes sin texto seleccionable."
                    )
                }

                val subjectDesc = info?.subject?.trim()?.takeIf { it.length > 20 }.orEmpty()
                return ParsedBook(
                    title = title,
                    author = author,
                    language = "es",
                    coverPath = coverPath,
                    chapters = chapters,
                    description = subjectDesc.ifBlank { SentenceSegmenter.buildFallbackSynopsis(chapters) }
                )
            }
        }
    }

    private fun collectOutline(doc: PDDocument): List<Pair<String, Int>> {
        val root = doc.documentCatalog?.documentOutline ?: return emptyList()
        val entries = mutableListOf<Pair<String, Int>>()
        var current: PDOutlineItem? = root.firstChild
        while (current != null) {
            try {
                val title = current.title?.replace(Regex("\\s+"), " ")?.trim()
                val page = current.findDestinationPage(doc)
                if (!title.isNullOrBlank() && page != null) {
                    val idx = doc.pages.indexOf(page)
                    if (idx >= 0) entries.add(title to (idx + 1))
                }
            } catch (_: Exception) {
                // Skip invalid outline destination
            }
            current = current.nextSibling
        }
        entries.sortBy { it.second }
        val dedup = mutableListOf<Pair<String, Int>>()
        for (e in entries) {
            if (dedup.isEmpty() || dedup.last().second != e.second) {
                dedup.add(e)
            }
        }
        return dedup
    }

    private fun textToParagraphs(raw: String): List<String> {
        val lines = SentenceSegmenter.cleanText(raw).split('\n')
        val paragraphs = mutableListOf<String>()
        val buf = StringBuilder()

        fun flush() {
            val clean = buf.toString().replace(Regex("\\s+"), " ").trim()
            if (clean.isNotEmpty() && !clean.matches(Regex("^\\d{1,4}$"))) {
                paragraphs.add(clean)
            }
            buf.clear()
        }

        for (rawLine in lines) {
            val line = rawLine.trim()
            if (line.isEmpty()) {
                flush()
                continue
            }
            if (line.matches(Regex("^\\d{1,4}$"))) continue
            if (chapterHeadingRegex.matches(line) && line.length < 110) {
                flush()
                paragraphs.add(line)
                continue
            }
            if (buf.isEmpty()) {
                buf.append(line)
            } else if (buf.endsWith("-") && line.first().isLowerCase()) {
                buf.deleteCharAt(buf.length - 1)
                buf.append(line)
            } else {
                buf.append(' ').append(line)
            }
        }
        flush()
        return paragraphs
    }

    private fun splitByHeadings(paragraphs: List<String>): List<ParsedChapter> {
        val chapters = mutableListOf<ParsedChapter>()
        var currentTitle = "Inicio"
        val current = mutableListOf<String>()
        for (p in paragraphs) {
            if (chapterHeadingRegex.matches(p) && p.length < 110 && current.size >= 2) {
                chapters.add(ParsedChapter(currentTitle, current.toList()))
                current.clear()
                currentTitle = p
                current.add(p)
            } else {
                current.add(p)
            }
        }
        if (current.isNotEmpty()) {
            chapters.add(ParsedChapter(currentTitle, current.toList()))
        }
        return chapters
    }
}

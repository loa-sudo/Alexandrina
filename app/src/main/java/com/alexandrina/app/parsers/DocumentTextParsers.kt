package com.alexandrina.app.parsers

import android.util.Xml
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.FileOutputStream
import java.util.Base64
import java.util.zip.ZipFile

object DocumentTextParsers {
    private val headingRegex = Regex(
        "^(?:#{1,3}\\s+.+|(?:cap[ií]tulo|chapter|parte|part|pr[oó]logo|prologue|ep[ií]logo|epilogue|introducci[oó]n|prefacio|secci[oó]n|libro)\\s*(?:[IVXLCDM0-9]+|uno|dos|tres|cuatro|cinco|seis|siete|ocho|nueve|diez)?(?:[\\s.:—-].*)?)$",
        RegexOption.IGNORE_CASE
    )

    fun parsePlainText(rawText: String, fileName: String): ParsedBook {
        val fallbackTitle = fileName.substringBeforeLast('.').replace(Regex("[_-]+"), " ").trim()
            .ifEmpty { "Documento de texto" }
        val chapters = splitPlainTextIntoChapters(rawText, fallbackTitle)
        if (chapters.isEmpty()) {
            throw IllegalArgumentException("El archivo de texto está vacío")
        }
        return ParsedBook(
            title = fallbackTitle,
            author = "Documento local",
            language = "es",
            chapters = chapters,
            description = SentenceSegmenter.buildFallbackSynopsis(chapters)
        )
    }

    fun splitPlainTextIntoChapters(rawText: String, fallbackTitle: String): List<ParsedChapter> {
        val rawLines = SentenceSegmenter.cleanText(rawText).split('\n')
        val blocks = mutableListOf<String>()
        val paraBuf = StringBuilder()

        fun flushPara() {
            val cleaned = paraBuf.toString().replace(Regex("\\s+"), " ").trim()
            if (cleaned.isNotEmpty()) blocks.add(cleaned)
            paraBuf.clear()
        }

        for (rawLine in rawLines) {
            val line = rawLine.trim()
            if (line.isEmpty()) {
                flushPara()
                continue
            }
            val isHeadingLine = (line.startsWith("#") && Regex("^#{1,3}\\s+").containsMatchIn(line)) ||
                (headingRegex.matches(line) && line.length < 110)
            if (isHeadingLine) {
                flushPara()
                blocks.add(line)
            } else {
                if (paraBuf.isNotEmpty()) paraBuf.append(' ')
                paraBuf.append(line)
            }
        }
        flushPara()

        if (blocks.isEmpty()) return emptyList()

        val chapters = mutableListOf<ParsedChapter>()
        var currentTitle = "Capítulo 1"
        val currentParas = mutableListOf<String>()

        for (block in blocks) {
            val isMdHeading = block.startsWith("#") && Regex("^#{1,3}\\s+").containsMatchIn(block)
            val isNamedHeading = headingRegex.matches(block) && block.length < 110
            if (isMdHeading || isNamedHeading) {
                if (currentParas.isNotEmpty()) {
                    chapters.add(ParsedChapter(currentTitle.take(120), currentParas.toList()))
                    currentParas.clear()
                }
                currentTitle = block.replace(Regex("^#{1,3}\\s+"), "").trim()
                if (!isMdHeading) currentParas.add(currentTitle)
            } else {
                currentParas.add(block)
            }
        }
        if (currentParas.isNotEmpty()) {
            chapters.add(ParsedChapter(currentTitle.take(120), currentParas.toList()))
        }

        if (chapters.size == 1) {
            val words = chapters[0].paragraphs.sumOf { SentenceSegmenter.countWords(it) }
            if (words > 2600) {
                val chunks = mutableListOf<ParsedChapter>()
                val acc = mutableListOf<String>()
                var accWords = 0
                for (p in chapters[0].paragraphs) {
                    acc.add(p)
                    accWords += SentenceSegmenter.countWords(p)
                    if (accWords >= 2200) {
                        chunks.add(ParsedChapter("Parte ${chunks.size + 1}", acc.toList()))
                        acc.clear()
                        accWords = 0
                    }
                }
                if (acc.isNotEmpty()) {
                    chunks.add(ParsedChapter("Parte ${chunks.size + 1}", acc.toList()))
                }
                return chunks
            }
            return listOf(chapters[0].copy(title = fallbackTitle))
        }
        return chapters
    }

    fun parseHtml(html: String, fileName: String): ParsedBook {
        val doc = Jsoup.parse(html)
        doc.select("script, style, nav, svg, noscript").remove()
        val fallbackTitle = fileName.substringBeforeLast('.').replace(Regex("[_-]+"), " ").trim()
            .ifEmpty { "Documento HTML" }
        val title = doc.title().trim().ifEmpty {
            doc.selectFirst("h1")?.text()?.trim().orEmpty().ifEmpty { fallbackTitle }
        }
        val author = doc.selectFirst("meta[name=author]")?.attr("content")?.trim()
            ?.takeIf { it.isNotEmpty() } ?: "Documento local"

        val chapters = mutableListOf<ParsedChapter>()
        var curTitle = "Inicio"
        val curParas = mutableListOf<String>()
        for (el in doc.select("h1, h2, h3, p, blockquote, li")) {
            val text = SentenceSegmenter.cleanText(el.text()).replace("\n", " ")
            if (text.isEmpty()) continue
            if ((el.tagName() == "h1" || el.tagName() == "h2") && text.length < 130) {
                if (curParas.isNotEmpty()) {
                    chapters.add(ParsedChapter(curTitle.take(120), curParas.toList()))
                    curParas.clear()
                }
                curTitle = text
            } else {
                curParas.add(text)
            }
        }
        if (curParas.isNotEmpty()) {
            chapters.add(ParsedChapter(curTitle.take(120), curParas.toList()))
        }
        val finalChapters = if (chapters.isNotEmpty()) chapters else {
            splitPlainTextIntoChapters(doc.body()?.text().orEmpty(), title)
        }
        if (finalChapters.isEmpty()) {
            throw IllegalArgumentException("No se encontró texto legible en el HTML")
        }
        val metaDesc = doc.selectFirst("meta[name=description]")?.attr("content")
            ?.let { SentenceSegmenter.cleanText(it) }?.takeIf { it.length >= 25 }
        val description = metaDesc ?: SentenceSegmenter.buildFallbackSynopsis(finalChapters)
        return ParsedBook(
            title = title,
            author = author,
            language = "es",
            chapters = finalChapters,
            description = description
        )
    }

    fun parseDocxFromFile(docxFile: File, fileName: String): ParsedBook {
        ZipFile(docxFile).use { zip ->
            val fallbackTitle = fileName.substringBeforeLast('.').replace(Regex("[_-]+"), " ").trim()
                .ifEmpty { "Documento Word" }
            var title = fallbackTitle
            var author = "Documento local"

            zip.getEntry("docProps/core.xml")?.let { core ->
                val coreXml = zip.getInputStream(core).bufferedReader(Charsets.UTF_8).use { it.readText() }
                val coreDoc = Jsoup.parse(coreXml, "", Parser.xmlParser())
                coreDoc.selectFirst("dc|title, title")?.text()?.trim()?.takeIf { it.isNotEmpty() }?.let { title = it }
                coreDoc.selectFirst("dc|creator, creator")?.text()?.trim()?.takeIf { it.isNotEmpty() }?.let { author = it }
            }

            val docEntry = zip.getEntry("word/document.xml")
                ?: throw IllegalArgumentException("El DOCX no contiene word/document.xml")

            val chapters = mutableListOf<ParsedChapter>()
            var curTitle = "Capítulo 1"
            val curParas = mutableListOf<String>()

            zip.getInputStream(docEntry).use { stream ->
                val parser = Xml.newPullParser()
                parser.setInput(stream, "UTF-8")
                var event = parser.eventType
                var insideP = false
                var insideT = false
                var isHeading = false
                val pText = StringBuilder()

                while (event != XmlPullParser.END_DOCUMENT) {
                    when (event) {
                        XmlPullParser.START_TAG -> {
                            when (parser.name) {
                                "w:p", "p" -> {
                                    insideP = true
                                    isHeading = false
                                    pText.clear()
                                }
                                "w:pStyle", "pStyle" -> {
                                    val style = parser.getAttributeValue(null, "w:val")
                                        ?: parser.getAttributeValue(null, "val").orEmpty()
                                    if (Regex("^(Heading[123]|T[ií]tulo[123]|Ttulo[123])", RegexOption.IGNORE_CASE).containsMatchIn(style)) {
                                        isHeading = true
                                    }
                                }
                                "w:t", "t" -> if (insideP) insideT = true
                            }
                        }
                        XmlPullParser.TEXT -> {
                            if (insideT) pText.append(parser.text)
                        }
                        XmlPullParser.END_TAG -> {
                            when (parser.name) {
                                "w:t", "t" -> insideT = false
                                "w:p", "p" -> {
                                    insideP = false
                                    val line = SentenceSegmenter.cleanText(pText.toString())
                                    if (line.isNotEmpty()) {
                                        if (isHeading && line.length < 130) {
                                            if (curParas.isNotEmpty()) {
                                                chapters.add(ParsedChapter(curTitle.take(120), curParas.toList()))
                                                curParas.clear()
                                            }
                                            curTitle = line
                                        } else {
                                            curParas.add(line)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    event = parser.next()
                }
            }
            if (curParas.isNotEmpty()) {
                chapters.add(ParsedChapter(curTitle.take(120), curParas.toList()))
            }
            if (chapters.isEmpty()) {
                throw IllegalArgumentException("No se encontró texto legible en el DOCX")
            }
            val finalChapters = if (chapters.size == 1) {
                splitPlainTextIntoChapters(chapters[0].paragraphs.joinToString("\n\n"), title)
            } else chapters
            var coreDescription = ""
            zip.getEntry("docProps/core.xml")?.let { core ->
                runCatching {
                    val coreXml = zip.getInputStream(core).bufferedReader(Charsets.UTF_8).use { it.readText() }
                    val coreDoc = Jsoup.parse(coreXml, "", Parser.xmlParser())
                    coreDescription = coreDoc.selectFirst("dc|description, description")?.text()
                        ?.let { SentenceSegmenter.cleanText(it) }
                        ?.takeIf { it.length >= 20 }
                        .orEmpty()
                }
            }
            val description = coreDescription.ifBlank { SentenceSegmenter.buildFallbackSynopsis(finalChapters) }
            return ParsedBook(
                title = title,
                author = author,
                language = "es",
                chapters = finalChapters,
                description = description
            )
        }
    }

    fun parseFb2(xmlText: String, fileName: String, coverOutputDir: File, bookId: String): ParsedBook {
        val doc = Jsoup.parse(xmlText, "", Parser.xmlParser())
        val fallbackTitle = fileName.removeSuffix(".zip").removeSuffix(".fb2")
            .replace(Regex("[_-]+"), " ").trim().ifEmpty { "Libro FB2" }
        val title = doc.selectFirst("title-info > book-title")?.text()?.trim()?.takeIf { it.isNotEmpty() }
            ?: fallbackTitle
        val first = doc.selectFirst("title-info > author > first-name")?.text()?.trim().orEmpty()
        val last = doc.selectFirst("title-info > author > last-name")?.text()?.trim().orEmpty()
        val author = listOf(first, last).filter { it.isNotEmpty() }.joinToString(" ").ifEmpty { "Autor desconocido" }
        val language = doc.selectFirst("title-info > lang")?.text()?.trim()?.takeIf { it.isNotEmpty() } ?: "es"

        var coverPath: String? = null
        val coverRef = doc.selectFirst("coverpage > image")?.let {
            it.attr("l:href").ifEmpty { it.attr("xlink:href") }
        }?.removePrefix("#")
        if (!coverRef.isNullOrBlank()) {
            doc.select("binary").firstOrNull { it.attr("id") == coverRef }?.let { bin ->
                try {
                    val bytes = Base64.getDecoder().decode(bin.text().replace(Regex("\\s+"), ""))
                    coverOutputDir.mkdirs()
                    val file = File(coverOutputDir, "$bookId.jpg")
                    FileOutputStream(file).use { it.write(bytes) }
                    coverPath = file.absolutePath
                } catch (_: Exception) {
                    coverPath = null
                }
            }
        }

        val chapters = mutableListOf<ParsedChapter>()
        for (sec in doc.select("body > section")) {
            val chTitle = sec.selectFirst("> title")?.text()?.replace(Regex("\\s+"), " ")?.trim()
                ?: "Capítulo ${chapters.size + 1}"
            val paras = sec.select("p, subtitle, cite")
                .map { SentenceSegmenter.cleanText(it.text()).replace("\n", " ") }
                .filter { it.isNotEmpty() }
            if (paras.isNotEmpty()) {
                chapters.add(ParsedChapter(chTitle.take(120), paras))
            }
        }
        if (chapters.isEmpty()) {
            val allP = doc.select("body p")
                .map { SentenceSegmenter.cleanText(it.text()).replace("\n", " ") }
                .filter { it.isNotEmpty() }
            if (allP.isEmpty()) throw IllegalArgumentException("No se encontró texto legible en el FB2")
            chapters.add(ParsedChapter(title, allP))
        }
        val annotationText = doc.selectFirst("title-info > annotation")?.let { el ->
            el.select("p").joinToString("\n\n") { SentenceSegmenter.cleanText(it.text()) }
                .ifBlank { SentenceSegmenter.cleanText(el.text()) }
        }?.takeIf { it.length >= 20 }.orEmpty()
        val description = annotationText.ifBlank { SentenceSegmenter.buildFallbackSynopsis(chapters) }
        return ParsedBook(
            title = title,
            author = author,
            language = language,
            coverPath = coverPath,
            chapters = chapters,
            description = description
        )
    }

    /** Pure-JVM DOCX paragraph splitter helper used by unit tests too */
    fun parseDocxXmlWithJsoup(xmlText: String, fileName: String): ParsedBook {
        val fallbackTitle = fileName.substringBeforeLast('.').replace(Regex("[_-]+"), " ").trim()
        val doc = Jsoup.parse(xmlText, "", Parser.xmlParser())
        val chapters = mutableListOf<ParsedChapter>()
        var curTitle = "Capítulo 1"
        val curParas = mutableListOf<String>()
        for (p in doc.select("w|p, p")) {
            val style = p.selectFirst("w|pStyle, pStyle")?.let {
                it.attr("w:val").ifEmpty { it.attr("val") }
            }.orEmpty()
            val text = SentenceSegmenter.cleanText(p.select("w|t, t").joinToString("") { it.text() })
            if (text.isEmpty()) continue
            val isHeading = Regex("^(Heading[123]|T[ií]tulo[123])", RegexOption.IGNORE_CASE).containsMatchIn(style)
            if (isHeading && text.length < 130) {
                if (curParas.isNotEmpty()) {
                    chapters.add(ParsedChapter(curTitle, curParas.toList()))
                    curParas.clear()
                }
                curTitle = text
            } else {
                curParas.add(text)
            }
        }
        if (curParas.isNotEmpty()) chapters.add(ParsedChapter(curTitle, curParas.toList()))
        return ParsedBook(title = fallbackTitle, author = "Documento local", chapters = chapters)
    }
}

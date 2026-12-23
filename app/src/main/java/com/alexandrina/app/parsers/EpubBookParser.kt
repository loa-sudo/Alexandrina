package com.alexandrina.app.parsers

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.io.File
import java.io.FileOutputStream
import java.net.URLDecoder
import java.util.zip.ZipFile

object EpubBookParser {

    fun parseFromFile(
        epubFile: File,
        coverOutputDir: File,
        bookId: String
    ): ParsedBook {
        ZipFile(epubFile).use { zip ->
            val containerEntry = zip.getEntry("META-INF/container.xml")
                ?: throw IllegalArgumentException("El EPUB no contiene META-INF/container.xml")
            val containerXml = zip.getInputStream(containerEntry).bufferedReader(Charsets.UTF_8).use { it.readText() }
            val containerDoc = Jsoup.parse(containerXml, "", Parser.xmlParser())
            val opfPath = containerDoc.selectFirst("rootfile")?.attr("full-path")
                ?.takeIf { it.isNotBlank() }
                ?: throw IllegalArgumentException("No se encontró el archivo OPF en el EPUB")

            val opfEntry = zip.getEntry(opfPath)
                ?: throw IllegalArgumentException("Archivo OPF inaccesible: $opfPath")
            val opfXml = zip.getInputStream(opfEntry).bufferedReader(Charsets.UTF_8).use { it.readText() }
            val opfDoc = Jsoup.parse(opfXml, "", Parser.xmlParser())

            val fallbackTitle = epubFile.nameWithoutExtension.replace(Regex("[_-]+"), " ").trim()
            val title = opfDoc.selectFirst("metadata > dc|title, metadata > title, title")
                ?.text()?.trim()?.takeIf { it.isNotEmpty() } ?: fallbackTitle.ifEmpty { "Libro EPUB" }
            val author = opfDoc.selectFirst("metadata > dc|creator, metadata > creator, creator")
                ?.text()?.trim()?.takeIf { it.isNotEmpty() } ?: "Autor desconocido"
            val language = opfDoc.selectFirst("metadata > dc|language, metadata > language, language")
                ?.text()?.trim()?.takeIf { it.isNotEmpty() } ?: "es"
            val rawDescription = opfDoc.selectFirst("metadata > dc|description, metadata > description, description")
                ?.text()?.trim().orEmpty()
            val metaDescription = if (rawDescription.isNotBlank()) {
                SentenceSegmenter.cleanText(Jsoup.parse(rawDescription).text())
            } else ""

            data class ManifestItem(val href: String, val mediaType: String, val properties: String)
            val manifest = mutableMapOf<String, ManifestItem>()
            for (el in opfDoc.select("manifest > item")) {
                val id = el.attr("id")
                val href = el.attr("href")
                if (id.isNotBlank() && href.isNotBlank()) {
                    manifest[id] = ManifestItem(
                        href = resolvePath(opfPath, href),
                        mediaType = el.attr("media-type"),
                        properties = el.attr("properties")
                    )
                }
            }

            // Extract cover image if present
            val coverItem = manifest.values.firstOrNull { it.properties.contains("cover-image") }
                ?: opfDoc.selectFirst("meta[name=cover]")?.attr("content")?.let { manifest[it] }
                ?: manifest.values.firstOrNull {
                    it.mediaType.startsWith("image/") &&
                        (it.href.contains("cover", ignoreCase = true) || it.href.contains("portada", ignoreCase = true))
                }

            val coverPath = coverItem?.let { item ->
                saveCoverFromZip(zip, item.href, coverOutputDir, bookId)
            }

            // Extract chapter labels from NCX and EPUB3 nav
            val tocLabels = mutableMapOf<String, String>()
            val tocId = opfDoc.selectFirst("spine")?.attr("toc")
            if (!tocId.isNullOrBlank()) {
                manifest[tocId]?.let { ncxItem ->
                    zip.getEntry(ncxItem.href)?.let { entry ->
                        val ncxXml = zip.getInputStream(entry).bufferedReader(Charsets.UTF_8).use { it.readText() }
                        val ncxDoc = Jsoup.parse(ncxXml, "", Parser.xmlParser())
                        for (pt in ncxDoc.select("navPoint")) {
                            val label = pt.selectFirst("navLabel > text")?.text()?.trim()
                            val src = pt.selectFirst("content")?.attr("src")
                            if (!label.isNullOrBlank() && !src.isNullOrBlank()) {
                                val resolved = resolvePath(ncxItem.href, src)
                                tocLabels.putIfAbsent(resolved, label)
                            }
                        }
                    }
                }
            }

            manifest.values.firstOrNull { it.properties.contains("nav") }?.let { navItem ->
                zip.getEntry(navItem.href)?.let { entry ->
                    val navHtml = zip.getInputStream(entry).bufferedReader(Charsets.UTF_8).use { it.readText() }
                    val navDoc = Jsoup.parse(navHtml)
                    for (a in navDoc.select("a[href]")) {
                        val href = a.attr("href")
                        val label = a.text().replace(Regex("\\s+"), " ").trim()
                        if (href.isNotBlank() && label.isNotBlank() && !href.startsWith("http")) {
                            val resolved = resolvePath(navItem.href, href)
                            tocLabels.putIfAbsent(resolved, label)
                        }
                    }
                }
            }

            val chapters = mutableListOf<ParsedChapter>()
            for (ref in opfDoc.select("spine > itemref")) {
                val idref = ref.attr("idref")
                val item = manifest[idref] ?: continue
                if (item.properties.contains("nav")) continue
                val entry = zip.getEntry(item.href) ?: continue
                val xhtml = zip.getInputStream(entry).bufferedReader(Charsets.UTF_8).use { it.readText() }
                val (heading, paras) = extractHtmlParagraphs(xhtml)
                val totalChars = paras.sumOf { it.length }
                if (paras.isEmpty() || totalChars < 20) continue

                val chTitle = tocLabels[item.href]
                    ?: heading
                    ?: "Capítulo ${chapters.size + 1}"
                chapters.add(ParsedChapter(title = chTitle.take(120), paragraphs = paras))
            }

            if (chapters.isEmpty()) {
                throw IllegalArgumentException("No se encontró texto legible en el EPUB")
            }

            return ParsedBook(
                title = title,
                author = author,
                language = language,
                coverPath = coverPath,
                chapters = chapters,
                description = metaDescription.ifBlank { SentenceSegmenter.buildFallbackSynopsis(chapters) }
            )
        }
    }

    fun extractMetadataFast(epubFile: File, coverOutputDir: File, bookId: String): LightBookMeta {
        return try {
            ZipFile(epubFile).use { zip ->
                val containerEntry = zip.getEntry("META-INF/container.xml") ?: return fallbackMeta(epubFile)
                val containerXml = zip.getInputStream(containerEntry).bufferedReader(Charsets.UTF_8).use { it.readText() }
                val opfPath = Jsoup.parse(containerXml, "", Parser.xmlParser())
                    .selectFirst("rootfile")?.attr("full-path") ?: return fallbackMeta(epubFile)
                val opfEntry = zip.getEntry(opfPath) ?: return fallbackMeta(epubFile)
                val opfDoc = Jsoup.parse(
                    zip.getInputStream(opfEntry).bufferedReader(Charsets.UTF_8).use { it.readText() },
                    "",
                    Parser.xmlParser()
                )
                val title = opfDoc.selectFirst("metadata > dc|title, metadata > title, title")
                    ?.text()?.trim()?.takeIf { it.isNotEmpty() }
                    ?: epubFile.nameWithoutExtension.replace(Regex("[_-]+"), " ").trim()
                val author = opfDoc.selectFirst("metadata > dc|creator, metadata > creator, creator")
                    ?.text()?.trim()?.takeIf { it.isNotEmpty() } ?: "Autor desconocido"
                val rawDesc = opfDoc.selectFirst("metadata > dc|description, metadata > description, description")
                    ?.text()?.trim().orEmpty()
                val description = if (rawDesc.isNotBlank()) {
                    SentenceSegmenter.cleanText(Jsoup.parse(rawDesc).text())
                } else ""

                val manifest = opfDoc.select("manifest > item").associateBy(
                    { it.attr("id") },
                    { Triple(resolvePath(opfPath, it.attr("href")), it.attr("media-type"), it.attr("properties")) }
                )
                val coverHref = manifest.values.firstOrNull { it.third.contains("cover-image") }?.first
                    ?: opfDoc.selectFirst("meta[name=cover]")?.attr("content")?.let { manifest[it]?.first }
                    ?: manifest.values.firstOrNull {
                        it.second.startsWith("image/") &&
                            (it.first.contains("cover", true) || it.first.contains("portada", true))
                    }?.first
                val coverPath = coverHref?.let { saveCoverFromZip(zip, it, coverOutputDir, bookId) }
                LightBookMeta(title, author, coverPath, description)
            }
        } catch (_: Exception) {
            fallbackMeta(epubFile)
        }
    }

    private fun fallbackMeta(file: File): LightBookMeta =
        LightBookMeta(file.nameWithoutExtension.replace(Regex("[_-]+"), " ").trim(), "Autor desconocido", null, "")

    private fun saveCoverFromZip(zip: ZipFile, href: String, outDir: File, bookId: String): String? {
        return try {
            val entry = zip.getEntry(href) ?: return null
            val bytes = zip.getInputStream(entry).use { it.readBytes() }
            if (bytes.isEmpty() || bytes.size > 6 * 1024 * 1024) return null
            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
            outDir.mkdirs()
            val target = File(outDir, "$bookId.jpg")
            val maxW = 480
            val scaled = if (bmp.width > maxW) {
                val h = ((bmp.height.toFloat() / bmp.width.toFloat()) * maxW).toInt().coerceAtLeast(1)
                Bitmap.createScaledBitmap(bmp, maxW, h, true).also { if (it != bmp) bmp.recycle() }
            } else bmp
            FileOutputStream(target).use { fos ->
                scaled.compress(Bitmap.CompressFormat.JPEG, 82, fos)
            }
            scaled.recycle()
            target.absolutePath
        } catch (_: Exception) {
            null
        }
    }

    private fun extractHtmlParagraphs(html: String): Pair<String?, List<String>> {
        val doc = Jsoup.parse(html)
        doc.select("script, style, nav, svg, noscript, iframe").remove()
        val heading = doc.selectFirst("h1, h2, h3")?.text()?.replace(Regex("\\s+"), " ")?.trim()
            ?.takeIf { it.isNotEmpty() }

        val paras = mutableListOf<String>()
        val blocks = doc.select("h1, h2, h3, h4, p, blockquote, li")
        if (blocks.isNotEmpty()) {
            for (el in blocks) {
                if (el.tagName() == "p" && el.parents().any { it.tagName() == "li" }) continue
                val clean = SentenceSegmenter.cleanText(el.text()).replace("\n", " ")
                if (clean.length >= 2) paras.add(clean)
            }
        } else {
            SentenceSegmenter.cleanText(doc.body()?.text().orEmpty())
                .split(Regex("\\n{2,}"))
                .map { it.replace("\n", " ").trim() }
                .filter { it.length >= 2 }
                .forEach { paras.add(it) }
        }
        return heading to paras
    }

    private fun resolvePath(baseFile: String, target: String): String {
        val raw = target.substringBefore('#').trim()
        val baseParts = baseFile.split('/').dropLast(1).toMutableList()
        for (part in raw.split('/')) {
            when (part) {
                "", "." -> Unit
                ".." -> if (baseParts.isNotEmpty()) baseParts.removeAt(baseParts.lastIndex)
                else -> baseParts.add(part)
            }
        }
        return try {
            URLDecoder.decode(baseParts.joinToString("/"), "UTF-8")
        } catch (_: Exception) {
            baseParts.joinToString("/")
        }
    }
}

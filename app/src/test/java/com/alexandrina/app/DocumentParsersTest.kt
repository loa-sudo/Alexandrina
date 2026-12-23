package com.alexandrina.app

import com.alexandrina.app.parsers.DocumentTextParsers
import com.alexandrina.app.parsers.EpubBookParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class DocumentParsersTest {

    @Test
    fun parsesMarkdownHeadingsIntoChapters() {
        val md = """
            # Prólogo
            Primera línea de prueba para el lector Alexandrina.

            # Capítulo 1
            El viento soplaba sobre el malecón con calma.

            # Capítulo 2
            La biblioteca abría sus puertas cada mañana.
        """.trimIndent()
        val parsed = DocumentTextParsers.parsePlainText(md, "mi_libro.md")
        assertEquals(3, parsed.chapters.size)
        assertEquals("Prólogo", parsed.chapters[0].title)
        assertEquals("Capítulo 1", parsed.chapters[1].title)
        assertEquals("Capítulo 2", parsed.chapters[2].title)
    }

    @Test
    fun parsesDocxXmlHeadingsAndParagraphs() {
        val xml = """
            <w:document>
              <w:body>
                <w:p><w:pPr><w:pStyle w:val="Heading1"/></w:pPr><w:r><w:t>Capítulo Uno</w:t></w:r></w:p>
                <w:p><w:r><w:t>Hola mundo editorial.</w:t></w:r></w:p>
                <w:p><w:pPr><w:pStyle w:val="Heading1"/></w:pPr><w:r><w:t>Capítulo Dos</w:t></w:r></w:p>
                <w:p><w:r><w:t>Segundo capítulo de prueba.</w:t></w:r></w:p>
              </w:body>
            </w:document>
        """.trimIndent()
        val parsed = DocumentTextParsers.parseDocxXmlWithJsoup(xml, "ensayo.docx")
        assertEquals(2, parsed.chapters.size)
        assertEquals("Capítulo Uno", parsed.chapters[0].title)
        assertEquals("Segundo capítulo de prueba.", parsed.chapters[1].paragraphs.first())
    }

    @Test
    fun parsesSyntheticEpubSpineAndNcxTitles() {
        val epubFile = File.createTempFile("alexandrina_test", ".epub")
        val coverDir = File.createTempFile("cov", "").parentFile!!
        try {
            ZipOutputStream(FileOutputStream(epubFile)).use { zos ->
                fun put(name: String, content: String) {
                    zos.putNextEntry(ZipEntry(name))
                    zos.write(content.toByteArray(Charsets.UTF_8))
                    zos.closeEntry()
                }
                put(
                    "META-INF/container.xml",
                    """<?xml version="1.0"?><container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/></rootfiles></container>"""
                )
                put(
                    "OEBPS/content.opf",
                    """<package xmlns="http://www.idpf.org/2007/opf" version="2.0"><metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:title>Libro de Prueba</dc:title><dc:creator>Autora Test</dc:creator><dc:language>es</dc:language></metadata><manifest><item id="ncx" href="toc.ncx" media-type="application/x-dtbncx+xml"/><item id="c1" href="ch1.xhtml" media-type="application/xhtml+xml"/></manifest><spine toc="ncx"><itemref idref="c1"/></spine></package>"""
                )
                put(
                    "OEBPS/toc.ncx",
                    """<ncx><navMap><navPoint id="n1"><navLabel><text>Inicio del Viaje</text></navLabel><content src="ch1.xhtml"/></navPoint></navMap></ncx>"""
                )
                put(
                    "OEBPS/ch1.xhtml",
                    """<html><body><h1>Ignorado</h1><p>En un puerto tranquilo descansaban decenas de libros listos para ser escuchados.</p></body></html>"""
                )
            }
            val result = EpubBookParser.parseFromFile(epubFile, coverDir, "test_book")
            assertEquals("Libro de Prueba", result.title)
            assertEquals("Autora Test", result.author)
            assertEquals(1, result.chapters.size)
            assertEquals("Inicio del Viaje", result.chapters[0].title)
            assertTrue(result.chapters[0].paragraphs.any { it.contains("puerto tranquilo") })
        } finally {
            epubFile.delete()
        }
    }
}

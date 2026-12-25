package com.alexandrina.app

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Guards against the v1.3.0 startup crash where Compose painterResource() was given
 * an <inset> XML drawable (ic_launcher_foreground.xml). In Jetpack Compose, painterResource()
 * only supports raster assets (PNG/JPG/WEBP) or XML files whose root element is <vector>.
 */
class ComposeDrawableSafetyTest {

    @Test
    fun allPainterResourceDrawablesAreRasterOrVectorXml() {
        val mainDir = locateAppMainDir()
        val javaDir = File(mainDir, "java")
        val resDir = File(mainDir, "res")
        assertTrue("Expected source directory at ${javaDir.absolutePath}", javaDir.isDirectory)

        val pattern = Regex("""painterResource\s*\([^)]*?R\.drawable\.([A-Za-z0-9_]+)""")
        val referenced = mutableSetOf<String>()
        javaDir.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .forEach { file ->
                pattern.findAll(file.readText()).forEach { match ->
                    referenced.add(match.groupValues[1])
                }
            }

        assertTrue("Expected at least one painterResource(R.drawable.*) call", referenced.isNotEmpty())

        val drawableDirs = resDir.listFiles { f ->
            f.isDirectory && (f.name == "drawable" || f.name.startsWith("drawable-"))
        }.orEmpty()

        for (resName in referenced.sorted()) {
            val matches = drawableDirs.flatMap { dir ->
                dir.listFiles { f -> f.isFile && f.nameWithoutExtension == resName }.orEmpty().toList()
            }
            assertTrue("Drawable R.drawable.$resName referenced by painterResource() was not found", matches.isNotEmpty())
            for (file in matches) {
                val ext = file.extension.lowercase()
                if (ext == "xml") {
                    val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
                    val root = doc.documentElement.tagName
                    assertTrue(
                        "Compose painterResource(R.drawable.$resName) cannot load <$root> XML (${file.path}); use a <vector> XML or PNG/WEBP raster asset.",
                        root == "vector"
                    )
                } else {
                    assertTrue(
                        "Unsupported drawable extension .$ext for painterResource(R.drawable.$resName): ${file.path}",
                        ext in setOf("png", "jpg", "jpeg", "webp")
                    )
                }
            }
        }
    }

    private fun locateAppMainDir(): File {
        val candidates = listOf(
            File("src/main"),
            File("app/src/main")
        )
        return candidates.firstOrNull { it.isDirectory }
            ?: error("Could not locate app/src/main from cwd=${File(".").absolutePath}")
    }
}

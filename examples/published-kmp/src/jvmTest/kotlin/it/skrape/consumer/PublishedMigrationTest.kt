package it.skrape.consumer

import it.skrape.core.htmlDocument
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import strikt.api.expectThat
import strikt.assertions.isEqualTo
import java.io.File
import java.io.InputStream

class PublishedMigrationTest {
    @Test
    fun readsSavedHtmlFromAFileAndAStream(@TempDir directory: File) {
        val file = directory.resolve("page.html")
        file.writeText("""<a href="next">Grüße</a>""", Charsets.UTF_8)
        val baseUri = "https://example.org/news/index.html"
        val fromFile = htmlDocument(file.readText(Charsets.UTF_8), baseUri)

        val bytes: InputStream = file.inputStream()
        val html = bytes.bufferedReader(Charsets.UTF_8).use { it.readText() }
        val fromStream = htmlDocument(html, baseUri)

        for (page in listOf(fromFile, fromStream)) {
            val link = page.findSingle("a")
            expectThat(link.text).isEqualTo("Grüße")
            expectThat(link.absoluteUrl("href")).isEqualTo("https://example.org/news/next")
        }
    }
}

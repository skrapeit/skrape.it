package it.skrape.browser.blood

import com.sun.net.httpserver.HttpServer
import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserRequest
import it.skrape.browser.Key
import it.skrape.browser.htmlDocument
import java.net.InetSocketAddress
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import strikt.api.expectThat
import strikt.api.expectThrows
import strikt.assertions.contains
import strikt.assertions.isEqualTo
import strikt.assertions.isNotNull
import strikt.assertions.message

@Tag("blood-managed-runtime")
class BloodLinuxTest {
    @Test
    suspend fun installsPinnedArchiveOnceAndRendersOfflineBeforeRejectingCorruption(@TempDir cache: Path) {
        requireBloodPlatform()
        val archive = Path.of(checkNotNull(System.getenv("SKRAPE_BLOOD_ARCHIVE")) {
            "Set SKRAPE_BLOOD_ARCHIVE to the original Linux ARM64 .gz release"
        })
        val site = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val hits = AtomicInteger()
        site.createContext("/release") { exchange ->
            exchange.use {
                hits.incrementAndGet()
                exchange.sendResponseHeaders(200, Files.size(archive))
                Files.copy(archive, exchange.responseBody)
            }
        }
        site.createContext("/page") { exchange ->
            exchange.use {
                val html = checkNotNull(javaClass.getResourceAsStream("/offer.html")).use { input -> input.readBytes() }
                exchange.responseHeaders.add("Content-Type", "text/html")
                exchange.sendResponseHeaders(200, html.size.toLong())
                exchange.responseBody.write(html)
            }
        }
        site.start()
        try {
            val origin = "http://127.0.0.1:${site.address.port}"
            val release = linuxArm64.copy(uri = URI("$origin/release"))
            val offline = BloodBrowserBackend(cacheDirectory = cache, offline = true)
            expectThrows<BrowserFailure> { offline.prepare() }
            val files = coroutineScope {
                List(3) { async { BloodInstall(cache, false, release).prepare() } }.awaitAll()
            }
            expectThat(hits.get()).isEqualTo(1)
            site.removeContext("/release")
            val binary = offline.prepare()
            expectThat(files.distinct()).isEqualTo(listOf(binary))
            val request = BrowserRequest("$origin/page", timeout = 15.seconds).apply {
                actions {
                    fill("#query", "Kotlin")
                    press(Key.Enter)
                    waitFor("#ready")
                    click("#blue")
                    waitFor("#price[data-variant=blue]")
                }
            }
            val price = offline.render(request).htmlDocument { findSingle("#price").text }
            expectThat(price).isEqualTo("Kotlin 499")
            Files.writeString(binary, "damaged")
            expectThrows<BrowserFailure> { offline.render(request) }.message.isNotNull().contains("SHA-256")
        } finally {
            site.stop(0)
        }
    }
}

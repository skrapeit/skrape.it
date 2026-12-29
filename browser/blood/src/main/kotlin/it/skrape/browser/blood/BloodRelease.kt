package it.skrape.browser.blood

import it.skrape.browser.BrowserFailure
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.security.DigestInputStream
import java.security.MessageDigest
import java.time.Duration
import java.util.zip.GZIPInputStream

internal val linuxArm64 = BloodRelease(
    version = "0.1.12",
    uri = URI(
        "https://github.com/context-dot-dev/blood-browser/releases/download/v0.1.12/blood-browser-linux-arm64.gz",
    ),
    compressedSize = 13_329_727,
    archiveSha256 = "8280d911ca4b123d770bdae730066028b949377da358ce9e8a40d217397af449",
    executableSize = 24_952_904,
    executableSha256 = "c9cc5b4592619fdae0e86c491b42a54c2c709225437895a748654344f5b60020",
)

private const val HTTP_OK = 200
private val client by lazy {
    HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20)).followRedirects(HttpClient.Redirect.NORMAL).build()
}

internal data class BloodRelease(
    val version: String,
    private val uri: URI,
    private val compressedSize: Int,
    private val archiveSha256: String,
    private val executableSize: Int,
    private val executableSha256: String,
) {
    fun download(output: OutputStream) {
        val archive = fetchArchive()
        if (archive.size != compressedSize || sha256().digest(archive).toHexString() != archiveSha256) {
            throw BrowserFailure("Blood Browser $version archive failed SHA-256 verification")
        }
        GZIPInputStream(archive.inputStream()).use { verify(it, output) }
    }

    // Limit the body even without Content-Length. Interrupting send cancels the HTTP exchange.
    private fun fetchArchive(): ByteArray {
        val buffer = ByteArrayOutputStream(compressedSize)
        val handler = HttpResponse.BodyHandlers.ofByteArrayConsumer { part ->
            part.ifPresent { bytes ->
                if (bytes.size > compressedSize - buffer.size()) throw IOException("Blood archive too large")
                buffer.write(bytes)
            }
        }
        val response = client.send(HttpRequest.newBuilder(uri).build(), handler)
        if (response.statusCode() != HTTP_OK) {
            throw BrowserFailure("Blood Browser $version download returned HTTP ${response.statusCode()}")
        }
        return buffer.toByteArray()
    }

    /** Hash the bytes being copied so a replacement at the cache path cannot change the launch. */
    fun verify(input: InputStream, output: OutputStream) {
        val digest = sha256()
        val source = DigestInputStream(input, digest)
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var remaining = executableSize
        while (remaining > 0) {
            val read = source.read(buffer, 0, minOf(remaining, buffer.size))
            if (read < 0) break
            output.write(buffer, 0, read)
            remaining -= read
        }
        if (remaining != 0 || source.read() != -1 || digest.digest().toHexString() != executableSha256) {
            throw BrowserFailure("Blood Browser $version executable failed SHA-256 verification")
        }
    }

    private fun sha256(): MessageDigest = MessageDigest.getInstance("SHA-256")
}

package it.skrape.consumer

import io.ktor.client.HttpClient
import io.ktor.client.engine.curl.Curl
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem

internal actual val desktopNative = true
internal actual fun threadCount(): Int? = SystemFileSystem.list(Path("/proc/self/task")).size

internal actual fun fixtureClient(certificates: String): HttpClient = HttpClient(Curl) {
    followRedirects = false
    engine { caInfo = "$certificates/root.pem" }
}

package it.skrape.consumer

import io.ktor.client.HttpClient
import io.ktor.client.engine.curl.Curl

internal actual val desktopNative = true

internal actual fun fixtureClient(certificates: String): HttpClient = HttpClient(Curl) {
    followRedirects = false
    engine { caInfo = "$certificates/root.pem" }
}

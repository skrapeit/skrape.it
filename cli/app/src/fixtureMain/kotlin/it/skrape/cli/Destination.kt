package it.skrape.cli

import io.ktor.http.Url
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.toKString
import platform.posix.getenv

@OptIn(ExperimentalForeignApi::class)
internal fun caBundle(): String? = getenv("SKRAPE_FIXTURE_CA")?.toKString()

internal fun permittedStart(url: Url) = url.host == "offer.invalid" && url.port in 1024..65535

// Linked exclusively into skrape-fixture. The reserved name is never resolved.
internal fun resolveGrantedHost(url: Url): String? = when {
    url.host == "unresolved.invalid" -> throw HostResolutionFailure()
    permittedStart(url) -> "127.0.0.1"
    else -> null
}

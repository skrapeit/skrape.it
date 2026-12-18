@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
package it.skrape.script.host

import platform.Foundation.NSURL

internal const val appleAvailable = true
internal val resolver = UrlResolver { base, ref ->
    val url = requireNotNull(NSURL.URLWithString(base))
    requireNotNull(NSURL.URLWithString(ref, relativeToURL = url)?.absoluteURL?.absoluteString)
}

internal fun validatedAddress(text: String): String {
    val url = requireNotNull(NSURL.URLWithString(text))
    require(url.scheme in listOf("https", "http") && !url.host.isNullOrEmpty())
    require(url.user == null && url.password == null && url.fragment == null && text.none { it <= ' ' })
    return text
}

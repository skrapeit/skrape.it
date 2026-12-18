package it.skrape.browser.scripted

import io.ktor.http.URLProtocol
import io.ktor.http.Url
import io.ktor.http.parseServerSetCookieHeader
import it.skrape.fetcher.Cookie
import it.skrape.fetcher.toCookie
import kotlin.time.Clock

/** Conservative per-render store. Cookies never cross hosts, including parent domains. */
internal class SessionCookies {
    private data class Key(val host: String, val path: String, val name: String)
    private class Entry(val value: String, val secure: Boolean, val httpOnly: Boolean, val expires: Long)
    private val entries = mutableMapOf<Key, Entry>()

    fun store(url: Url, raw: String, script: Boolean = false) {
        val cookie = parse(url, raw) ?: return
        val path = cookie.path.takeIf {
            it.startsWith('/') && raw.split(';').drop(1).any { part -> part.trim().startsWith("path=", true) }
        } ?: url.encodedPath.substringBeforeLast('/', "").ifEmpty { "/" }
        val key = Key(url.host.lowercase(), path, cookie.name)
        if (!canWrite(url, cookie, entries[key], script)) return
        val now = Clock.System.now().toEpochMilliseconds()
        val expires = cookie.maxAge?.let { now + it * 1000L }
            ?: runCatching { parseServerSetCookieHeader(raw).expires?.timestamp }.getOrNull()
            ?: Long.MAX_VALUE
        if (expires <= now) {
            entries.remove(key)
        } else if (entries.size < MAX_COOKIES || key in entries) {
            entries[key] = Entry(cookie.value, cookie.secure, cookie.httpOnly, expires)
        }
    }

    private fun parse(url: Url, raw: String): Cookie? {
        if (raw.length > MAX_COOKIE_SIZE || raw.any { it !in ' '..'~' }) return null
        return raw.toCookie(url.host)?.takeIf { it.isValidFor(url) }
    }

    private fun Cookie.isValidFor(url: Url): Boolean =
        domain.domain.trimStart('.').equals(url.host, true) && NAME.matches(name)

    private fun canWrite(url: Url, cookie: Cookie, existing: Entry?, script: Boolean): Boolean {
        val requiresTls = cookie.secure || existing?.secure == true
        val requiresHttp = cookie.httpOnly || existing?.httpOnly == true
        return (!requiresTls || url.protocol == URLProtocol.HTTPS) && !(script && requiresHttp)
    }

    fun header(url: Url, script: Boolean = false): String {
        val path = url.encodedPath.ifEmpty { "/" }
        val now = Clock.System.now().toEpochMilliseconds()
        return entries.asSequence().filter { [key, entry] ->
            key.host.equals(url.host, true) && entry.expires > now &&
                (!entry.secure || url.protocol == URLProtocol.HTTPS) && (!script || !entry.httpOnly) &&
                (path == key.path || path.startsWith(key.path.removeSuffix("/") + "/"))
        }.sortedByDescending { it.key.path.length }
            .joinToString("; ") { it.key.name + "=" + it.value.value }
    }

    private companion object {
        val NAME = Regex("[A-Za-z0-9!#$%&'*+.^_`|~-]+")
        const val MAX_COOKIE_SIZE = 4096
        const val MAX_COOKIES = 128
    }
}

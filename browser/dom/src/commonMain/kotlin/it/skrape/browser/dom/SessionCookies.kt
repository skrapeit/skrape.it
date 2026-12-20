package it.skrape.browser.dom

import io.ktor.http.URLProtocol
import io.ktor.http.Url
import io.ktor.http.fromCookieToGmtDate
import it.skrape.fetcher.Cookie
import it.skrape.fetcher.Expires
import it.skrape.fetcher.SameSite
import it.skrape.fetcher.toCookie
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds

/** Conservative per-render store. Cookies never cross hosts, including parent domains. */
internal class SessionCookies {
    private data class Key(val host: String, val path: String, val name: String)
    private class Entry(
        val value: String,
        val secure: Boolean,
        val httpOnly: Boolean,
        val expires: Long,
        val crossSite: Boolean,
    )
    private val cookies = mutableMapOf<Key, Entry>()

    fun store(url: Url, raw: String, script: Boolean = false, crossSite: Boolean = false) {
        val cookie = parse(url, raw) ?: return
        val unrestricted = cookie.sameSite == SameSite.NONE && cookie.secure
        val key = Key(url.host.lowercase(), cookie.pathFor(url, raw), cookie.name)
        val now = Clock.System.now().toEpochMilliseconds()
        val current = cookies[key]?.takeIf { it.expires > now }
        if (crossSite && !unrestricted || !canWrite(url, cookie, current, script)) return

        val expires = cookie.expiresAt(now)
        if (expires <= now) {
            cookies.remove(key)
        } else if (key in cookies || hasRoom(now)) {
            cookies[key] = Entry(cookie.value, cookie.secure, cookie.httpOnly, expires, unrestricted)
        }
    }

    private fun hasRoom(now: Long): Boolean {
        if (cookies.size >= MAX_COOKIES) cookies.entries.removeAll { it.value.expires <= now }
        return cookies.size < MAX_COOKIES
    }

    private fun Cookie.expiresAt(now: Long): Long {
        maxAge?.let { return now + it.seconds.inWholeMilliseconds }
        return when (val expiry = expires) {
            Expires.Session -> Long.MAX_VALUE
            is Expires.Date -> runCatching { expiry.date.fromCookieToGmtDate().timestamp }.getOrDefault(Long.MAX_VALUE)
        }
    }

    private fun Cookie.pathFor(url: Url, raw: String): String {
        // toCookie defaults to "/" even when the path should come from the document directory.
        if (path.startsWith('/') && raw.splitToSequence(';').drop(1).any { it.trimStart().startsWith("path=", true) }) {
            return path
        }
        return url.encodedPath.substringBeforeLast('/', "").ifEmpty { "/" }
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

    fun header(url: Url, script: Boolean = false, crossSite: Boolean = false): String {
        val path = url.encodedPath.ifEmpty { "/" }
        val now = Clock.System.now().toEpochMilliseconds()
        val host = url.host.lowercase()
        return cookies.asSequence()
            .filter { (key, value) ->
                key.host == host && value.expires > now && (!crossSite || value.crossSite) &&
                    (!value.secure || url.protocol == URLProtocol.HTTPS) && (!script || !value.httpOnly) &&
                    (path == key.path || path.startsWith(key.path.removeSuffix("/") + "/"))
            }
            .sortedByDescending { it.key.path.length }
            .joinToString("; ") { (key, value) -> "${key.name}=${value.value}" }
    }

    private companion object {
        val NAME = Regex("[A-Za-z0-9!#$%&'*+.^_`|~-]+")
        const val MAX_COOKIE_SIZE = 4096
        const val MAX_COOKIES = 128
    }
}

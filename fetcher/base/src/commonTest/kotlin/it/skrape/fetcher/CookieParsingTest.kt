package it.skrape.fetcher

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

class CookieParsingTest {
    private val host = "example.test"

    @Test
    fun cookieNameIsNeverAnAttribute() {
        assertEquals("/actual", "path=demo; pAtH=/actual".toCookie(host)?.path)
        assertEquals(Domain(host, false), "Domain=demo".toCookie(host)?.domain)
        assertEquals(60, "Max-Age=120; max-age=60".toCookie(host)?.maxAge)
        assertEquals(Expires.Session, "expires=demo".toCookie(host)?.expires)
        assertEquals(SameSite.LAX, "sameSite=None".toCookie(host)?.sameSite)
    }

    @Test
    fun keepsEmptyValuesAndAdditionalEqualsSigns() {
        assertEquals("", "name=; Secure".toCookie(host)?.value)
        val cookie = requireNotNull("name=a=b; HTTPONLY; Path=/a=b".toCookie(host))
        assertEquals("a=b", cookie.value)
        assertEquals("/a=b", cookie.path)
        assertFalse("a=b" in cookie.toString())
        assertNull(" =no-name; Path=/".toCookie(host))
    }
}

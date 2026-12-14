@file:Suppress("MatchingDeclarationName")

package it.skrape.matchers

import it.skrape.SkrapeItDsl
import it.skrape.fetcher.ContentType

@SkrapeItDsl
public enum class ContentTypes(public val value: String) {
    APPLICATION_GZIP("application/gzip"),
    APPLICATION_JSON("application/json"),
    APPLICATION_JSON_UTF8("application/json;charset=utf-8"),
    APPLICATION_TAR("application/x-tar"),
    APPLICATION_XHTML("application/xhtml+xml"),
    APPLICATION_XML("application/xml"),
    APPLICATION_XUL("application/vnd.mozilla.xul+xml"),
    APPLICATION_ZIP("application/zip"),
    TEXT_CSS("text/css"),
    TEXT_CSV("text/csv"),
    TEXT_PLAIN("text/plain"),
    TEXT_HTML("text/html"),
    TEXT_HTML_UTF8("text/html;charset=utf-8"),
    TEXT_JAVASCRIPT("text/javascript"),
    TEXT_XML("text/xml"),
    IMAGE_BMP("image/bmp"),
    IMAGE_GIF("image/gif"),
    IMAGE_JPEG("image/jpeg"),
    IMAGE_PNG("image/png"),
    IMAGE_SVG("image/svg");
}

/** Media type checks require a Content-Type header, including negative checks. */
public infix fun ContentType.toBe(expected: ContentTypes): ContentType =
    apply { generalAssertion(normalized(expected) == expected.value, expected.value) }

public infix fun ContentType.toBeNot(expected: ContentTypes): ContentType =
    apply { generalAssertion(normalized(expected) != expected.value, expected.value, "is not equal to") }

public infix fun ContentType.toContain(expected: ContentTypes): ContentType =
    apply { generalAssertion(normalized(expected).contains(expected.value), expected.value, "contains") }

private fun ContentType.normalized(expected: ContentTypes): String =
    this?.lowercase()?.filterNot { it.isWhitespace() }
        ?: throw AssertionError("Cannot compare Content-Type with \"${expected.value}\" because the header is missing")

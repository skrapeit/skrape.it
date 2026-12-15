package it.skrape.matchers

import kotlin.test.Test
import kotlin.test.assertEquals

class ContentTypeHeaderMatchersKtTest {

    @Test
    fun matchesExactContentTypes() {
        for (contentType in ContentType.entries) {
            assertEquals(contentType.value, contentType.value toBe contentType)
            "${contentType.value}foo" toBeNot contentType
        }
    }

    @Test
    fun matchesPartialContentTypes() {
        for (contentType in ContentType.entries) {
            "${contentType.value}foo" toContain contentType
            "${contentType.value}bar" toContain contentType
        }
    }

    @Test
    fun distinguishesPngAndSvgContentTypes() {
        "image/png" toBe ContentType.IMAGE_PNG
        "image/svg" toBeNot ContentType.IMAGE_PNG
    }
}

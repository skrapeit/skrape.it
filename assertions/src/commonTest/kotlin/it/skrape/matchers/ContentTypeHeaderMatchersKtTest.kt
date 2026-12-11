package it.skrape.matchers

import kotlin.test.Test
import kotlin.test.assertEquals

class ContentTypeHeaderMatchersKtTest {

    @Test
    fun matchesExactContentTypes() {
        for (contentType in ContentTypes.entries) {
            assertEquals(contentType.value, contentType.value toBe contentType)
            "${contentType.value}foo" toBeNot contentType
        }
    }

    @Test
    fun matchesPartialContentTypes() {
        for (contentType in ContentTypes.entries) {
            "${contentType.value}foo" toContain contentType
            "${contentType.value}bar" toContain contentType
        }
    }

    @Test
    fun distinguishesPngAndSvgContentTypes() {
        "image/png" toBe ContentTypes.IMAGE_PNG
        "image/svg" toBeNot ContentTypes.IMAGE_PNG
    }
}

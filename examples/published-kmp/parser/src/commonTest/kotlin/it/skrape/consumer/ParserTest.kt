package it.skrape.consumer

import kotlin.test.Test
import kotlin.test.assertEquals

class ParserTest {
    @Test
    fun parsesWithoutTheHttpOrBrowserModules() {
        assertEquals("A & B", linkText("<a href='/'>A &amp; B"))
        assertEquals("Pear", productName("<Product>Pear</Product>"))
    }
}

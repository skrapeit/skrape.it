package it.skrape.selects.html5

import aStandardTag
import aValidDocument
import it.skrape.selects.ElementNotFoundException
import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.api.expectThrows
import strikt.assertions.containsExactly
import strikt.assertions.isEqualTo

class CustomTagSelectorsKtTest {

    @Test
    fun `can pick html5 custom-tag`() {
        val selector = aValidDocument(aStandardTag("custom-tag")) {
            "header" {
                findFirst {
                    "h1" {
                        findFirst {
                            expectThat(text).isEqualTo("i'm the headline")
                        }
                    }
                }
            }
            "custom-tag" {
                findFirst {
                    expectThat(text).isEqualTo("i'm a custom-tag")
                }
                toCssSelector
            }
        }

        expectThat(selector).isEqualTo("custom-tag")

    }

    @Test
    fun `can pick a custom tag by an explicit selector`() {
        val selector = aValidDocument(aStandardTag("custom-tag")) {
            selection("custom-tag") {
                findFirst {
                    expectThat(text).isEqualTo("i'm a custom-tag")
                }
                toCssSelector
            }
        }
        expectThat(selector).isEqualTo("custom-tag")
    }

    @Test
    fun `can cascade custom tag selectors`() {
        val selector = aValidDocument {
            "div" {
                withId = "schnitzel"
                "bar" {
                    withClass("foobar")
                    toCssSelector
                }
            }
        }
        expectThat(selector).isEqualTo("div#schnitzel bar.foobar")
    }

    @Test
    fun `can cascade custom selector from invoked string`() {
        expectThrows<ElementNotFoundException> {
            aValidDocument {
                "div" {
                    withId = "schnitzel"
                    "bar" {
                        withClass("foobar")
                        "foo" {
                            withAttribute("xxx")
                            toCssSelector
                            findFirst {}
                        }
                    }
                }
            }
        }.get { message }.isEqualTo("""Could not find element "div#schnitzel bar.foobar foo[xxx]"""")
    }

    @Test
    fun `cascading custom selector will return generic type`() {
        val selector = aValidDocument {
            "div" {
                withId = "schnitzel"
                "bar" {
                    withClass("foobar")
                    "foo" {
                        withAttribute("xxx")
                        listOf(toCssSelector)
                    }
                }
            }
        }
        expectThat(selector).containsExactly("div#schnitzel bar.foobar foo[xxx]")
    }
}

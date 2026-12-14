package it.skrape.mockmvc

import it.skrape.matchers.toBe
import it.skrape.matchers.toBeNotPresent
import it.skrape.selects.html5.head
import it.skrape.selects.html5.title
import org.junit.jupiter.api.Test
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController

class MockMvcExtensionTest {

    @Test
    fun `can parse and check a mockMvc response`() {
        val html = "<html><head><title>i'm the title</title></head></html>"
        val mvc = MockMvcBuilders.standaloneSetup(HtmlController(html)).build()

        mvc.perform(get("/page"))
            .andExpect(status().isOk)
            .andExpectHtml {
                titleText toBe "i'm the title"
                findAll(".error").toBeNotPresent
                findFirstOrNull("h2") { text } toBe null
                head { title { findFirst { text toBe "i'm the title" } } }
            }
    }

    @RestController
    private class HtmlController(private val html: String) {
        @GetMapping("/page", produces = [MediaType.TEXT_HTML_VALUE])
        fun page(): String = html
    }
}

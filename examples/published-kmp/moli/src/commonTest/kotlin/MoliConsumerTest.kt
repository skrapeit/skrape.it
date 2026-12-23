package it.skrape.consumer.moli

import it.skrape.browser.extract
import it.skrape.browser.moli.moliBrowser
import it.skrape.browser.skrape
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext

private const val ARTICLE = "http://127.0.0.1:18765/article"

class MoliConsumerTest {
    @Test
    fun awaitsJavaScriptInTheRenderedDocument() = runTest {
        assertEquals("News ✓", withContext(Dispatchers.Default) { articleTitle(ARTICLE) })
    }

    @Test
    fun actionsShareOnePage() = runTest {
        // A virtual clock must not expire the installation deadline during real I/O.
        val title = withContext(Dispatchers.Default) {
            skrape(moliBrowser()) {
                request {
                    url = ARTICLE
                    actions {
                        javascript(
                            """
                            const h = document.querySelector('h1')
                            document.body.insertAdjacentHTML('beforeend', '<input><button>Apply</button>')
                            document.querySelector('button').onclick = () => {
                                h.textContent += ' ' + document.querySelector('input').value
                                h.id = 'updated'
                            }
                            """.trimIndent(),
                        )
                        fill("input", "Kotlin")
                        click("button")
                        waitFor("#updated")
                    }
                }
                extract { "#updated" { text } }
            }
        }
        assertEquals("News Kotlin", title)
    }
}

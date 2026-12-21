import it.skrape.browser.dom.portable.domBrowser
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFailsWith

class PortableTest {
    private val browser = domBrowser()

    @Test
    fun executesRealDomChangesAndTimers() {
        val result = browser.renderHtml("""
            <ul id="shows"></ul>
            <script>
              document.querySelector('#shows').innerHTML = '<li>18:30</li>'
              setTimeout(() => document.querySelector('li').textContent += ' 🍐', 10)
            </script>
        """.trimIndent())
        assertContains(result, "<li>18:30 🍐</li>")
    }

    @Test
    fun sharesMediaQueriesAndStyleParsingWithTheLayoutHost() {
        val html = browser.renderHtml(
            """
            <style media="screen and (min-height: 45em)">p[data-output] { width: 25vw }</style>
            <p data-output></p><script>
              const p = document.querySelector('p')
              p.style.cssText = '--text: "a;b"'
              p.style.height = '20px'
              p.textContent = [matchMedia('(min-height: 720px)').matches, p.offsetWidth,
                p.style.getPropertyValue('--text')].join('/')
            </script>
            """.trimIndent(),
        )
        assertContains(html, """true/320/"a;b"</p>""")
    }

    @Test
    fun preservesQuotedTextAndIsolatesDocuments() {
        browser.renderHtml("<script>globalThis.leaked = 1</script>")
        val result = browser.renderHtml("<p>'); throw 42;//</p><b></b><script>document.querySelector('b').textContent = typeof leaked</script>")
        assertContains(result, "<p>'); throw 42;//</p>")
        assertContains(result, "<b>undefined</b>")
    }

    @Test
    fun dispatchesClicksWithoutHostBindings() {
        val result = browser.renderHtml(
            """<button>Open</button><script>
                const button = document.querySelector("button")
                button.onclick = () => button.textContent = typeof process + "/" + typeof require
            </script>""",
        ) { click("button") }
        assertContains(result, "<button>undefined/undefined</button>")
    }

    @Test
    fun fillsAndSubmitsAFormWithoutInterpretingTheValueAsCode() {
        val html = """
            <input id="query"><p></p>
            <script>
                const input = document.querySelector('#query')
                input.addEventListener('keydown', e => {
                    if (e.key === 'Enter') setTimeout(() => {
                        document.querySelector('p').textContent = input.value
                        document.querySelector('p').id = 'result'
                    }, 300)
                })
            </script>
        """.trimIndent()
        val value = "O'Neil\\'); throw 42;// 🍐"
        val result = browser.renderHtml(html) {
            fill("[id='query']", value)
            pressEnter()
            waitFor("#result")
        }
        assertContains(result, """<p id="result">$value</p>""")
        assertFailsWith<IllegalStateException> { browser.renderHtml("<p></p>") { click("button") } }
    }

    @Test
    fun rejectsScriptFailuresAndOversizedInput() {
        assertFailsWith<IllegalStateException> { browser.renderHtml("<script>throw Error('test')</script>") }
        assertFailsWith<IllegalArgumentException> { browser.renderHtml("a".repeat(1_000_001)) }
        assertFailsWith<IllegalArgumentException> { browser.renderHtml("") { repeat(65) { javascript("") } } }
    }
}

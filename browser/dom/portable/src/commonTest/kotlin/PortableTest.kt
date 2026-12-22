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
    fun walksOnlyMatchingDescendantsOfTheLiveTree() {
        val html = browser.renderHtml(
            """
            <section><i>one</i><!--end--></section><p>outside</p>
            <script>
              const root = document.querySelector('section')
              const walker = document.createTreeWalker(root, NodeFilter.SHOW_TEXT | NodeFilter.SHOW_COMMENT)
              const first = walker.nextNode()
              if (first !== root.firstChild.firstChild) throw Error('text identity')
              root.firstChild.append('two')
              const labels = [first.data, walker.nextNode().data, walker.nextNode().data]
              if (walker.nextNode() !== null || walker.currentNode !== root.lastChild) throw Error('scope')
              document.querySelector('p').textContent = labels.join('/')
            </script>
            """.trimIndent(),
        )
        assertContains(html, "<p>one/two/end</p>")
    }

    @Test
    fun clonesNestedTemplateContentsWithoutSharingNodesOrAttributes() {
        val html = browser.renderHtml(
            """
            <template><div id="source"><template><b>book</b></template><!--end--></div></template><p></p>
            <script>
              const source = document.querySelector('template').content
              const copy = document.importNode(source, true)
              if (!(copy instanceof DocumentFragment) || copy.cloneNode().firstChild) throw Error('fragment')
              const child = copy.firstChild
              child.id = 'copy'
              child.firstChild.content.firstChild.textContent = 'sale'
              child.lastChild.data = 'done'
              const original = source.firstChild
              document.querySelector('p').textContent = [
                original.id, original.firstChild.content.firstChild.textContent, original.lastChild.data,
                child.id, child.firstChild.content.firstChild.textContent, child.lastChild.data
              ].join('/')
            </script>
            """.trimIndent(),
        )
        assertContains(html, "<p>source/book/end/copy/sale/done</p>")
    }

    @Test
    fun upgradesClonedCustomElementsBeforeConnectingThem() {
        val html = browser.renderHtml(
            """
            <main><book-card>sale</book-card></main><p></p>
            <script>
              const calls = []
              customElements.define('book-card', class extends HTMLElement {
                constructor() { super(); calls.push(this.textContent) }
                connectedCallback() { calls.push('connected') }
              })
              calls.length = 0
              const copy = document.querySelector('main').cloneNode(true)
              calls.push('copied')
              document.body.append(copy)
              document.querySelector('p').textContent = calls.join('/')
            </script>
            """.trimIndent(),
        )
        assertContains(html, "<p>sale/copied/connected</p>")
    }

    @Test
    fun comparesFragmentsByStructureAndVisibleAttributes() {
        val html = browser.renderHtml(
            """
            <template><b hidden>one</b><!--two--></template><p></p>
            <script>
              const fragment = document.querySelector('template').content
              const copy = document.createDocumentFragment()
              if (copy.isEqualNode(document.createElement('div'))) throw Error('node type')
              const bold = document.createElement('b')
              bold.setAttribute('hidden', '')
              bold.textContent = 'one'
              copy.append(bold, new Comment('two'))
              if (!fragment.isEqualNode(copy)) throw Error('template content')
              copy.lastChild.replaceWith('two')
              if (fragment.isEqualNode(copy)) throw Error('comment vs text')
              bold.removeAttribute('hidden')
              bold.setAttribute('other', '')
              if (fragment.firstChild.isEqualNode(bold)) throw Error('missing vs empty attribute')
              const svg = document.createElementNS('http://www.w3.org/2000/svg', 'a')
              if (svg.isEqualNode(document.createElement('a'))) throw Error('namespace')
              document.querySelector('p').textContent = 'matched'
            </script>
            """.trimIndent(),
        )
        assertContains(html, "<p>matched</p>")
    }

    @Test
    fun tracksTreeRootsAcrossShadowBoundariesAndMoves() {
        val html = browser.renderHtml(
            """
            <section></section><p></p>
            <script>
              const host = document.querySelector('section')
              const root = host.attachShadow({mode: 'closed'})
              const text = root.appendChild(new Text('leaf'))
              const composed = () => text.getRootNode({composed: true})
              if (!text.isConnected || composed() !== document) throw Error('connected shadow')
              if (text.getRootNode() !== root || !root.contains(text) || host.contains(text)) throw Error('scope')
              host.remove()
              if (text.isConnected || composed() !== host) throw Error('detached host')
              text.remove()
              if (text.getRootNode() !== text || root.contains(text)) throw Error('detached text')
              document.querySelector('p').append(text)
            </script>
            """.trimIndent(),
        )
        assertContains(html, "<p>leaf</p>")
    }

    @Test
    fun skipsTextAndCommentsWhenCountingAndFindingElements() {
        val html = browser.renderHtml(
            """
            <main><i></i>text<!--gap--><b></b></main><p></p>
            <script>
              const parent = document.querySelector('main')
              const first = parent.firstChild, last = parent.lastChild
              if (first.nextElementSibling !== last || last.previousElementSibling !== first) throw Error('gap')
              if (parent.childElementCount !== 2) throw Error('count')
              last.remove()
              if (first.nextElementSibling === null) document.querySelector('p').textContent = parent.childElementCount
            </script>
            """.trimIndent(),
        )
        assertContains(html, "<p>1</p>")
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

package it.skrape.browser.dom

import it.skrape.browser.htmlDocument
import it.skrape.matchers.toBe
import it.skrape.matchers.toHaveInnerHtml
import it.skrape.matchers.toMatchHtml
import kotlinx.html.a
import kotlinx.html.b
import kotlinx.html.h1
import kotlinx.html.id
import kotlinx.html.lang
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.assertions.isEqualTo

@Tag("dom-runtime")
internal class HydrationTest {
    private val site = LocalPage()

    @Test
    suspend fun hydrationCanDeclareSvgNamespacesAndWriteQualifiedAttributes() {
        val page = site.visit(
            """
            <body><script>
              const svg = document.createElementNS('http://www.w3.org/2000/svg', 'svg')
              const xmlns = 'http://www.w3.org/2000/xmlns/'
              const link = 'http://www.w3.org/1999/xlink'
              const xml = 'http://www.w3.org/XML/1998/namespace'
              svg.setAttributeNS(xmlns, 'xmlns', svg.namespaceURI)
              svg.setAttributeNS(xmlns, 'xmlns:xlink', link)
              svg.setAttributeNS(link, 'xlink:href', '#mark')
              svg.setAttributeNS(xml, 'xml:lang', 'de')
              svg.setAttributeNS(null, 'id', 'mark')
              const values = [svg.getAttribute('xmlns') === svg.namespaceURI,
                svg.getAttributeNS(xmlns, 'xlink') === link, svg.getAttributeNS(link, 'href'),
                svg.getAttributeNS(null, 'href'), svg.getAttributeNS(xml, 'lang'), svg.id]
              svg.removeAttributeNS(link, 'href')
              values.push(svg.hasAttribute('xlink:href'))
              document.body.appendChild(svg)
              document.title = values.join('/')
            </script></body>
            """.trimIndent(),
        )
        page.htmlDocument {
            titleText toBe "true/true/#mark//de/mark/false"
            findSingle("svg#mark").attribute("xmlns:xlink") toBe "http://www.w3.org/1999/xlink"
        }
    }

    @Test
    suspend fun preservesStyleTextAcrossHydrationAndEdits() {
        val page = site.visit(
            """
            <style>  a::before{content:"&amp;"}  </style>
            <script>
              const style = document.querySelector('style')
              const css = '  a::before{content:"&amp;"}  '
              const matches = [style.textContent === css]
              const original = style.firstChild
              style.insertBefore(document.createTextNode('b{}'), original)
              style.appendChild(document.createComment('ignored'))
              style.appendChild(document.createTextNode('c{}'))
              matches.push(style.textContent === 'b{}' + css + 'c{}')
              original.data = 'd{}'
              matches.push(style.textContent === 'b{}d{}c{}')
              style.textContent = 'e{}'
              matches.push(style.textContent === 'e{}')
              document.title = matches.join('/')
            </script>
            """.trimIndent(),
        )
        page.htmlDocument { titleText } toBe "true/true/true/true"
    }

    @Test
    suspend fun ordersNodesAfterHydrationAndReparenting() {
        val page = site.visit(
            """
            <main><b>a</b><i>b</i></main><aside>c</aside>
            <script>
              const [main, b, i, aside] = document.querySelectorAll('main,b,i,aside')
              const a = b.firstChild, c = aside.firstChild
              const order = () => [c, i, a].sort((x, y) =>
                x.compareDocumentPosition(y) & Node.DOCUMENT_POSITION_FOLLOWING ? -1 : 1
              ).map(n => n.textContent).join('')
              const result = [order(), a.compareDocumentPosition(a), a.compareDocumentPosition(main),
                main.compareDocumentPosition(a), i.compareDocumentPosition(b), b.compareDocumentPosition(i)]
              main.insertBefore(aside, b)
              result.push(order())
              aside.remove()
              const detached = a.compareDocumentPosition(c)
              result.push(detached === b.compareDocumentPosition(aside),
                detached === (c.compareDocumentPosition(a) ^ 6), detached & 33)
              try { b.compareDocumentPosition(null) } catch (e) { result.push(e.name) }
              document.title = result.join('/')
            </script>
            """.trimIndent(),
        )
        page.htmlDocument { titleText } toBe "abc/0/10/20/2/4/cab/true/true/33/TypeError"
    }

    @Test
    suspend fun reportsOnlyTheInsertedNodesInDocumentOrder() {
        val page = site.visit(
            """
            <main><i></i></main><script>
              const parent = document.querySelector('main')
              const anchor = parent.firstChild
              const observer = new MutationObserver(() => {})
              observer.observe(parent, { childList: true, subtree: true })
              anchor.insertAdjacentHTML('beforebegin', 'text<!--gap--><b></b>')
              anchor.insertAdjacentHTML('afterbegin', '<em></em>')
              anchor.insertAdjacentHTML('afterend', '')
              const records = observer.takeRecords()
              const [outside, inside] = records
              if (records.length === 2 && outside.target === parent && inside.target === anchor &&
                  outside.addedNodes[2] === anchor.previousSibling && inside.addedNodes[0] === anchor.firstChild)
                document.title = outside.addedNodes.map(n => n.nodeName).join('/')
            </script>
            """.trimIndent(),
        )
        page.htmlDocument { titleText } toBe "#text/#comment/B"
    }

    @Test
    suspend fun keepsServerContentWhenTheClientTreeMatches() {
        val page = site.visit(
            """
            <main><h1 lang="en" id="name">Book <b>shop</b><!--end--></h1></main>
            <script>
              const heading = document.querySelector('h1')
              const expected = document.createElement('main')
              expected.innerHTML = '<h1 id="name" lang="en">Book <b>shop</b><!--end--></h1>'
              const copy = expected.firstElementChild
              if (!heading.isEqualNode(copy)) heading.remove()
              const same = () => heading.isEqualNode(copy)
              const values = [heading.isEqualNode(null), same()]
              copy.setAttribute('lang', 'fr')
              values.push(same())
              copy.setAttribute('lang', 'en')
              copy.lastChild.data = 'changed'
              values.push(same())
              copy.lastChild.data = 'end'
              copy.firstElementChild.textContent = 'sale'
              values.push(same())
              document.title = values.join('/')
            </script>
            """.trimIndent(),
        )
        page.htmlDocument {
            titleText toBe "false/true/false/false/false"
            findSingle("main > h1#name") toMatchHtml {
                h1 {
                    id = "name"
                    lang = "en"
                    +"Book "
                    b { +"shop" }
                    comment("end")
                }
            }
        }
    }

    @Test
    suspend fun preservesDuplicateParametersWithoutLeakingMutableEntries() {
        val page = site.visitScript(
            """
            const url = new URL('https://scripts.test/?q=red&sort=asc&q=blue')
            const params = url.searchParams
            const values = [params.size, [...params.keys()], params.getAll('q')]
            params.entries().next().value[1] = 'ignored'
            values.push([...params.values()])
            params.set('q', 'green')
            document.title = [...values, url.search].join('/')
            """,
        )
        page.htmlDocument { titleText } toBe "3/q,sort,q/red,blue/red,asc,blue/?q=green&sort=asc"
    }

    @Test
    suspend fun reflectsDialogStateAndExposesIndependentStorageAreas() {
        val page = site.visit(
            """
            <dialog open="initial"></dialog><video></video><template></template>
            <script>
              const dialog = document.querySelector('dialog')
              const values = [window.name, dialog instanceof HTMLDialogElement,
                document.querySelector('video') instanceof HTMLMediaElement,
                document.querySelector('template') instanceof HTMLTemplateElement]
              dialog.toggleAttribute('open', true)
              values.push(dialog.getAttribute('open'), dialog.open, dialog.toggleAttribute('open'), dialog.open)
              dialog.open = true
              Storage.prototype.setItem.call(localStorage, 'count', 42)
              values.push(dialog.hasAttribute('open'), localStorage instanceof Storage,
                localStorage.getItem('count'), sessionStorage.length)
              document.title = values.join('/')
            </script>
            """.trimIndent(),
        )
        page.htmlDocument { titleText } toBe "/true/true/true/initial/true/false/false/true/true/42/0"
    }

    @Test
    suspend fun hidesClosedShadowInternalsOutsideTheEventAndDiscardsThePath() {
        val page = site.visit(
            """
            <div></div>
            <script>
              const host = document.querySelector('div')
              const root = host.attachShadow({ mode: 'closed' })
              const child = root.appendChild(document.createElement('button'))
              const event = new Event('select', { bubbles: true, composed: true })
              const values = []
              child.addEventListener('select', e => values.push(e.composedPath()[0] === child))
              host.addEventListener('select', e => values.push(e.composedPath()[0] === host))
              child.dispatchEvent(event)
              document.title = [...values, event.composedPath().length].join('/')
            </script>
            """.trimIndent(),
        )
        page.htmlDocument { titleText } toBe "true/true/0"
    }

    @Test
    suspend fun loadsRoutesLocallyWhenTheBrowserDoesNotSupportPrefetch() {
        val page = site.visit(
            """
            <h1>Overview</h1>
            <script>
              const link = document.createElement('link')
              const rel = link.relList
              link.rel = 'alternate'
              rel.add('stylesheet')
              const supported = rel.supports('stylesheet') && !rel.supports('prefetch')
              if (!supported || !rel.contains('alternate')) document.querySelector('h1').remove()
              document.title = link.rel
            </script>
            """.trimIndent(),
        )
        page.htmlDocument {
            titleText toBe "alternate stylesheet"
            findSingle("h1") toMatchHtml { h1 { +"Overview" } }
        }
    }

    @Test
    suspend fun upgradesCustomElementsWithPrivateRolesAndCommentMarkers() {
        val page = site.visit(
            """
            <menu-panel><span><!--route--></span></menu-panel>
            <script>
              customElements.define('menu-panel', class extends HTMLElement {
                constructor() {
                  super()
                  const state = this.attachInternals()
                  state.role = 'menu'
                  const root = this.attachShadow({mode: 'closed'})
                  const walker = document.createTreeWalker(this, NodeFilter.SHOW_COMMENT)
                  const result = [walker.nextNode().data, state.role, state.shadowRoot === root]
                  try { this.attachInternals() } catch (e) { result.push(e.name) }
                  document.title = result.join('/')
                }
              })
            </script>
            """.trimIndent(),
        )
        page.htmlDocument { titleText } toBe "route/menu/true/NotSupportedError"
    }

    @Test
    suspend fun keepsNativeSchedulingWhenAPageInstallsItsOwnPromise() {
        val page = site.visit(
            """
            <main></main>
            <script>
              const list = document.querySelector('main')
              new MutationObserver(() => { document.title = list.textContent }).observe(list, { childList: true })
              Promise.prototype.constructor = {
                get [Symbol.species]() { throw Error('replaced species') }
              }
              window.Promise = { resolve() { throw Error('replaced') } }
              queueMicrotask(() => list.appendChild(document.createTextNode('ready')))
            </script>
            """.trimIndent(),
        )
        page.htmlDocument { titleText } toBe "ready"
    }

    @Test
    suspend fun appendsRowsFromScriptAndFetchInSourceOrder() {
        val page = site.visit(
            """
            <main></main>
            <script>
              const list = document.querySelector('main')
              const add = name => {
                const link = document.createElement('a')
                link.setAttribute('href', './' + name)
                link.textContent = name
                list.appendChild(link)
              }
              add('first')
              fetch('/rows').then(response => response.json()).then(rows => rows.forEach(add))
            </script>
            """.trimIndent(),
            "/rows" to """["second","first"]""",
        )
        expectThat(site.requests.toList()).isEqualTo(listOf("/", "/rows"))
        page.htmlDocument {
            findSingle("main") toHaveInnerHtml {
                for (name in listOf("first", "second", "first")) a(href = "./$name") { +name }
            }
        }
    }
}

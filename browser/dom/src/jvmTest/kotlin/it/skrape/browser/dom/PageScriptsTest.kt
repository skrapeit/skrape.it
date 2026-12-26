package it.skrape.browser.dom

import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserRequest
import it.skrape.browser.htmlDocument
import it.skrape.matchers.toBe
import kotlinx.coroutines.delay
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.api.expectThrows
import strikt.assertions.isEqualTo

@Tag("dom-runtime")
internal class PageScriptsTest {
    private val site = LocalPage()

    @Test
    suspend fun preservesXmlSelectorsWhenDetachingASubtree() {
        val page = site.visitScript(
            """
            const xml = new DOMParser().parseFromString('<r><Item><Part>A</Part></Item></r>', 'application/xml')
            const item = xml.querySelector('Item')
            item.remove()
            const text = item.querySelector('Part')?.textContent
            document.title = [item.matches('Item'), item.matches('item'), text].join('/')
            """.trimIndent(),
        )
        expectThat(page.htmlDocument { titleText }).isEqualTo("true/false/A")
    }

    @Test
    suspend fun cachesTagSelectorsSeparatelyForHtmlAndXml() {
        val page = site.visitScript(
            """
            const parser = new DOMParser()
            const markup = '<root><Item>A</Item><item>B</item></root>'
            const html = parser.parseFromString(markup, 'text/html')
            const xml = parser.parseFromString(markup, 'application/xml')
            const values = (doc, selector) => Array.from(doc.querySelectorAll(selector), el => el.textContent).join('')
            document.title = [
              values(html, 'Item'), values(xml, 'Item'),
              values(xml, 'ITEM'), values(html, 'ITEM')
            ].join('/')
            """.trimIndent(),
        )
        expectThat(page.htmlDocument { titleText }).isEqualTo("AB/A//AB")
    }

    @Test
    suspend fun snapshotMatchesDomTextAroundInertTemplates() {
        val page = site.visit(
            """
            <main>A<template>B<template>nested</template></template>C</main>
            <script>document.title = document.querySelector("main").textContent</script>
            """.trimIndent(),
        )
        page.htmlDocument {
            expectThat(titleText).isEqualTo("AC")
            expectThat(findSingle("main").textContent).isEqualTo(titleText)
        }
    }

    @Test
    suspend fun loadsScriptsInOrderAndKeepsInnerHtmlInert() {
        val page = site.visit(
            """
            <base href="/assets/"><body><script>
              const inline = document.createElement('script')
              inline.text = "document.title = 'inline'"
              document.body.append(inline)
              const script = document.createElement('script')
              script.src = 'first.js'
              script.onload = () => {
                const child = document.head.appendChild(document.createElement('script'))
                child.src = 'second.js'
              }
              const container = document.createElement('div')
              container.innerHTML = '<script src="/inert.js"><'+'/script>'
              const nested = container.appendChild(document.createElement('div'))
              nested.append(script)
              document.body.append(container)
              document.head.append(script)
            </script>
            """.trimIndent(),
            "/assets/first.js" to "document.title += ':' + document.currentScript.src.split('/').pop()",
            "/assets/second.js" to "document.title += ':done'",
        )
        page.htmlDocument { titleText } toBe "inline:first.js:done"
        expectThat(site.requests.toList()).isEqualTo(listOf("/", "/assets/first.js", "/assets/second.js"))
    }

    @Test
    suspend fun restoresTheCurrentScriptAfterACustomElementRunsAnInlineScript() {
        val page = site.visit(
            """
            <book-card></book-card>
            <script id="outer">
              const card = document.querySelector('book-card')
              customElements.define('book-card', class extends HTMLElement {
                connectedCallback() {
                  const script = document.createElement('script')
                  script.id = 'inner'
                  script.text = 'document.title += document.currentScript.id'
                  this.append(script)
                }
              })
              if (card === document.querySelector('book-card')) document.title += '/' + document.currentScript.id
            </script>
            """.trimIndent(),
        )
        page.htmlDocument { titleText } toBe "inner/outer"
    }

    @Test
    suspend fun supportsInlineCustomPropertiesBeforeDecidingWhetherToNavigate() {
        val page = site.visit("""
            <body style="--brand: red"><b style="color: var(--brand); opacity: var(--alpha, 0.5)"></b>
            <script>
              if (!window.CSS || !CSS.supports('color', 'var(--brand)') ||
                  !CSS.supports('(--brand: blue)') || CSS.supports('unknown', 'var(--brand)')) {
                location.replace('/unsupported')
              }
              const style = getComputedStyle(document.querySelector('b'))
              document.title = style.color + ':' + style.getPropertyValue('opacity') + ':' + CSS.escape('a.b')
            </script>
        """.trimIndent())
        page.htmlDocument { titleText } toBe "red:0.5:a\\.b"
        expectThat(site.requests.toList()).isEqualTo(listOf("/"))
    }

    @Test
    suspend fun preservesCssValuesWhenScriptsEditAnotherDeclaration() {
        val page = site.visitScript("""
            const el = document.createElement('div')
            const texture = 'url("data:image/svg+xml;utf8,a;b")'
            el.style.cssText = 'background-image: ' + texture + '; --Note: "a;b:c"; WIDTH: 10px'
            el.style.height = '24px'
            el.style.removeProperty('width')
            if (el.style.backgroundImage !== texture || el.style.getPropertyValue('--Note') !== '"a;b:c"')
              throw Error('A CSS value was split at an embedded semicolon')
            if (el.style.getPropertyValue('--note') || el.style.width) throw Error('Unexpected declaration')
            document.title = el.style.height
        """)
        page.htmlDocument { titleText } toBe "24px"
    }

    @Test
    suspend fun evaluatesStyleAndScriptMediaQueriesAgainstTheSameViewport() {
        val page = site.visit("""
            <style media="only screen and (min-width: 80em)">main { width: 25vw }</style>
            <style media="print, (max-height: 719px)">main { display: none }</style>
            <main></main>
            <script>
              const matches = Array.from(document.querySelectorAll('style'), s => matchMedia(s.media).matches)
              document.title = matches.join(',') + ':' + document.querySelector('main').offsetWidth
            </script>
        """.trimIndent())
        page.htmlDocument { titleText } toBe "true,false:320"
    }

    @Test
    suspend fun resolvesLinksAgainstTheFirstBaseAcrossMutations() {
        val page = site.visit("""
            <base href="/one/"><base href="/two/"><a href="next"></a>
            <script>
              const link = document.querySelector('a')
              const base = document.querySelector('base')
              const urls = [link.href]
              base.href = '/three/'
              urls.push(link.href)
              base.remove()
              urls.push(link.href)
              document.querySelector('base').removeAttribute('href')
              urls.push(link.href)
              document.title = urls.map(url => new URL(url).pathname).join(',')
            </script>
        """.trimIndent())
        page.htmlDocument { titleText } toBe "/one/next,/three/next,/two/next,/next"
    }

    @Test
    suspend fun batchesInitialSizeObservationsAndHonorsUnobserve() {
        val page = site.visit("""
            <body><button></button><script>
              const observer = new ResizeObserver((entries, self) => {
                document.title += entries.length + ':' + entries[0].target.tagName + ':' + entries[0].contentRect.width
                self.disconnect()
              })
              observer.observe(document.body)
              observer.observe(document.body)
              const button = document.querySelector('button')
              observer.observe(button)
              observer.unobserve(button)
            </script>
        """.trimIndent())
        page.htmlDocument { titleText } toBe "1:BODY:1264"
    }

    @Test
    suspend fun detachedScriptsDoNotConsumeTheBridgeBudgetOnUnrelatedInsertions() {
        val page = site.visit("""
            <body><script>
              for (let i = 0; i < 250; i++) document.createElement('script')
              for (let i = 0; i < 1000; i++) {
                const span = document.createElement('span')
                span.textContent = i
                document.body.append(span)
              }
              document.title = document.querySelectorAll('span').length.toString()
            </script>
        """.trimIndent())
        page.htmlDocument { titleText } toBe "1000"
    }

    @Test
    suspend fun deniesUnapprovedScriptsAndDeliversTheirErrorEvent() {
        val page = site.visit("<body>") {
            actions {
                javascript("""
                    const script = document.createElement('script')
                    script.onerror = () => document.title = 'denied'
                    script.src = 'https://other.test/script.js'
                    document.head.append(script)
                """)
            }
        }
        page.htmlDocument { titleText } toBe "denied"
        expectThat(site.requests.toList()).isEqualTo(listOf("/"))
    }

    @Test
    suspend fun resumesActionsAfterPageAndActionNavigations() {
        val page = site.visit(
            """<script>location.replace('/one')</script><script src="/stale.js"></script>""",
            "/one" to "<body id=first>",
            "/two" to "<body id=last>",
        ) {
            actions {
                waitFor("#first")
                javascript("window.location.href = 'two'")
                waitFor("#last")
            }
        }
        expectThat(page.url).isEqualTo("${site.origin}/two")
        expectThat(site.requests.toList()).isEqualTo(listOf("/", "/one", "/two"))
    }

    @Test
    fun scriptNavigationCannotLeaveTheDocumentOrigin() {
        expectThrows<BrowserFailure> { site.visit("<script>location.assign('https://other.test/')</script>") }
        expectThat(site.requests.toList()).isEqualTo(listOf("/"))
    }

    @Test
    suspend fun traversesSameDocumentHistoryWithoutFetching() {
        val page = site.visit("""
            <body><script>
              addEventListener('hashchange', e => document.title += 'hash')
              addEventListener('popstate', e => document.title += e.state.view)
              history.replaceState({view: 'start'}, '', '/page')
              history.pushState({view: 'next'}, '', '/page#next')
              history.back()
            </script>
        """.trimIndent()) {
            actions {
                javascript("location.hash = 'last'")
            }
        }
        expectThat(page.url).isEqualTo("${site.origin}/page#last")
        page.htmlDocument { titleText } toBe "starthashhash"
        expectThat(site.requests.toList()).isEqualTo(listOf("/"))
    }

    @Test
    suspend fun resolvesByReferrerAndFallsBackThroughEnclosingScopes() {
        val page = site.visit(
            """
            <base href="/assets/">
            <script type="importmap">
            {
              "imports": { "pkg/": "./lib/", "x": "./global.mjs" },
              "scopes": {
                "./app/": { "x": "./local.mjs" },
                "./app/sub/": { "./old.mjs": "./new.mjs" }
              }
            }
            </script>
            <script type="module" src="app/sub/main.mjs"></script>
            """.trimIndent(),
            "/assets/app/sub/main.mjs" to """
                import a from 'x'
                import b from '../../old.mjs'
                import c from 'pkg/name.mjs'
                document.title = [a,b,c].join('/')
            """.trimIndent(),
            "/assets/local.mjs" to "export default 'local'",
            "/assets/new.mjs" to "export default 'new'",
            "/assets/lib/name.mjs" to "export default 'lib'",
        )
        page.htmlDocument { titleText } toBe "local/new/lib"
    }

    @Test
    suspend fun aSlowDependencyLeavesTimeForTheModuleBody() {
        val backend = DomBackend(BundledRenderer(), { request ->
            if (request.url == site.origin + "/") {
                response(
                    """<script type="module">import { label } from './slow.mjs'; document.title = label</script>""",
                )
            } else {
                delay(600)
                response("for(let i = 0; i < 50000; i++) {} export const label = 'ready'")
            }
        })
        backend.render(BrowserRequest(site.origin + "/")).htmlDocument { titleText } toBe "ready"
    }

    @Test
    suspend fun dynamicModulesResolveBareNamesAndRelativeImportsAndShareTheirRegistry() {
        val page = site.visit(
            """
            <base href="/assets/">
            <script type="importmap">{"imports":{"tools/":"./lib/","title":"./title.mjs"}}</script>
            <script>
              const tag = document.createElement('script')
              tag.type = 'module'
              tag.src = 'main.mjs'
              tag.onload = async () => {
                const { title } = await import('title')
                document.title += title
              }
              document.head.append(tag)
            </script>
            """.trimIndent(),
            "/assets/main.mjs" to "import { title } from 'title'; document.title = title",
            "/assets/title.mjs" to "import { name } from 'tools/name.mjs'; export const title = name",
            "/assets/lib/name.mjs" to "export { name } from './value.mjs'",
            "/assets/lib/value.mjs" to "export const name = 'ok'",
        )
        page.htmlDocument { titleText } toBe "okok"
    }
}

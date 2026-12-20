package it.skrape.browser.dom

import it.skrape.browser.BrowserFailure
import it.skrape.browser.htmlDocument
import it.skrape.matchers.toBe
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.api.expectThrows
import strikt.assertions.isEqualTo

@Tag("dom-runtime")
internal class PageScriptsTest {
    private val site = LocalPage()

    @Test
    fun loadsScriptsInOrderAndKeepsInnerHtmlInert() = runBlocking<Unit> {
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
    fun supportsInlineCustomPropertiesBeforeDecidingWhetherToNavigate() = runBlocking<Unit> {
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
    fun resolvesLinksAgainstTheFirstBaseAcrossMutations() = runBlocking<Unit> {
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
    fun batchesInitialSizeObservationsAndHonorsUnobserve() = runBlocking<Unit> {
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
    fun detachedScriptsDoNotConsumeTheBridgeBudgetOnUnrelatedInsertions() = runBlocking<Unit> {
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
    fun deniesUnapprovedScriptsAndDeliversTheirErrorEvent() = runBlocking<Unit> {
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
    fun resumesActionsAfterPageAndActionNavigations() = runBlocking<Unit> {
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
    fun scriptNavigationCannotLeaveTheDocumentOrigin() = runBlocking<Unit> {
        expectThrows<BrowserFailure> { site.visit("<script>location.assign('https://other.test/')</script>") }
        expectThat(site.requests.toList()).isEqualTo(listOf("/"))
    }

    @Test
    fun traversesSameDocumentHistoryWithoutFetching() = runBlocking<Unit> {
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
    fun dynamicModulesResolveBareNamesAndRelativeImportsAndShareTheirRegistry() = runBlocking<Unit> {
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

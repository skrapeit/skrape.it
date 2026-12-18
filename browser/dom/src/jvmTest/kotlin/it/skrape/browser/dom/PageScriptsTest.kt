package it.skrape.browser.dom

import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserSnapshot
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledOnOs
import org.junit.jupiter.api.condition.OS
import strikt.api.expectThat
import strikt.api.expectThrows
import strikt.assertions.contains
import strikt.assertions.isEmpty
import strikt.assertions.isEqualTo

private const val SITE = "https://scripts.test"

internal open class LocalPage protected constructor(engine: ScriptEngine) {
    private val worker = BundledRenderer(engine)
    protected val requests = mutableListOf<String>()

    protected suspend fun visit(
        html: String,
        vararg resources: Pair<String, String>,
        configure: BrowserRequest.() -> Unit = {},
    ): BrowserSnapshot {
        val pages = mapOf("/" to html, *resources)
        val browser = DomBackend(worker, { request ->
            val path = request.url.removePrefix(SITE)
            requests += path
            response(pages.getValue(path))
        })
        val trace = browser.renderWithTrace(BrowserRequest("$SITE/").apply(configure))
        expectThat(trace.scriptErrors).isEmpty()
        return trace.snapshot
    }
}

internal sealed class PageScriptContract(engine: ScriptEngine) : LocalPage(engine) {
    @Test
    fun loadsScriptsInOrderAndKeepsInnerHtmlInert() = runBlocking<Unit> {
        val page = visit(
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
        expectThat(page.html).contains("<title>inline:first.js:done</title>")
        expectThat(requests.toList()).isEqualTo(listOf("/", "/assets/first.js", "/assets/second.js"))
    }

    @Test
    fun supportsInlineCustomPropertiesBeforeDecidingWhetherToNavigate() = runBlocking<Unit> {
        val page = visit("""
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
        expectThat(page.html).contains("<title>red:0.5:a\\.b</title>")
        expectThat(requests.toList()).isEqualTo(listOf("/"))
    }

    @Test
    fun resolvesLinksAgainstTheFirstBaseAcrossMutations() = runBlocking<Unit> {
        val page = visit("""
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
        expectThat(page.html).contains("<title>/one/next,/three/next,/two/next,/next</title>")
    }

    @Test
    fun batchesInitialSizeObservationsAndHonorsUnobserve() = runBlocking<Unit> {
        val page = visit("""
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
        expectThat(page.html).contains("<title>1:BODY:1280</title>")
    }

    @Test
    fun detachedScriptsDoNotConsumeTheBridgeBudgetOnUnrelatedInsertions() = runBlocking<Unit> {
        val page = visit("""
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
        expectThat(page.html).contains("<title>1000</title>")
    }

    @Test
    fun deniesUnapprovedScriptsAndDeliversTheirErrorEvent() = runBlocking<Unit> {
        val page = visit("<body>") {
            actions {
                javascript("""
                    const script = document.createElement('script')
                    script.onerror = () => document.title = 'denied'
                    script.src = 'https://other.test/script.js'
                    document.head.append(script)
                """)
            }
        }
        expectThat(page.html).contains("<title>denied</title>")
        expectThat(requests.toList()).isEqualTo(listOf("/"))
    }

    @Test
    fun resumesActionsAfterPageAndActionNavigations() = runBlocking<Unit> {
        val page = visit(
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
        expectThat(page.url).isEqualTo("$SITE/two")
        expectThat(requests.toList()).isEqualTo(listOf("/", "/one", "/two"))
    }

    @Test
    fun scriptNavigationCannotLeaveTheDocumentOrigin() = runBlocking<Unit> {
        expectThrows<BrowserFailure> { visit("<script>location.assign('https://other.test/')</script>") }
        expectThat(requests.toList()).isEqualTo(listOf("/"))
    }

    @Test
    fun traversesSameDocumentHistoryWithoutFetching() = runBlocking<Unit> {
        val page = visit("""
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
        expectThat(page.url).isEqualTo("$SITE/page#last")
        expectThat(page.html).contains("<title>starthashhash</title>")
        expectThat(requests.toList()).isEqualTo(listOf("/"))
    }
}

@Tag("dom-runtime")
@EnabledOnOs(OS.MAC)
internal class JavaScriptCorePageScriptsTest : PageScriptContract(ScriptEngine.JAVA_SCRIPT_CORE)

@Tag("dom-runtime")
internal class QuickJsPageScriptsTest : PageScriptContract(ScriptEngine.QUICK_JS) {
    @Test
    fun dynamicModulesResolveBareNamesAndRelativeImportsAndShareTheirRegistry() = runBlocking<Unit> {
        val page = visit(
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
        expectThat(page.html).contains("<title>okok</title>")
    }
}

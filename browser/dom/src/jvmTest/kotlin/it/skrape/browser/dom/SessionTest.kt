package it.skrape.browser.dom

import it.skrape.browser.*
import it.skrape.core.htmlDocument
import it.skrape.fetcher.SkrapeResponse
import it.skrape.matchers.toBe
import kotlinx.coroutines.*
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.api.expectThrows
import strikt.assertions.isEmpty
import strikt.assertions.isEqualTo
import strikt.assertions.isNull
import strikt.assertions.isTrue
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

private const val ORIGIN = "http://localhost:8100"

internal fun response(html: String, status: Int = 200, vararg headers: Pair<String, String>) = SkrapeResponse(
    body = html,
    status = SkrapeResponse.Status(status, "test"),
    contentType = "text/html",
    headers = headers.groupBy({ it.first }, { it.second }),
    cookies = emptyList(),
)

@Tag("dom-runtime")
internal class SessionTest {
    private val worker = BundledRenderer(parallelism = 2)

    @Test
    suspend fun scriptGetsExposeTheApprovedFinalResponseWithoutRepeatingRequests() {
        val page = """
            <script>
              const xhr = path => new Promise(resolve => {
                const req = new XMLHttpRequest()
                req.open('GET', path)
                req.onload = () => resolve([req.status, req.responseURL, req.responseText].join('|'))
                req.send()
              })
              async function readResponses() {
                const empty = await fetch('/empty')
                const copy = (await fetch('/start')).clone()
                const results = await Promise.all([xhr('/empty'), xhr('/start')])
                document.title = [empty.status, empty.redirected, empty.url, await empty.text(),
                  copy.status, copy.redirected, copy.url, await copy.text(),
                  ...results].join('|')
              }
              readResponses()
            </script>
        """.trimIndent()
        val trace = DomBackend(worker, { request ->
            when (request.url) {
                "$ORIGIN/" -> response(page)
                "$ORIGIN/empty" -> response("", 204)
                "$ORIGIN/start" -> response("", 302, "Location" to "/final?item=1#fragment")
                "$ORIGIN/final?item=1" -> response("ok", 206)
                else -> error("Unexpected URL")
            }
        }).renderWithTrace(BrowserRequest("$ORIGIN/"))
        expectThat(trace.scriptErrors).isEmpty()
        expectThat(trace.responses.map { it.status }).isEqualTo(listOf(200, 204, 302, 206, 204, 302, 206))
        trace.snapshot.htmlDocument { titleText } toBe "204|false|$ORIGIN/empty||206|true|$ORIGIN/final?item=1|ok|" +
                "204|$ORIGIN/empty||206|$ORIGIN/final?item=1|ok"
    }

    @Test
    suspend fun enterSubmitsSuccessfulGetControlsInDocumentOrder() {
        val page = """
            <base href="/one/">
            <form id="search" action="find?old=1">
              <input id="text" name="q">
              <input type="checkbox" name="skip" value="no">
              <input type="checkbox" name="visible" checked>
              <input type="radio" name="choice" value="a">
              <input type="radio" name="choice" value="b" checked>
              <textarea name="note">ok</textarea>
              <select name="item" multiple>
                <option value="aa" selected>A</option>
                <option value="bb" selected disabled>B</option>
                <option value="cc" selected>C</option>
              </select>
              <input name="skip" disabled>
              <input type="submit" name="skip">
            </form>
            <input name="last" form="search" value="1">
        """.trimIndent()
        val browser = DomBackend(worker, { response(if (it.url == "$ORIGIN/") page else "<p>done") })
        val result = browser.render(BrowserRequest("$ORIGIN/").apply {
            actions {
                fill("#text", "a & b")
                press(Key.Enter)
            }
        })
        expectThat(result.url).isEqualTo(
            "$ORIGIN/one/find?q=a+%26+b&visible=on&choice=b&note=ok&item=aa&item=cc&last=1",
        )
    }

    @Test
    suspend fun waitsForTimersScheduledByActions() {
        val backend = DomBackend(worker, { response("<body>waiting") })
        val request = BrowserRequest("$ORIGIN/").apply {
            actions {
                javascript("setTimeout(() => document.body.id = 'ready', 300)")
                waitFor("#ready")
            }
        }
        backend.render(request).htmlDocument { findSingle("body").id } toBe "ready"
    }

    @Test
    suspend fun fragmentLinksAndHistoryKeepTheCurrentDocument() {
        val hits = ConcurrentLinkedQueue<String>()
        val backend = DomBackend(worker, {
            hits.add(it.url)
            response("""<body><a href="#next">jump</a>""")
        })
        val page = backend.render(BrowserRequest("$ORIGIN/#start").apply {
            actions {
                javascript("document.title = location.hash")
                click("a")
                javascript("document.title += location.hash; history.pushState({}, '', '#last')")
            }
        })
        expectThat(hits.toList()).isEqualTo(listOf("$ORIGIN/"))
        page.htmlDocument { titleText } toBe "#start#next"
        expectThat(page.url).isEqualTo("$ORIGIN/#last")
        expectThat(page.navigation?.responseUrl).isEqualTo("$ORIGIN/")
    }

    @Test
    suspend fun idLookupsFollowTheParserAndLiveDocumentOrder() {
        val html = DomBackend(worker, { error("Offline") }).renderHtml(
            """
            <body><script>
              if (!document.getElementById('item')) document.write('<p id="item">1</p>')
            </script>
            <section><p id="item">2</p></section>
            <script>
              const first = () => document.getElementById('item')
              const matches = document.querySelectorAll('#item')
              const [one, two] = matches
              let result = first().textContent
              const section = document.querySelector('section')
              result += section.querySelector('#item').textContent
              document.body.appendChild(one)
              result += document.querySelector('#item').textContent
              two.setAttribute('ID', 'other')
              result += first().textContent
              one.removeAttribute('id')
              if (!first()) result += 'gone'
              section.innerHTML = '<i id="item">3</i>'
              result += first().textContent
              first().remove()
              if (!first()) result += 'removed'
              section.insertAdjacentHTML('beforeend', '<b id="item">4</b>')
              result += first().textContent
              section.textContent = 'done'
              if (!first()) document.title = result
            </script>
            """.trimIndent(),
        )
        htmlDocument(html).titleText toBe "1221gone3removed4"
    }

    @Test
    suspend fun runsModulesAndSkipsTheClassicFallback() {
        val html = DomBackend(worker, { error("Offline") }).renderHtml(
            """<script type="module">document.title = 'module'</script>
               <script nomodule>document.title = 'classic'</script>""",
        )
        htmlDocument(html).titleText toBe "module"
    }

    @Test
    suspend fun observesOnlyMatchingMutationsInOrder() {
        val page = DomBackend(worker, { error("Offline") }).renderHtml(
            """
            <body><div id="a"><b data-v="old">one</b></div><div id="b"></div>
            <script>
              const a = document.querySelector('#a'), b = document.querySelector('#b')
              const node = a.firstChild
              const observer = new MutationObserver((records, self) => {
                self.disconnect()
                const [attr, text, removed, added] = records
                if (records.length === 4 && attr.oldValue === 'old' && text.oldValue === 'one' &&
                    removed.target === a && removed.removedNodes[0] === node &&
                    added.target === b && added.addedNodes[0] === node) document.title = 'Observed'
              })
              observer.observe(document.body, {
                subtree: true, childList: true, characterDataOldValue: true,
                attributeFilter: ['data-v'], attributeOldValue: true
              })
              node.id = 'ignored'
              node.setAttribute('data-v', 'new')
              node.firstChild.data = 'two'
              b.appendChild(node)
            </script>
            """.trimIndent(),
        )
        htmlDocument(page).titleText toBe "Observed"
    }

    @Test
    suspend fun appendingToAnObservedListStaysWithinTheDocumentBudget() {
        val page = DomBackend(worker, { error("Offline") }).renderHtml(
            """
            <body><ul></ul><script>
              const list = document.querySelector('ul')
              const observer = new MutationObserver(records => document.title = String(records.length))
              observer.observe(list, { childList: true })
              for (let i = 0; i < 3000; i++) list.appendChild(document.createElement('li'))
            </script>
            """.trimIndent(),
        )
        htmlDocument(page).titleText toBe "3000"
    }

    @Test
    suspend fun upgradedElementsKeepTheirIdentityAndLifecycle() {
        val page = DomBackend(worker, { error("Offline") }).renderHtml(
            """
            <body><todo-row state="one"></todo-row><script>
              const row = document.querySelector('todo-row')
              const trace = []
              customElements.define('todo-row', class extends HTMLElement {
                static observedAttributes = ['state']
                attributeChangedCallback(name, old, value) { trace.push(value) }
                connectedCallback() { trace.push('attached') }
                disconnectedCallback() { trace.push('detached') }
              })
              row.setAttribute('state', 'two')
              row.remove()
              document.body.append(row)
              if (row === document.querySelector('todo-row')) document.title = trace.join(' ')
            </script>
            """.trimIndent(),
        )
        htmlDocument(page).titleText toBe "one attached two detached attached"
    }

    @Test
    suspend fun actionsReachOpenRootsWhileSelectorsAndSnapshotsStayScoped() {
        val backend = DomBackend(worker, {
            response(
                """
                <body><div id="closed"></div><div id="open"></div><script>
                  const closed = document.querySelector('#closed').attachShadow({mode:'closed'})
                  closed.innerHTML = '<button>private</button>'
                  const host = document.querySelector('#open')
                  const shadow = host.attachShadow({mode:'open'})
                  shadow.innerHTML = '<button>inside</button>'
                  const trace = []
                  document.addEventListener('click', e => { if (e.target === host) trace.push('capture') }, true)
                  shadow.querySelector('button').addEventListener('click', () => trace.push('target'))
                  document.addEventListener('click', () => {
                    if (!document.querySelector('button')) document.title = trace.concat('bubble').join(' ')
                  })
                </script>
                """.trimIndent(),
            )
        })
        val request = BrowserRequest("$ORIGIN/").apply {
            actions {
                waitFor("button")
                click("button")
                javascript("document.querySelector('script').remove()")
            }
        }
        val page = backend.render(request)
        page.htmlDocument { titleText } toBe "capture target bubble"
        expectThat("<button" in page.html).isEqualTo(false)
    }

    @Test
    suspend fun cookieRoundTrip() {
        val headers = mutableListOf<String>()
        val backend = DomBackend(worker, { request ->
            when (request.url) {
                "$ORIGIN/" -> response("", 302, "Location" to "/view",
                    "Set-Cookie" to "auth=secret; HttpOnly; Path=/", "Set-Cookie" to "visible=one; Path=/")
                "$ORIGIN/view" -> {
                    headers.add(request.headers["Cookie"].orEmpty())
                    response("""<body><a id="link" href="/other">go</a><script>
                      document.cookie="auth=overwritten; Path=/"
                      document.cookie="added=two; Path=/"
                      document.cookie="narrow=scope; Path=/view"
                      document.cookie="secure=tls; Secure; Path=/"
                      document.title=document.cookie
                    </script>""")
                }
                "$ORIGIN/other" -> {
                    headers.add(request.headers["Cookie"].orEmpty())
                    response("<body><script>document.title=document.cookie</script>")
                }
                else -> error("Unknown resource")
            }
        })
        val result = backend.render(BrowserRequest("$ORIGIN/").apply {
            actions {
                javascript("""
                    if (!document.title.includes('narrow=scope') || document.title.includes('auth='))
                        throw Error('visibility')
                """)
                click("#link")
                waitFor("title")
            }
        })
        expectThat(result.url).isEqualTo("$ORIGIN/other")
        expectThat(headers.toList())
            .isEqualTo(listOf("auth=secret; visible=one", "auth=secret; visible=one; added=two"))
        result.htmlDocument { titleText } toBe "visible=one; added=two"
    }

    @Test
    suspend fun concurrentCookiesAndGlobals(): Unit = coroutineScope {
        val backend = DomBackend(worker, { request ->
            expectThat(request.headers["Cookie"]).isNull()
            val label = request.url.substringAfterLast('/')
            response(
                "<body><script>document.title=document.cookie+'-'+typeof window.previous;window.previous=1</script>",
                200, "Set-Cookie" to "label=$label; Path=/",
            )
        })
        repeat(16) { n ->
            launch {
                val page = backend.render(BrowserRequest("$ORIGIN/$n"))
                page.htmlDocument { titleText } toBe "label=$n-undefined"
            }
        }
    }

    @Test
    suspend fun noAccessToUnapprovedResources() {
        val hits = ConcurrentLinkedQueue<String>()
        val backend = DomBackend(worker, { request ->
            hits.add(request.url)
            response("""<body><script src="http://localhost:8101/untrusted"></script>
                <script src="https://unknown.invalid/untrusted"></script>
                <script>fetch('http://127.0.0.1:8888').catch(()=>{})</script>""")
        })
        backend.render(BrowserRequest("$ORIGIN/"))
        expectThat(hits.toList()).isEqualTo(listOf("$ORIGIN/"))
    }

    @Test
    suspend fun cancelDuringResourceFetchAndRecover(): Unit = coroutineScope {
        val started = CompletableDeferred<Unit>()
        val backend = DomBackend(worker, { request ->
            when (request.url) {
                "$ORIGIN/" -> response("<script src='/pending'></script>")
                "$ORIGIN/pending" -> {
                    started.complete(Unit)
                    awaitCancellation()
                }
                else -> response("<body>ready")
            }
        })
        val job = launch { backend.render(BrowserRequest("$ORIGIN/")) }
        withTimeout(3.seconds) {
            started.await()
            job.cancelAndJoin()
        }
        expectThat(job.isCancelled).isTrue()
        backend.render(BrowserRequest("$ORIGIN/fresh")).htmlDocument { text } toBe "ready"
    }

    @Test
    suspend fun extendedHeapIsOptInAndStillBounded() {
        suspend fun DomBackend.allocate(mib: Int): String {
            val html = renderHtml(
                """
                <title>limited</title>
                <script>
                  try {
                    const bytes = new ArrayBuffer($mib * 1024 * 1024)
                    document.title = String(bytes.byteLength / 1024 / 1024)
                  } catch {}
                </script>
                """.trimIndent(),
            )
            return htmlDocument(html).titleText
        }

        val extended = domBrowser(profile = DomResourceProfile.EXTENDED).withResourcePolicy(ResourcePolicy.BROWSER)
        domBrowser().allocate(72) toBe "limited"
        extended.allocate(72) toBe "72"
        extended.allocate(112) toBe "limited"
        domBrowser(profile = DomResourceProfile.STANDARD).allocate(72) toBe "limited"
    }

    @Test
    suspend fun extendedProfileStillHonoursShorterRequestTimeouts() {
        val backend = domBrowser(DomResourceProfile.EXTENDED, parallelism = 1)
        expectThrows<BrowserTimeout> {
            backend.renderHtml("<script>while (true) {}</script>", timeout = 250.milliseconds)
        }
        htmlDocument(backend.renderHtml("<title>ready</title>")).titleText toBe "ready"
    }

    @Test
    suspend fun timeoutAndRecovery() {
        val backend = DomBackend(worker, { request ->
            if (request.url == "$ORIGIN/") response("<body>ready") else response("<body>slow")
        })
        val request = BrowserRequest("$ORIGIN/slow", timeout = 300.milliseconds).apply {
            actions { javascript("while(true){}") }
        }
        expectThrows<BrowserTimeout> { backend.render(request) }
        backend.render(BrowserRequest("$ORIGIN/")).htmlDocument { text } toBe "ready"
    }

    @Test
    suspend fun adjacentPreservesLiveNodes() {
        val result = DomBackend(worker, { error("Offline") }).renderHtml("""<body><div id="target"><i>kept</i></div><script>
          const d=document.querySelector('#target'), i=d.firstChild
          for (const where of ['afterbegin','beforebegin','afterend','beforeend'])
            d.insertAdjacentHTML(where,'<b>'+where+'</b>')
          document.title=(i===d.childNodes[1])+'-'+document.querySelectorAll('b').length
        </script>""")
        htmlDocument(result).titleText toBe "true-4"
    }

    @Test
    suspend fun noForwardingCredentialsOnRedirect() {
        val backend = DomBackend(worker, { request ->
            if (request.url == "$ORIGIN/") response("", 302, "Location" to "http://127.0.0.1:8101/new")
            else {
                expectThat(request.headers).isEmpty()
                expectThat(request.cookies).isEmpty()
                expectThat(request.authentication).isNull()
                response("<body>ok")
            }
        }) {
            headers = mapOf("Authorization" to "Bearer example")
            cookies = mapOf("id" to "example")
        }
        backend.render(BrowserRequest("$ORIGIN/")).htmlDocument { text } toBe "ok"
    }
}

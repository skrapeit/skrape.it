package it.skrape.browser.scripted

import it.skrape.browser.*
import it.skrape.fetcher.SkrapeResponse
import kotlinx.coroutines.*
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.condition.EnabledOnOs
import org.junit.jupiter.api.condition.OS
import kotlin.test.*
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

private const val ORIGIN = "http://localhost:8100"
private fun response(html: String, status: Int = 200, vararg headers: Pair<String, String>) =
    SkrapeResponse(html, SkrapeResponse.Status(status, "test"), "text/html",
        headers.groupBy({ it.first }, { it.second }), cookies = emptyList())

internal abstract class SessionContract {
    protected abstract val engine: ScriptEngine
    private val worker by lazy { BundledRenderer(engine, 2) }

    @Test
    fun cookieRoundTrip() = runBlocking {
        val headers = mutableListOf<String>()
        val backend = ScriptedBackend(worker, { request ->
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
        assertEquals("$ORIGIN/other", result.url)
        assertTrue("auth=secret" in headers.first() && "added=two" in headers.last() && "auth=secret" in headers.last())
        assertTrue("added=two" in result.html && "visible=one" in result.html)
        assertTrue(listOf("narrow=", "secure=", "auth=", "secret").none { it in result.html })
        assertTrue("narrow=" !in headers.last() && "secure=" !in headers.last())
    }

    @Test
    fun concurrentCookiesAndGlobals() = runBlocking {
        val backend = ScriptedBackend(worker, { request ->
            assertTrue("Cookie" !in request.headers)
            val label = request.url.substringAfterLast('/')
            response(
                "<body><script>document.title=document.cookie+'-'+typeof window.previous;window.previous=1</script>",
                200, "Set-Cookie" to "label=$label; Path=/",
            )
        })
        repeat(16) { n ->
            launch {
                val page = backend.render(BrowserRequest("$ORIGIN/$n"))
                assertContains(page.html, "<title>label=$n-undefined</title>")
            }
        }
    }

    @Test
    fun noAccessToUnapprovedResources() = runBlocking {
        val hits = ConcurrentLinkedQueue<String>()
        val backend = ScriptedBackend(worker, { request ->
            hits.add(request.url)
            response("""<body><script src="http://localhost:8101/untrusted"></script>
                <script src="https://unknown.invalid/untrusted"></script>
                <script>fetch('http://127.0.0.1:8888').catch(()=>{})</script>""")
        })
        backend.render(BrowserRequest("$ORIGIN/"))
        assertEquals(listOf("$ORIGIN/"), hits.toList())
    }

    @Test
    fun cancelDuringResourceFetchAndRecover() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val backend = ScriptedBackend(worker, { request ->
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
        assertTrue(job.isCancelled && "ready" in backend.render(BrowserRequest("$ORIGIN/fresh")).html)
    }

    @Test
    fun timeoutAndRecovery() = runBlocking {
        val backend = ScriptedBackend(worker, { request ->
            if (request.url == "$ORIGIN/") response("<body>ready") else response("<body>slow")
        })
        val request = BrowserRequest("$ORIGIN/slow", timeout = 300.milliseconds).apply {
            actions { javascript("while(true){}") }
        }
        assertFailsWith<BrowserTimeout> { backend.render(request) }
        assertTrue("ready" in backend.render(BrowserRequest("$ORIGIN/")).html)
    }

    @Test
    fun adjacentPreservesLiveNodes() = runBlocking {
        val result = ScriptedBackend(worker, { error("Offline") }).renderHtml("""<body><div id="target"><i>kept</i></div><script>
          const d=document.querySelector('#target'), i=d.firstChild
          for (const where of ['afterbegin','beforebegin','afterend','beforeend'])
            d.insertAdjacentHTML(where,'<b>'+where+'</b>')
          document.title=(i===d.childNodes[1])+'-'+document.querySelectorAll('b').length
        </script>""")
        assertTrue("<title>true-4</title>" in result)
    }

    @Test
    fun noForwardingCredentialsOnRedirect() = runBlocking {
        val backend = ScriptedBackend(worker, { request ->
            if (request.url == "$ORIGIN/") response("", 302, "Location" to "http://127.0.0.1:8101/new")
            else {
                assertTrue(request.headers.isEmpty() && request.cookies.isEmpty() && request.authentication == null)
                response("<body>ok")
            }
        }) {
            headers = mapOf("Authorization" to "Bearer example")
            cookies = mapOf("id" to "example")
        }
        assertTrue("ok" in backend.render(BrowserRequest("$ORIGIN/")).html)
    }
}

@Tag("scripted-runtime")
internal class QuickJsSessionTest : SessionContract() {
    override val engine = ScriptEngine.QUICK_JS
}

@Tag("scripted-runtime")
@EnabledOnOs(OS.MAC)
internal class JavaScriptCoreSessionTest : SessionContract() {
    override val engine = ScriptEngine.JAVA_SCRIPT_CORE
}

package it.skrape.browser.scripted

import it.skrape.browser.*
import it.skrape.fetcher.Method
import it.skrape.fetcher.SkrapeResponse
import kotlinx.coroutines.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.condition.EnabledOnOs
import org.junit.jupiter.api.condition.OS
import strikt.api.expectThat
import strikt.assertions.isTrue
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

private const val origin = "http://localhost:8100"
private fun response(html: String, status: Int = 200, vararg headers: Pair<String, String>) =
    SkrapeResponse(html, SkrapeResponse.Status(status, "test"), "text/html",
        headers.groupBy({ it.first }, { it.second }), cookies = emptyList())

internal abstract class SessionContract(engine: ScriptEngine) {
    private val worker = BundledRenderer(engine, 2)

    @Test
    fun cookieRoundTrip() = runBlocking<Unit> {
        val headers = mutableListOf<String>()
        val backend = ScriptedBackend(worker, { request ->
            when (request.url) {
                "$origin/" -> response("", 302, "Location" to "/view",
                    "Set-Cookie" to "auth=secret; HttpOnly; Path=/", "Set-Cookie" to "visible=one; Path=/")
                "$origin/view" -> {
                    headers.add(request.headers["Cookie"].orEmpty())
                    response("""<body><a id="link" href="/other">go</a><script>
                      document.cookie="auth=overwritten; Path=/"
                      document.cookie="added=two; Path=/"
                      document.cookie="narrow=scope; Path=/view"
                      document.cookie="secure=tls; Secure; Path=/"
                      document.title=document.cookie
                    </script>""")
                }
                "$origin/other" -> {
                    headers.add(request.headers["Cookie"].orEmpty())
                    response("<body><script>document.title=document.cookie</script>")
                }
                else -> error("Unknown resource")
            }
        })
        val result = backend.render(BrowserRequest("$origin/").apply {
            actions {
                javascript("if(!document.title.includes('narrow=scope') || document.title.includes('auth=')) throw Error('visibility')")
                click("#link")
                waitFor("title")
            }
        })
        expectThat(result.url == "$origin/other").isTrue()
        expectThat("auth=secret" in headers.first() && "added=two" in headers.last() && "auth=secret" in headers.last()).isTrue()
        expectThat("added=two" in result.html && "visible=one" in result.html).isTrue()
        expectThat(listOf("narrow=", "secure=", "auth=", "secret").none { it in result.html }).isTrue()
        expectThat("narrow=" !in headers.last() && "secure=" !in headers.last()).isTrue()
    }

    @Test
    fun concurrentCookiesAndGlobals() = runBlocking<Unit> {
        val backend = ScriptedBackend(worker, { request ->
            expectThat("Cookie" !in request.headers).isTrue()
            val label = request.url.substringAfterLast('/')
            response("<body><script>document.title=document.cookie+'-'+typeof window.previous;window.previous=1</script>",
                200, "Set-Cookie" to "label=$label; Path=/")
        })
        (1..16).map { n ->
            async { expectThat("<title>label=$n-undefined</title>" in backend.render(BrowserRequest("$origin/$n")).html).isTrue() }
        }.awaitAll()
        Unit
    }

    @Test
    fun redirectMethodAndBody() = runBlocking<Unit> {
        for (code in listOf(301, 302, 303, 307, 308)) {
            val backend = ScriptedBackend(worker, { request ->
                if (request.url == "$origin/") response("", code, "Location" to "/next")
                else {
                    val preserve = code >= 307
                    expectThat(request.method == if (preserve) Method.POST else Method.GET).isTrue()
                    expectThat(request.body == if (preserve) "field=value" else null).isTrue()
                    response("<body>ok")
                }
            }) { method = Method.POST; body = "field=value" }
            expectThat(backend.render(BrowserRequest("$origin/")).url == "$origin/next").isTrue()
        }
    }

    @Test
    fun noAccessToUnapprovedResources() = runBlocking<Unit> {
        val hits = ConcurrentLinkedQueue<String>()
        val backend = ScriptedBackend(worker, { request ->
            hits.add(request.url)
            response("""<body><script src="http://localhost:8101/untrusted"></script>
                <script src="https://unknown.invalid/untrusted"></script>
                <script>fetch('http://127.0.0.1:8888').catch(()=>{})</script>""")
        })
        backend.render(BrowserRequest("$origin/"))
        expectThat(hits.toList() == listOf("$origin/")).isTrue()
    }

    @Test
    fun cancelDuringResourceFetchAndRecover() = runBlocking<Unit> {
        val started = CompletableDeferred<Unit>()
        val backend = ScriptedBackend(worker, { request ->
            when (request.url) {
                "$origin/" -> response("<script src='/pending'></script>")
                "$origin/pending" -> { started.complete(Unit); awaitCancellation() }
                else -> response("<body>ready")
            }
        })
        val job = launch { backend.render(BrowserRequest("$origin/")) }
        withTimeout(3.seconds) { started.await(); job.cancelAndJoin() }
        expectThat(job.isCancelled && "ready" in backend.render(BrowserRequest("$origin/fresh")).html).isTrue()
    }

    @Test
    fun timeoutAndRecovery() = runBlocking<Unit> {
        val backend = ScriptedBackend(worker, { request ->
            if (request.url == "$origin/") response("<body>ready") else response("<body>slow")
        })
        val request = BrowserRequest("$origin/slow", timeout = 300.milliseconds).apply {
            actions { javascript("while(true){}") }
        }
        val error = runCatching { backend.render(request) }.exceptionOrNull()
        expectThat(error is BrowserTimeout || error is BrowserFailure).isTrue()
        expectThat("ready" in backend.render(BrowserRequest("$origin/")).html).isTrue()
    }

    @Test
    fun adjacentPreservesLiveNodes() = runBlocking<Unit> {
        val result = ScriptedBackend(worker, { error("Offline") }).renderHtml("""<body><div id="target"><i>kept</i></div><script>
          const d=document.querySelector('#target'), i=d.firstChild
          for (const where of ['afterbegin','beforebegin','afterend','beforeend'])
            d.insertAdjacentHTML(where,'<b>'+where+'</b>')
          document.title=(i===d.childNodes[1])+'-'+document.querySelectorAll('b').length
        </script>""")
        expectThat("<title>true-4</title>" in result).isTrue()
    }

    @Test
    fun noForwardingCredentialsOnRedirect() = runBlocking<Unit> {
        val backend = ScriptedBackend(worker, { request ->
            if (request.url == "$origin/") response("", 302, "Location" to "http://127.0.0.1:8101/new")
            else {
                expectThat(request.headers.isEmpty() && request.cookies.isEmpty() && request.authentication == null).isTrue()
                response("<body>ok")
            }
        }) { headers = mapOf("Authorization" to "Bearer example"); cookies = mapOf("id" to "example") }
        expectThat("ok" in backend.render(BrowserRequest("$origin/")).html).isTrue()
    }
}

@Tag("scripted-runtime")
internal class QuickJsSessionTest : SessionContract(ScriptEngine.QUICK_JS)

@Tag("scripted-runtime")
@EnabledOnOs(OS.MAC)
internal class JavaScriptCoreSessionTest : SessionContract(ScriptEngine.JAVA_SCRIPT_CORE)

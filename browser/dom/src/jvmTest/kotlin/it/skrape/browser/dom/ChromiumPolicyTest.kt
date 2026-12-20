package it.skrape.browser.dom

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import it.skrape.browser.BrowserRequest
import it.skrape.browser.playwright.PlaywrightBackend
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.assertions.contains
import strikt.assertions.isEqualTo
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.time.Duration.Companion.seconds

/**
 * Two real loopback origins. Intercepting the responses with Playwright's route.fulfill
 * would synthesize missing CORS grants and invalidate the reference result.
 */
@Tag("dom-runtime")
@Tag("playwright-runtime")
internal class ChromiumPolicyTest {
    @Test
    fun compareEmbeddingReadingAndExecutionWithChromium() = runBlocking<Unit> {
        withOrigins { page, remote ->
            val cdn = remote.origin
            fixtures(page, remote, cdn)
            page.compare { html ->
                expectThat(html).contains("<title>local</title>")
                expectThat(html).contains("""<b id="classic">classic</b><b id="module">module</b><b id="denied"></b>""")
                val values = "data,blocked,opaque:0,blocked,blocked,data,blocked"
                expectThat(html).contains("""<output id="done">$values</output>""")
            }
        }
    }

    @Test
    fun compareCredentialedPreflightsWithChromium() = runBlocking<Unit> {
        withOrigins { page, remote ->
            val requests = ConcurrentLinkedQueue<String>()
            preflightFixture(page, remote, requests)
            page.createContext("/") { exchange ->
                exchange.responseHeaders.add("Set-Cookie", "id=fixture; Path=/; HttpOnly")
                exchange.send("text/html", preflightPage(remote.origin))
            }
            page.compare(ResourcePolicy.BROWSER_WITH_REQUESTS) { html ->
                expectThat(html).contains("""<output id="done">ok,ok,-,-,-,ok</output>""")
                expectThat(requests.toList()).isEqualTo(listOf(
                    "OPTIONS /allow PUT authorization,x-app null null",
                    "PUT /allow demo id=fixture Bearer fixture hello",
                    "PUT /allow demo id=fixture; ack=ok Bearer fixture hello",
                    "OPTIONS /deny-method PUT authorization,x-app null null",
                    "OPTIONS /deny-header PUT authorization,x-app null null",
                    "OPTIONS /deny-credentials PUT authorization,x-app null null",
                    "OPTIONS /xhr GET x-app null null",
                    "GET /xhr demo id=fixture; ack=ok null ",
                ))
                requests.clear()
            }
        }
    }

    @Test
    fun credentialedModuleGraphKeepsTheEntryCredentialsOnNestedImports() = runBlocking<Unit> {
        withOrigins { page, remote ->
            val seen = ConcurrentLinkedQueue<String>()
            page.createContext("/") { exchange ->
                exchange.responseHeaders.add("Set-Cookie", "id=fixture; Path=/; HttpOnly")
                exchange.send("text/html", """
                    <!doctype html><body><output></output>
                    <script type="module" crossorigin="use-credentials" src="${remote.origin}/entry.js"></script>
                """.trimIndent())
            }
            remote.createContext("/") { exchange ->
                val path = exchange.requestURI.path
                seen.add(path + ":" + exchange.requestHeaders.getFirst("Cookie"))
                exchange.responseHeaders.add("Access-Control-Allow-Origin", page.origin)
                exchange.responseHeaders.add("Access-Control-Allow-Credentials", "true")
                val code = when (path) {
                    "/entry.js" -> """
                        import './child.js'
                        const other = document.createElement('script')
                        other.type = 'module'
                        other.src = '${remote.origin}/anonymous.js'
                        document.head.append(other)
                    """.trimIndent()
                    "/child.js" -> "import './nested.js'; export function finish() { return import('./last.js') }"
                    "/nested.js" -> "document.title = 'nested'"
                    "/anonymous.js" -> """
                        import { finish } from './child.js'
                        const cached = document.createElement('script')
                        cached.type = 'module'
                        cached.src = '${remote.origin}/child.js'
                        cached.onload = finish
                        document.head.append(cached)
                    """.trimIndent()
                    else -> "document.querySelector('output').id='done'"
                }
                exchange.send("text/javascript", code)
            }
            page.compare(ResourcePolicy.BROWSER_WITH_REQUESTS) {
                expectThat(seen.toList()).isEqualTo(listOf(
                    "/entry.js:id=fixture", "/child.js:id=fixture", "/nested.js:id=fixture",
                    "/anonymous.js:null", "/last.js:id=fixture",
                ))
                seen.clear()
            }
        }
    }

    @Test
    fun inlineModulesShareTheBaseUrlButKeepTheirOwnCredentials() = runBlocking<Unit> {
        withOrigins { page, remote ->
            val cookies = ConcurrentLinkedQueue<String>()
            page.createContext("/") { exchange ->
                exchange.responseHeaders.add("Set-Cookie", "id=fixture; Path=/; HttpOnly")
                exchange.send("text/html", """
                    <!doctype html><body><output></output>
                    <script type="module" crossorigin="use-credentials">
                      window.loadFirst = () => import('${remote.origin}/first.js')
                      window.firstUrl = import.meta.url
                    </script>
                    <script type="module">
                      const out = document.querySelector('output')
                      loadFirst().then(() => import('${remote.origin}/second.js')).then(() => {
                        out.textContent = firstUrl === import.meta.url && firstUrl === location.href
                        out.id = 'done'
                      })
                    </script>
                """.trimIndent())
            }
            remote.createContext("/") { exchange ->
                cookies.add("${exchange.requestURI.path}:${exchange.requestHeaders.getFirst("Cookie")}")
                exchange.responseHeaders.add("Access-Control-Allow-Origin", page.origin)
                exchange.responseHeaders.add("Access-Control-Allow-Credentials", "true")
                exchange.send("text/javascript", "export default 1")
            }
            page.compare(ResourcePolicy.BROWSER_WITH_REQUESTS) { html ->
                expectThat(html).contains("""<output id="done">true</output>""")
                expectThat(cookies.toList()).isEqualTo(listOf("/first.js:id=fixture", "/second.js:null"))
                cookies.clear()
            }
        }
    }

    @Test
    fun repeatedModuleEntriesReuseTheirDependencyAndFailureResults() = runBlocking<Unit> {
        withServer { page ->
            val requests = ConcurrentLinkedQueue<String>()
            page.createContext("/") { exchange ->
                val path = exchange.requestURI.path
                if (path.endsWith(".js")) requests.add(path)
                when (path) {
                    "/entry.js" -> exchange.send("text/javascript", "import './shared.js'")
                    "/shared.js" -> exchange.send("text/javascript", "window.calls = (window.calls || 0) + 1")
                    "/broken.js" -> exchange.send("text/javascript", "import './missing.js'")
                    "/missing.js" -> exchange.send("text/plain", "not a module")
                    else -> exchange.send("text/html", repeatedModules)
                }
            }
            page.compare { html ->
                expectThat(html).contains("""<output id="done">1,error,error</output>""")
                expectThat(requests.toList().sorted()).isEqualTo(listOf(
                    "/broken.js", "/entry.js", "/missing.js", "/shared.js",
                ))
                requests.clear()
            }
        }
    }

    private val repeatedModules = """
        <!doctype html><body><output></output>
        <script type="module" src="/entry.js"></script>
        <script type="module" src="/shared.js"></script>
        <script type="module">
          function load() {
            return new Promise(resolve => {
              const script = document.createElement('script')
              script.type = 'module'
              script.src = '/broken.js'
              script.onload = () => resolve('load')
              script.onerror = () => resolve('error')
              document.head.append(script)
            })
          }
          load().then(first => load().then(second => {
            const out = document.querySelector('output')
            out.textContent = [window.calls, first, second].join(',')
            out.id = 'done'
          }))
        </script>
    """.trimIndent()

    private fun preflightFixture(page: HttpServer, remote: HttpServer, requests: MutableCollection<String>) {
        remote.createContext("/") { exchange ->
            val path = exchange.requestURI.path
            val method = exchange.requestMethod
            val incoming = exchange.requestHeaders
            val cookie = incoming.getFirst("Cookie")
            val auth = incoming.getFirst("Authorization")
            val headers = exchange.responseHeaders
            val origin = incoming.getFirst("Origin")
            if (origin == page.origin) headers.add("Access-Control-Allow-Origin", origin)
            if (path != "/deny-credentials") headers.add("Access-Control-Allow-Credentials", "true")
            if (method == "OPTIONS") {
                val requested = incoming.getFirst("Access-Control-Request-Method")
                val names = incoming.getFirst("Access-Control-Request-Headers")
                requests.add("OPTIONS $path $requested $names $cookie $auth")
                headers.add("Access-Control-Allow-Methods", if (path == "/deny-method") "GET" else "PUT")
                val allowed = if (path == "/deny-header") "*" else "X-App, Authorization"
                headers.add("Access-Control-Allow-Headers", allowed)
                headers.add("Access-Control-Max-Age", "60")
                headers.add("Set-Cookie", "preflight=wrong; Path=/")
                exchange.send("text/plain", "")
            } else {
                val body = exchange.requestBody.readBytes().decodeToString()
                val app = incoming.getFirst("X-App")
                requests.add("$method $path $app $cookie $auth $body")
                headers.add("Set-Cookie", "ack=ok; Path=/; HttpOnly")
                headers.add("Access-Control-Expose-Headers", "X-Visible, Set-Cookie, *")
                headers.add("X-Visible", "yes")
                headers.add("X-Private", "no")
                exchange.send("text/plain", "ok")
            }
        }
    }

    private fun preflightPage(origin: String) = """
        <!doctype html><body><output></output><script>
          (async () => {
            const values = []
            for (const path of ['allow','allow','deny-method','deny-header','deny-credentials']) {
              try {
                const headers = new Headers({'X-App':'demo', 'Authorization':'Bearer fixture'})
                const r = await fetch('$origin/' + path, { method: 'PUT', headers, credentials: 'include', body: 'hello' })
                const copy = r.clone()
                if (copy.headers.get('x-visible') !== 'yes' || r.headers.has('set-cookie') || r.headers.has('x-private'))
                  throw Error('headers')
                values.push(await r.text())
              } catch { values.push('-') }
            }
            const x = new XMLHttpRequest()
            x.open('GET', '$origin/xhr')
            x.withCredentials = true
            x.setRequestHeader('X-App', 'demo')
            x.onloadend = () => {
              values.push(x.getResponseHeader('X-Visible') === 'yes' && !x.getResponseHeader('X-Private')
                ? x.responseText : 'bad')
              const output = document.querySelector('output')
              output.textContent = values.join(',')
              output.id = 'done'
            }
            x.send()
          })()
        </script>
    """.trimIndent()

    @Test
    fun compareDynamicScriptIntegrityAndWasmWithChromium() = runBlocking<Unit> {
        withServer { page ->
            page.createContext("/") { exchange ->
                exchange.responseHeaders.add(
                    "Content-Security-Policy",
                    "script-src 'nonce-abc' 'strict-dynamic' 'self'; style-src 'unsafe-inline'",
                )
                exchange.send("text/html", dynamicMarkup)
            }
            page.createContext("/parser.js") { it.send("text/javascript", "document.title += 'parser'") }
            page.createContext("/bad.js") { it.send("text/javascript", "document.title += 'bad'") }
            page.createContext("/entry.js") { it.send("text/javascript", "import './dep.js'") }
            page.createContext("/dep.js") { it.send("text/javascript", "document.title += 'dep'") }
            page.compare { html ->
                expectThat(html).contains("<title>start:wasm:blocked:dep</title>")
            }
        }
    }

    private val dynamicMarkup = """
        <!doctype html><title>start:</title>
        <script src="/parser.js"></script><body><output></output>
        <script nonce="abc">
          try { new WebAssembly.Module(new Uint8Array([0,97,115,109,1,0,0,0])) }
          catch { document.title += 'wasm:' }
          const bad = document.createElement('script')
          bad.type = 'module'
          bad.src = '/bad.js'
          bad.integrity = 'sha256-AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA='
          bad.onerror = () => {
            document.title += 'blocked:'
            const entry = document.createElement('script')
            entry.type = 'module'
            entry.src = '/entry.js'
            entry.onload = () => document.querySelector('output').id = 'done'
            document.head.append(entry)
          }
          document.head.append(bad)
        </script>
    """.trimIndent()

    private fun fixtures(page: HttpServer, remote: HttpServer, cdn: String) {
        remote.createContext("/") { exchange ->
            val path = exchange.requestURI.path
            val origin = exchange.requestHeaders.getFirst("Origin")
            if (path == "/allow" && origin == page.origin) {
                exchange.responseHeaders.add("Access-Control-Allow-Origin", origin)
                exchange.responseHeaders.add("Access-Control-Expose-Headers", "X-Private, bad header, *")
                exchange.responseHeaders.add("X-Private", "hidden")
            }
            if (path == "/module.js") exchange.responseHeaders.add("Access-Control-Allow-Origin", "*")
            val content = when (path) {
                "/app.js" -> "document.querySelector('#classic').textContent='classic'"
                "/module.js" -> "document.querySelector('#module').textContent='module'"
                "/deny.js" -> "document.querySelector('#denied').textContent='unexpected'"
                else -> "data"
            }
            exchange.send(if (path.endsWith(".js")) "text/javascript" else "text/plain", content)
        }
        page.createContext("/local.js") { it.send("text/javascript", "document.title = 'local'") }
        page.createContext("/") { exchange ->
            exchange.responseHeaders.add(
                "Content-Security-Policy",
                "base-uri 'self'; script-src 'nonce-abc' 'self' $cdn; connect-src $cdn; default-src 'none'",
            )
            exchange.send("text/html", """
                <!doctype html><head><meta http-equiv="Content-Security-Policy" content="connect-src $cdn"></head>
                <base href="$cdn/"><script src="local.js"></script>
                <body><b id="classic"></b><b id="module"></b><b id="denied"></b><output></output>
                <script>document.querySelector('#denied').textContent='unexpected'</script>
                <script src="$cdn/app.js"></script>
                <script type="module" src="$cdn/module.js"></script>
                <script type="module" src="$cdn/deny.js"></script>
                <script nonce="abc">
                  async function read(url, mode) {
                    try {
                      const r = await fetch(url, {mode})
                      if (r.headers.has('x-private')) return 'exposed'
                      return r.type === 'opaque' ? 'opaque:' + r.status + await r.text() : await r.text()
                    } catch { return 'blocked' }
                  }
                  const xhr = path => new Promise(resolve => {
                    const x = new XMLHttpRequest()
                    x.open('GET', '$cdn/' + path)
                    x.onload = () => resolve(x.responseText)
                    x.onerror = () => resolve('blocked')
                    x.send()
                  })
                  Promise.all([read('$cdn/allow'), read('$cdn/deny'), read('$cdn/deny', 'no-cors'),
                    read('$cdn/allow', 'same-origin'), read('/local'), xhr('allow'), xhr('deny')])
                    .then(values => {
                      const result = document.querySelector('output')
                      result.textContent = values.join(',')
                      result.id = 'done'
                    })
                </script>
            """.trimIndent())
        }
    }

    private suspend fun HttpServer.compare(
        policy: ResourcePolicy = ResourcePolicy.BROWSER,
        verify: (String) -> Unit,
    ) {
        val request = BrowserRequest("$origin/", timeout = 20.seconds).apply { actions { waitFor("#done") } }
        for (engine in listOf(PlaywrightBackend(), domBrowser(policy))) verify(engine.render(request).html)
    }

    private suspend fun withOrigins(test: suspend (HttpServer, HttpServer) -> Unit) {
        withServer { page -> withServer { remote -> test(page, remote) } }
    }

    private suspend fun withServer(test: suspend (HttpServer) -> Unit) {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        try {
            server.start()
            test(server)
        } finally {
            server.stop(0)
        }
    }

    private val HttpServer.origin: String get() = "http://127.0.0.1:${address.port}"

    private fun HttpExchange.send(type: String, data: String) {
        responseHeaders.add("Content-Type", type)
        val bytes = data.encodeToByteArray()
        sendResponseHeaders(200, bytes.size.toLong())
        responseBody.use { it.write(bytes) }
    }
}

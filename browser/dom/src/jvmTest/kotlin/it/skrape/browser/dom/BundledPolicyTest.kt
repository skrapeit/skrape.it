package it.skrape.browser.dom

import it.skrape.browser.BrowserRequest
import it.skrape.browser.htmlDocument
import it.skrape.fetcher.SkrapeResponse
import it.skrape.matchers.toBe
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.assertions.isEmpty
import strikt.assertions.isEqualTo
import java.security.MessageDigest
import java.util.Base64

@Tag("dom-runtime")
internal class BundledPolicyTest {
    private val url = "https://shop.example.org/"
    private val remote = "https://cdn.example.org/"

    private fun integrity(script: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(script.encodeToByteArray())
        return "sha256-${Base64.getEncoder().encodeToString(digest)}"
    }

    @Test
    suspend fun exposesOnlyReadableHeadersAcrossTheWorkerBoundary() {
        val page = """
            <script>
              async function read(url, mode) {
                const r = await fetch(url, {mode})
                return [r.type, r.status, r.headers.get('x-id'), r.headers.get('x-extra'),
                        r.headers.get('set-cookie')].join(':')
              }
              Promise.all([read('/local', 'cors'), read('$remote', 'cors'), read('$remote', 'no-cors')])
                .then(values => document.title = values.join('|'))
            </script>
        """.trimIndent()
        val backend = DomBackend(BundledRenderer(), {
            if (it.url == url) response(page) else response(
                "data", 200, "Access-Control-Allow-Origin" to "*", "Access-Control-Expose-Headers" to "X-Id",
                "X-Id" to "1", "X-Extra" to "local", "Set-Cookie" to "secret=value",
            )
        }).withResourcePolicy(ResourcePolicy.BROWSER)
        val trace = backend.renderWithTrace(BrowserRequest(url))
        trace.snapshot.htmlDocument { titleText } toBe "basic:200:1:local:|cors:200:1::|opaque:0:::"
    }

    @Test
    suspend fun appliesHeaderAndMetaInOrderAndChecksGeneratedScripts() {
        val script = "document.title+='hash'"
        val markup = """
            <title>start</title>
            <script>$script</script>
            <meta http-equiv="Content-Security-Policy" content="script-src 'nonce-abc'">
            <script>$script</script>
            <script>document.title+='forbidden'</script>
            <script nonce="abc">
              try { eval("document.title='wrong'") } catch { document.title+='eval' }
              try { Function("document.title='wrong'")() } catch { document.title+='fn' }
              const insert = nonce => {
                const s = document.createElement('script')
                s.nonce = nonce
                s.textContent = "document.title+='dynamic'"
                document.head.append(s)
              }
              insert('wrong')
              insert('abc')
            </script>
        """.trimIndent()
        val policy = "script-src 'unsafe-inline' 'nonce-abc' '${integrity(script)}'"
        val backend = DomBackend(BundledRenderer(), {
            response(markup, 200, "Content-Security-Policy" to policy)
        }).withResourcePolicy(ResourcePolicy.BROWSER)
        val result = backend.renderWithTrace(BrowserRequest(url))
        expectThat(result.scriptErrors).isEqualTo(emptyList())
        result.snapshot.htmlDocument { titleText } toBe "starthashevalfndynamic"
    }

    @Test
    suspend fun rejectsBlockedRequestsBeforeTransport() {
        val hits = mutableListOf<String>()
        val markup = """
            <title>start</title>
            <script src="${remote}bad.js"></script>
            <script>
              fetch('/data').catch(() => document.title+='blocked')
              const s = document.createElement('script')
              s.src = '${remote}dynamic.js'
              document.head.append(s)
            </script>
        """.trimIndent()
        val backend = DomBackend(BundledRenderer(), {
            hits.add(it.url)
            response(markup, 200, "Content-Security-Policy" to "default-src 'none'; script-src 'unsafe-inline'")
        }).withResourcePolicy(ResourcePolicy.BROWSER)
        backend.render(BrowserRequest(url)).htmlDocument { titleText } toBe "startblocked"
        expectThat(hits.toList()).isEqualTo(listOf(url))
    }

    @Test
    suspend fun onlyAllowedStylesAndScriptsAffectThePage() {
        val script = "document.title += 'verified'"
        val hash = integrity(script)
        val html = """
            <title>start</title><link rel="stylesheet" href="${remote}app.css">
            <link rel="stylesheet" href="/blocked.css">
            <style>#price { color: red }</style>
            <script crossorigin="anonymous" src="${remote}app.js" integrity="$hash"></script>
            <script crossorigin="anonymous" src="${remote}bad.js" integrity="$hash"></script>
            <body><b id="price" style="color: green"></b>
            <script nonce="abc">
              document.title += getComputedStyle(document.querySelector('#price')).color
            </script>
        """.trimIndent()
        val policy = "style-src $remote; script-src 'nonce-abc' '$hash'"
        val backend = DomBackend(BundledRenderer(), {
            when (it.url) {
                url -> response(html, 200, "Content-Security-Policy" to policy)
                remote + "app.css" -> resource("#price {color: blue}", "text/css")
                remote + "app.js" -> resource(script, "text/javascript")
                remote + "bad.js" -> resource("document.title = 'wrong'", "text/javascript")
                else -> error(it.url)
            }
        }).withResourcePolicy(ResourcePolicy.BROWSER)
        val result = backend.renderWithTrace(BrowserRequest(url))
        expectThat(result.scriptErrors).isEqualTo(emptyList())
        result.snapshot.htmlDocument { titleText } toBe "startverifiedblue"
    }

    @Test
    suspend fun redirectedEntriesKeepTheirRequestKeyAndUseTheResponseUrlForImports() {
        val paths = mutableListOf<String>()
        val backend = DomBackend(BundledRenderer(), { request ->
            val path = request.url.removePrefix(url)
            paths += path
            when (path) {
                "" -> response("""<script type="module" src="/entry.js"></script>""".repeat(2))
                "entry.js" -> response("", 302, "Location" to "/v2/entry.js")
                "v2/entry.js" -> resource(
                    "import value from './dep.js'; document.title = value + '|' + import.meta.url",
                    "text/javascript",
                )
                "v2/dep.js" -> resource("export default 'versioned'", "text/javascript")
                "dep.js" -> resource("export default 'old'", "text/javascript")
                else -> error(request.url)
            }
        })

        val trace = backend.renderWithTrace(BrowserRequest(url))
        expectThat(trace.scriptErrors).isEmpty()
        expectThat(paths.toList()).isEqualTo(listOf("", "entry.js", "v2/entry.js", "v2/dep.js"))
        trace.snapshot.htmlDocument { titleText } toBe "versioned|${url}v2/entry.js"
    }

    @Test
    suspend fun redirectedDependenciesUseTheirFinalUrlForNestedImportsAndMapScopes() {
        val paths = mutableListOf<String>()
        val backend = DomBackend(BundledRenderer(), { request ->
            val path = request.url.removePrefix(url)
            paths += path
            when (path) {
                "" -> response(
                    """
                    <script type="importmap">
                    {"imports":{"label":"/old.js"},"scopes":{"/v2/":{"label":"/new.js"}}}
                    </script>
                    <script type="module">import value from './dep.js'; document.title = value</script>
                    """.trimIndent(),
                )
                "dep.js" -> response("", 302, "Location" to "/v2/dep.js")
                "v2/dep.js" -> resource(
                    """
                    import part from './part.js'
                    import label from 'label'
                    export default [part, label, import.meta.url].join('|')
                    """.trimIndent(),
                    "text/javascript",
                )
                "v2/part.js" -> resource("export default 'versioned'", "text/javascript")
                "new.js" -> resource("export default 'scoped'", "text/javascript")
                "part.js", "old.js" -> resource("export default 'old'", "text/javascript")
                else -> error(request.url)
            }
        }).withResourcePolicy(ResourcePolicy.BROWSER)

        val trace = backend.renderWithTrace(BrowserRequest(url))
        expectThat(trace.scriptErrors).isEmpty()
        expectThat(paths.toList()).isEqualTo(listOf("", "dep.js", "v2/dep.js", "v2/part.js", "new.js"))
        trace.snapshot.htmlDocument { titleText } toBe "versioned|scoped|${url}v2/dep.js"
    }

    @Test
    suspend fun enforcesIntegrityOnDynamicModulesAndPropagatesStrictDynamic() {
        val markup = """
            <title>start</title>
            <script src="${remote}parser.js"></script>
            <script nonce="abc">
              for (const name of ['bad', 'good']) {
                const s = document.createElement('script')
                s.type = 'module'
                s.src = '$remote' + name + '.js'
                if (name === 'bad') s.integrity = 'sha256-AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA='
                s.onerror = () => document.title += 'blocked'
                document.head.append(s)
              }
            </script>
        """.trimIndent()
        val hits = mutableListOf<String>()
        val backend = DomBackend(BundledRenderer(), {
            hits.add(it.url)
            when (it.url) {
                url -> response(markup, 200, "Content-Security-Policy" to "script-src 'nonce-abc' 'STRICT-DYNAMIC' *")
                remote + "bad.js" -> resource("document.title += 'bad'", "text/javascript")
                remote + "good.js" -> resource("import './dep.js'", "text/javascript")
                remote + "dep.js" -> resource("document.title += 'ok'", "text/javascript")
                else -> error(it.url)
            }
        }).withResourcePolicy(ResourcePolicy.BROWSER)
        val result = backend.renderWithTrace(BrowserRequest(url))
        result.snapshot.htmlDocument { titleText } toBe "startblockedok"
        expectThat(hits.toList()).isEqualTo(listOf(url, remote + "bad.js", remote + "good.js", remote + "dep.js"))
    }

    @Test
    suspend fun lateMetaPreservesEarlierStylesAndRestrictsWasmIndependently() {
        val markup = """
            <title>start</title>
            <style>body { color: red }</style>
            <meta http-equiv="Content-Security-Policy" content="style-src 'none'; script-src 'nonce-abc'">
            <style>body { color: blue }</style>
            <body><script nonce="abc">
              document.title += getComputedStyle(document.body).color
              try { new WebAssembly.Module(new Uint8Array([0,97,115,109,1,0,0,0])) }
              catch { document.title += 'blocked' }
            </script>
        """.trimIndent()
        val backend = DomBackend(BundledRenderer(), { response(markup) }).withResourcePolicy(ResourcePolicy.BROWSER)
        backend.render(BrowserRequest(url)).htmlDocument { titleText } toBe "startredblocked"
    }

    @Test
    suspend fun acceptsAMetaPolicyUpToTheDocumentPolicyLimit() {
        val policy = "script-src 'none';".padEnd(64 * 1024, ' ')
        val html = """<title>ok</title><meta http-equiv="Content-Security-Policy" content="$policy">
            <script>document.title = 'unexpected'</script>"""
        val backend = DomBackend(BundledRenderer(), { response(html) }).withResourcePolicy(ResourcePolicy.BROWSER)
        backend.render(BrowserRequest(url)).htmlDocument { titleText } toBe "ok"
    }

    @Test
    suspend fun onlyFormsAllowedByTheDocumentPolicyCanNavigate() {
        val forms = """
            <form action="${remote}submit"><button id="outside">Outside</button></form>
            <form action="/search"><input name="q" value="pear"><button id="local">Search</button></form>
        """.trimIndent()
        val hits = mutableListOf<String>()
        val browser = DomBackend(BundledRenderer(), {
            hits.add(it.url)
            if (it.url == url) response(forms, 200, "Content-Security-Policy" to "form-action 'self'")
            else response("<title>results</title>")
        }).withResourcePolicy(ResourcePolicy.BROWSER)
        val result = browser.render(BrowserRequest(url).apply {
            actions {
                click("#outside")
                click("#local")
            }
        })
        expectThat(hits.toList()).isEqualTo(listOf(url, "${url}search?q=pear"))
        result.htmlDocument { titleText } toBe "results"
    }

    private fun resource(body: String, type: String) = SkrapeResponse(
        body, SkrapeResponse.Status(200, "test"), type,
        mapOf("Access-Control-Allow-Origin" to listOf("*")), cookies = emptyList(),
    )

    @Test
    suspend fun crossOriginNavigationCreatesANewDocumentWithItsOwnPolicy() {
        val backend = DomBackend(BundledRenderer(), {
            when (it.url) {
                url -> response("""<a href="$remote">Next</a>""", 200, "Content-Security-Policy" to "script-src 'none'")
                remote -> response("<title>before</title><script>document.title='after'</script>")
                else -> error(it.url)
            }
        }).withResourcePolicy(ResourcePolicy.BROWSER)
        val result = backend.render(BrowserRequest(url).apply { actions { click("a") } })
        result.htmlDocument { titleText } toBe "after"
        expectThat(result.url).isEqualTo(remote)
    }
}

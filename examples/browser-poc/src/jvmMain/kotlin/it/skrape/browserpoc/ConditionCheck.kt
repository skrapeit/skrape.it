package it.skrape.browserpoc

import com.sun.net.httpserver.HttpServer
import it.skrape.browser.BrowserPlanExecutor
import it.skrape.browser.BrowserRequest
import it.skrape.browser.Key
import it.skrape.browser.cdp.CdpBackend
import it.skrape.browser.dom.domBrowser
import it.skrape.browser.dom.withConditions
import it.skrape.browser.htmlDocument
import it.skrape.browser.plan
import it.skrape.browser.remote.RemotePlanBackend
import it.skrape.browser.remote.RemotePlanRenderer
import it.skrape.browser.render
import it.skrape.fixtures.TodoMvc
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Path
import java.util.concurrent.Executors
import kotlin.time.Duration.Companion.seconds

private const val COUNTER = ".todo-count,.todo-status"
private const val TOGGLE = "input.toggle, .todo-list li input[type=checkbox], li input[type=checkbox]"
private const val TOKEN = "condition-fixture"

/** Repeat three correctness cases independently of the timing benchmark. */
suspend fun main(args: Array<String>) {
    require(args.size == 2) { "Expected a pinned TodoMVC archive and the number of rounds" }
    val rounds = args[1].toInt()
    require(rounds in 1..100)
    TodoMvc(File(args[0])).use { archive ->
        ConditionSite(archive).use { site ->
            val backends = buildMap {
                put("dom", site.dom)
                put("remote-dom", site.remote)
                System.getenv("SKRAPE_CHROMIUM")?.let { put("chromium", CdpBackend(Path.of(it))) }
                System.getenv("SKRAPE_BLOOD")?.let { put("blood", CdpBackend.blood(Path.of(it))) }
            }
            val selected = System.getenv("SKRAPE_CONDITIONS_ENGINE")
            require(selected == null || selected in backends) { "Requested engine unavailable" }
            for ((name, browser) in backends) {
                if (selected != null && selected != name) continue
                repeat(rounds) { round ->
                    checkPrice(browser, site.origin)
                    for (app in listOf("backbone", "preact")) {
                        checkCounter(browser, site.origin + TodoMvc.apps.getValue(app))
                    }
                    println("$name round ${round + 1} passed price, backbone and preact")
                }
            }
        }
    }
}

private suspend fun checkPrice(browser: BrowserPlanExecutor, origin: String) {
    val plan = BrowserRequest("$origin/product", timeout = 10.seconds).plan {
        waitForText("#price", "489.00")
        click("#large")
        waitForText("#price", "499.00")
        waitForAttribute("#price", "data-sku", "large")
    }
    browser.render(plan).htmlDocument {
        check(findSingle("#price").text == "499.00")
        check(findSingle("#calls").text == "1")
    }
}

private suspend fun checkCounter(browser: BrowserPlanExecutor, url: String) {
    val plan = BrowserRequest(url, timeout = 10.seconds).plan {
        fill("input.new-todo, input#new-todo, input[placeholder*='needs to be done']", "Check live price")
        press(Key.Enter)
        waitForCount(TOGGLE, 1)
        waitForText(COUNTER, "1", partial = true)
        click(TOGGLE)
        waitForText(COUNTER, "0", partial = true)
        click(TOGGLE)
        waitForText(COUNTER, "1", partial = true)
    }
    browser.render(plan).htmlDocument {
        check(findSingle(COUNTER).text.trim().startsWith("1"))
        check(findSingle("#audit").text == "10") { "Expected one click at 1 and one at 0" }
    }
}

private class ConditionSite(archive: TodoMvc) : AutoCloseable {
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    private val threads = Executors.newFixedThreadPool(4)
    val origin = "http://127.0.0.1:${server.address.port}"
    val dom = domBrowser(allowUrl = { it.startsWith("$origin/") }).withConditions()
    val remote = RemotePlanBackend("$origin/plan", TOKEN)

    init {
        // A remote render makes nested loopback requests to the same fixture server.
        server.executor = threads
        server.createContext("/plan", RemotePlanRenderer(dom, TOKEN, { it.request.url.startsWith("$origin/") }))
        server.createContext("/") { exchange ->
            exchange.use {
                val path = it.requestURI.path
                val source = when (path) {
                    "/product" -> PRICE.encodeToByteArray()
                    in TodoMvc.apps.values -> checkNotNull(archive.read(path)).decodeToString()
                        .replace("</body>", "$AUDIT</body>").encodeToByteArray()
                    else -> archive.read(path)
                }
                val type = when {
                    path.endsWith(".js") -> "text/javascript"
                    path.endsWith(".css") -> "text/css"
                    else -> "text/html"
                }
                it.responseHeaders.add("Content-Type", type)
                if (source == null) it.sendResponseHeaders(404, -1) else {
                    it.sendResponseHeaders(200, source.size.toLong())
                    it.responseBody.write(source)
                }
            }
        }
        server.start()
    }

    override fun close() {
        server.stop(0)
        threads.shutdownNow()
    }
}

private const val PRICE = """
    <button id="large">Large</button><span id="price" data-sku="small">489.00</span><output id="calls">0</output>
    <script>
      const price = document.querySelector('#price');
      const calls = document.querySelector('#calls');
      document.querySelector('#large').onclick = () => {
        calls.textContent = Number(calls.textContent) + 1;
        setTimeout(() => {
          price.textContent = '499.00';
          price.setAttribute('data-sku', 'large');
        }, 360);
      };
    </script>
"""

// Test-only event log. No wait uses this element. The two apps and their scripts stay pinned.
private const val AUDIT = """
    <output id="audit" hidden></output>
    <script>
      document.addEventListener('click', event => {
        if (event.target.matches('$TOGGLE')) {
          const count = document.querySelector('$COUNTER').textContent.trim();
          document.querySelector('#audit').textContent += count[0];
        }
      }, true);
    </script>
"""

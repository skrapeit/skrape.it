package it.skrape.consumer

import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserTimeout
import it.skrape.browser.dom.DomOnlineSession
import it.skrape.browser.dom.DomWorker
import it.skrape.fetcher.Method
import it.skrape.fetcher.Request
import it.skrape.fetcher.SkrapeResponse
import kotlinx.coroutines.*
import kotlin.time.Duration.Companion.milliseconds

private const val SHOP = "https://shop.example"
private const val OFFER = """
    <button id="select">Choose</button>
    <a id="cart" href="/cart/order">Order</a>
    <script>
      let clicks = 0;
      document.querySelector('#select').onclick = () => {
        clicks++;
        if (clicks === 1) fetch('/price').then(r => r.text()).then(price => {
          document.querySelector('#select').textContent = price;
        });
      }
    </script>
"""

// Exercise the staged KLIB with no external transport or browser.
internal suspend fun checkOnline(worker: DomWorker) {
    val paths = mutableListOf<String>()
    suspend fun fetch(request: Request): SkrapeResponse {
        check(!request.followRedirects && request.method == Method.GET)
        val path = request.url.removePrefix(SHOP)
        paths += path
        val expected = if (path == "/cart/order") "cart=42" else null
        check(request.headers["Cookie"] == expected)
        val body = when (path) {
            "/" -> OFFER
            "/price" -> "48900"
            "/cart/order" -> """
                <button id="finish">ready</button>
                <script>
                  const button = document.querySelector('#finish');
                  button.addEventListener('click', () => { button.textContent = 'ordered'; });
                </script>
            """
            "/denied" -> """<a id="other" href="https://elsewhere.example/">skip</a>"""
            else -> error("Unauthorized request")
        }
        val headers = if (path == "/") mapOf("Set-Cookie" to listOf("cart=42; HttpOnly; Path=/cart")) else emptyMap()
        return SkrapeResponse(body, SkrapeResponse.Status(200, "OK"), "text/html", headers, cookies = emptyList())
    }

    DomOnlineSession(worker, "$SHOP/", ::fetch, { it.startsWith("$SHOP/") }).use { page ->
        check("Choose" in page.snapshot().html)
        check("48900" in page.snapshot { click("#select") }.html)
        check("48900" in page.snapshot().html)
        val after = page.snapshot {
            click("#cart")
            click("#finish")
        }
        check(">ordered</button>" in after.html && after.url == "$SHOP/cart/order")
        check(">ordered</button>" in page.snapshot().html)
    }
    check(paths == listOf("/", "/price", "/cart/order"))
    DomOnlineSession(worker, "$SHOP/denied", ::fetch, { true }).use { page ->
        check(runCatching { page.snapshot { click("#other") } }.exceptionOrNull() is BrowserFailure)
        check(runCatching { page.snapshot() }.exceptionOrNull() is IllegalStateException)
    }
    check(paths == listOf("/", "/price", "/cart/order", "/denied"))
    DomOnlineSession(worker, "$SHOP/", ::fetch, { true }, 5.milliseconds).use { page ->
        delay(25)
        check(runCatching { page.snapshot() }.exceptionOrNull() is BrowserTimeout)
        check(paths.size == 4)
    }
    coroutineScope {
        val started = CompletableDeferred<Unit>()
        DomOnlineSession(worker, "$SHOP/", { started.complete(Unit); awaitCancellation() }, { true }).use { page ->
            val attempt = launch { page.snapshot() }
            started.await()
            attempt.cancelAndJoin()
            check(runCatching { page.snapshot() }.exceptionOrNull() is IllegalStateException)
        }
    }
}

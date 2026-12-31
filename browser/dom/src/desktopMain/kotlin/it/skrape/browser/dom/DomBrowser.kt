package it.skrape.browser.dom

import it.skrape.fetcher.Request
import it.skrape.fetcher.SkrapeResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * Render online with one isolated [worker] process per document. Each backend limits concurrent
 * workers to [parallelism] (default 8). HTTP requests can run independently of this limit.
 * [configureNavigation] customizes navigation requests and does nothing by default.
 * Supply HttpFetcher::fetch from skrapeit-fetcher-async as [fetch], or a single-hop transport
 * that honors the remaining timeout, disables redirects and never retries uncertain actions.
 * [allowUrl] must restrict every destination. Also constrain network access outside the application.
 * A new render has a fresh cookie jar. A failed or cancelled render is never resumed automatically.
 * Browser policy mode rejects SHA-384 requirements on Native when no supported digest can authorize them.
 *
 * @throws IllegalArgumentException if [parallelism] is less than one.
 */
@Suppress("InjectDispatcher")
public fun domBrowser(
    worker: DomWorker,
    fetch: suspend (Request) -> SkrapeResponse,
    allowUrl: (String) -> Boolean,
    parallelism: Int = 8,
    configureNavigation: Request.() -> Unit = {},
): DomBackend {
    val permits = Semaphore(parallelism)
    return DomBackend(
        renderer = { url, html, steps, services ->
            permits.withPermit {
                withContext(Dispatchers.IO) {
                    NativeWorkerPipe(worker.bytes, session = false).use { pipe ->
                        pipe.exchange(coroutineContext) { it.exchange(url, html, steps, services) }
                    }
                }
            }
        },
        fetch = fetch,
        allowUrl = allowUrl,
        configureNavigation = configureNavigation,
    )
}

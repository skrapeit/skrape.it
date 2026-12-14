package it.skrape.fetcher

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

public class Scraper<R>(public val fetcher: NonBlockingFetcher<R>, public val preparedRequest: R) {
    public constructor(client: NonBlockingFetcher<R>) : this(client, client.requestBuilder)

    private val execution = Mutex()
    private var outcome: kotlin.Result<Result>? = null

    /** Configure the request before the first fetch. Use a new [skrape] block for a different request. */
    public suspend fun request(init: suspend R.() -> Unit): Scraper<R> =
        execution.withLock(owner = this) {
            check(outcome == null) { "Request already sent. Use a new skrape block to change it." }
            init(preparedRequest)
            this
        }

    /** Explicitly send the request again and replace the outcome read by [response] and [extractIt]. */
    public suspend fun scrape(): Result = execute(refresh = true)

    internal suspend fun execute(refresh: Boolean): Result {
        // A projection inside request { ... } must fail instead of waiting for its own configuration.
        check(!execution.holdsLock(this)) { "Finish configuring the request before sending it." }
        return execution.withLock {
            currentCoroutineContext().ensureActive()
            if (!refresh) outcome?.let { return@withLock it.getOrThrow() }
            // Even a failed or cancelled POST may have reached the server. Only retry explicitly.
            runCatching { fetcher.fetch(preparedRequest) }.also { outcome = it }.getOrThrow()
        }
    }
}

public suspend fun <R, T> skrape(fetcher: NonBlockingFetcher<R>, init: suspend Scraper<R>.() -> T): T =
    Scraper(fetcher).init()

/** Read the latest outcome, fetching once on first use. Projections run outside the fetch lock. */
public suspend fun <T> Scraper<*>.response(result: suspend Result.() -> T): T = execute(refresh = false).result()

/**
 * Populate a mutable model or builder created by [factory] using the same response as [response].
 * For immutable values, call the constructor directly inside [response].
 */
public suspend fun <T : Any> Scraper<*>.extractIt(
    factory: () -> T,
    result: Result.(T) -> Unit,
): T = response { factory().also { result(it) } }

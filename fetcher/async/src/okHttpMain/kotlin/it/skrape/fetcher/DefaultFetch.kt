package it.skrape.fetcher

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttpConfig
import okhttp3.Dispatcher
import okhttp3.Interceptor
import okhttp3.RequestBody
import okio.BufferedSink
import java.util.concurrent.Executors

internal actual suspend fun HttpClient.fetch(request: Request): SkrapeResponse = readResponse(request)

internal actual fun defaultFetch(followsRedirects: Boolean): suspend (Request) -> SkrapeResponse =
    defaultHttpClient(followsRedirects)::fetch

internal fun defaultHttpClient(
    followsRedirects: Boolean,
    createDispatcher: () -> Dispatcher = ::daemonDispatcher,
): HttpClient = HttpClient {
    configureDefaultClient(followsRedirects)
    engine {
        if (this !is OkHttpConfig) return@engine
        // Ktor runs config for each timeout variant. Keep the pool scoped to this engine.
        val sharedDispatcher = createDispatcher()
        config {
            dispatcher(sharedDispatcher)
            addInterceptor(sendMutationsOnce)
        }
    }
}

// Match OkHttp's cached pool without keeping a finished CLI alive for its 60-second idle timeout.
internal fun daemonDispatcher(): Dispatcher = Dispatcher(
    Executors.newCachedThreadPool { task -> Thread(task, "skrape HTTP").apply { isDaemon = true } },
)

// Disabling connection retries alone still lets OkHttp repeat a 503 with Retry-After: 0.
// Ktor supplies a request body (possibly empty) for every mutation.
internal val sendMutationsOnce: Interceptor = Interceptor { chain ->
    val request = chain.request()
    val body = request.body
    if (body == null || request.method == "OPTIONS") {
        chain.proceed(request)
    } else {
        val once = request.newBuilder().method(request.method, SingleUseBody(body)).build()
        chain.withRetryOnConnectionFailure(false).proceed(once)
    }
}

private class SingleUseBody(private val delegate: RequestBody) : RequestBody() {
    override fun contentType() = delegate.contentType()
    override fun contentLength() = delegate.contentLength()
    override fun isOneShot() = true
    override fun writeTo(sink: BufferedSink) = delegate.writeTo(sink)
}

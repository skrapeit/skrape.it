package it.skrape.fetcher

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttpConfig
import okhttp3.Dispatcher
import java.util.concurrent.Executors

internal actual fun defaultFetch(followsRedirects: Boolean): suspend (Request) -> SkrapeResponse {
    val client = HttpClient {
        configureDefaultClient(followsRedirects)
        engine {
            if (this is OkHttpConfig) config { dispatcher(daemonDispatcher()) }
        }
    }
    return client::fetch
}

// Match OkHttp's cached pool without keeping a finished CLI alive for its 60-second idle timeout.
internal fun daemonDispatcher(): Dispatcher = Dispatcher(
    Executors.newCachedThreadPool { task -> Thread(task, "skrape HTTP").apply { isDaemon = true } },
)

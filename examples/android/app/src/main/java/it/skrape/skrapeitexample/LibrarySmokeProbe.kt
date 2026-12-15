package it.skrape.skrapeitexample

import android.content.res.Resources
import androidx.annotation.Keep
import it.skrape.core.htmlDocument
import it.skrape.fetcher.HttpFetcher
import it.skrape.fetcher.response
import it.skrape.fetcher.skrape
import kotlinx.coroutines.runBlocking

// Keep only this instrumentation entry point. R8 can shrink and optimize the library itself.
@Keep
object LibrarySmokeProbe {
    fun parse(html: String): String = htmlDocument(html) { titleText }

    fun sampleProfiles(resources: Resources): List<String> =
        loadSampleProfiles(resources).map { "${it.name} — ${it.role}" }

    fun fetch(
        url: String,
        proxyPort: Int? = null,
        proxyUser: String? = null,
        proxyPassword: String? = null,
    ): String = runBlocking {
        skrape(HttpFetcher) {
            request {
                this.url = url
                if (proxyPort != null) {
                    proxy {
                        host = "127.0.0.1"
                        port = proxyPort
                        username = proxyUser
                        password = proxyPassword
                    }
                }
            }
            response { htmlDocument { titleText } }
        }
    }
}

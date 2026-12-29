package it.skrape.browserpoc

import it.skrape.browser.BrowserBackend
import it.skrape.browser.BrowserTimeout
import it.skrape.browser.cdp.CdpBackend
import it.skrape.browser.dom.ResourcePolicy
import it.skrape.browser.dom.domBrowser
import java.io.File
import kotlin.time.TimeSource
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

// One JVM per engine. Keep the fixture server, sampler and other engines out of this process tree.
suspend fun main(args: Array<String>): Unit = MissingPage().use { missing ->
    val (engine, origin) = args
    val offers = args.getOrNull(2)?.takeIf(String::isNotEmpty)
    val backend = when (engine) {
        "dom" -> domBrowser(ResourcePolicy.BROWSER, allowUrl = {
            it.startsWith("$origin/") || it.startsWith("${missing.origin}/") ||
                offers != null && it.startsWith("$offers/")
        })
        "chromium", "blood" -> configuredCdp(engine)
        else -> error("Unknown engine $engine")
    }
    val extra = offers?.let { offerCases(it) + lossCases(it) }.orEmpty()
    val cases = (smokeCases(origin, missing) + todoCases(origin) + extra).associateBy { it.name }
    println("ready")
    while (true) {
        val case = cases.getValue(readlnOrNull() ?: return)
        println(runCase(backend, case, profile = offers != null))
    }
}

internal fun configuredCdp(engine: String, path: String? = System.getenv("SKRAPE_${engine.uppercase()}")): CdpBackend {
    val variable = "SKRAPE_${engine.uppercase()}"
    require(!path.isNullOrBlank()) { "Set $variable to a browser executable" }
    val file = File(path)
    require(file.isFile && file.canExecute()) { "Invalid $variable" }
    return when (engine) {
        "blood" -> CdpBackend.blood(file.toPath())
        "chromium" -> CdpBackend(file.toPath())
        else -> error("Unknown CDP engine $engine")
    }
}

internal suspend fun runCase(backend: BrowserBackend, case: ComparisonCase, profile: Boolean = false) = buildJsonObject {
    val start = TimeSource.Monotonic.markNow()
    try {
        val result = if (profile) {
            case.run(backend) { put("profile", it.metrics()) }
        } else {
            case.run(backend)
        }
        put("status", result)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        put("status", if (e is BrowserTimeout) "timeout" else "failure")
        put("reason", "${e.javaClass.simpleName}: ${e.message.orEmpty().take(300)}")
    }
    put("elapsedMs", start.elapsedNow().inWholeMicroseconds / 1000.0)
}

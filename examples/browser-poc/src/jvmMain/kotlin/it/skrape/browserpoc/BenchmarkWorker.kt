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
    val backend = when (engine) {
        "dom" -> domBrowser(ResourcePolicy.BROWSER, allowUrl = {
            it.startsWith("$origin/") || it.startsWith("${missing.origin}/")
        })
        "chromium", "blood" -> {
            val variable = "SKRAPE_${engine.uppercase()}"
            val file = File(System.getenv(variable))
            require(file.isFile && file.canExecute()) { "Invalid $variable" }
            CdpBackend(file.toPath())
        }
        else -> error("Unknown engine $engine")
    }
    val cases = (smokeCases(origin, missing) + todoCases(origin)).associateBy { it.name }
    println("ready")
    while (true) {
        val case = cases.getValue(readlnOrNull() ?: return)
        println(runCase(backend, case))
    }
}

internal suspend fun runCase(backend: BrowserBackend, case: ComparisonCase) = buildJsonObject {
    val start = TimeSource.Monotonic.markNow()
    try {
        put("status", case.run(backend))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        put("status", if (e is BrowserTimeout) "timeout" else "failure")
        put("reason", "${e.javaClass.simpleName}: ${e.message.orEmpty().take(300)}")
    }
    put("elapsedMs", start.elapsedNow().inWholeMicroseconds / 1000.0)
}

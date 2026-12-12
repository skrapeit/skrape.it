package it.skrape.browserpoc

import it.skrape.browser.BrowserTimeout
import kotlinx.serialization.json.JsonPrimitive
import kotlin.time.TimeSource

internal fun jsString(value: String): String = JsonPrimitive(value).toString()

internal class Deadline(private val timeoutMillis: Int) {
    private val start = TimeSource.Monotonic.markNow()

    fun remainingMillis(): Int {
        val remaining = timeoutMillis - start.elapsedNow().inWholeMilliseconds
        if (remaining <= 0) throw BrowserTimeout("Browser request exceeded $timeoutMillis ms")
        return remaining.toInt()
    }
}

internal fun scriptExpression(source: String): String =
    "(function () { (function () {\n$source\n})(); return 'ok'; })()"

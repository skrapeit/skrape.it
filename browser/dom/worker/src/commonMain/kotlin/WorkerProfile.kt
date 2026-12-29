package it.skrape.script.host

import it.skrape.browser.protocol.WorkerWire
import it.skrape.script.port.JavaScriptEngine
import it.skrape.script.port.JavaScriptRealm
import it.skrape.script.port.Script
import kotlin.time.TimeSource

// The order is part of the v1 reply.
internal enum class WorkerStage { INIT, PARSE, SCRIPT, SERIALIZE, PARENT }

/** One synchronous document. Each boundary ends one interval and starts the next at the same instant. */
internal class WorkerProfile(clock: TimeSource = TimeSource.Monotonic) {
    private val start = clock.markNow()
    private val totals = LongArray(WorkerStage.entries.size)
    private var active: WorkerStage? = null
    private var boundary = 0L

    fun switchTo(stage: WorkerStage?): WorkerStage? {
        val now = start.elapsedNow().inWholeNanoseconds
        val previous = active
        if (previous != null) totals[previous.ordinal] += now - boundary
        active = stage
        boundary = now
        return previous
    }

    // The parser opens the first realm lazily. Script callbacks can enter the parent pipe in turn.
    fun instrument(engine: JavaScriptEngine): JavaScriptEngine = JavaScriptEngine { host ->
        val realm = during(WorkerStage.INIT) { engine.open(host) }
        object : JavaScriptRealm by realm {
            override fun bootstrap() = during(WorkerStage.INIT) { realm.bootstrap() }
            override fun evaluate(script: Script) = during(WorkerStage.SCRIPT) { realm.evaluate(script) }
        }
    }

    fun encode(): String {
        check(active == null && totals.all { it >= 0 })
        val line = totals.joinToString(" ", prefix = "v1 ")
        check(line.length <= WorkerWire.PROFILE_BYTES)
        return line
    }
}

internal inline fun <T> WorkerProfile?.during(stage: WorkerStage, block: () -> T): T {
    val previous = this?.switchTo(stage)
    try {
        return block()
    } finally {
        this?.switchTo(previous)
    }
}

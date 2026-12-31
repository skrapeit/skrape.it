package it.skrape.browserpoc

import java.io.File
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.time.TimeSource
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

internal const val SAMPLE_MS = 10L

internal fun startWorker(name: String, origin: String, offers: String? = null): Result<EngineProcess> = try {
    Result.success(EngineProcess(name, origin, offers))
} catch (e: InterruptedException) {
    throw e
} catch (e: Exception) {
    Result.failure(e)
}

internal fun failure(reason: String, status: String = "failure") = buildJsonObject {
    put("status", status)
    put("reason", reason)
}

internal class EngineProcess(name: String, origin: String, private val offers: String? = null) : AutoCloseable {
    private val start = TimeSource.Monotonic.markNow()
    private val process = ProcessBuilder(
        File(System.getProperty("java.home"), "bin/java").path,
        "-cp", System.getProperty("java.class.path"),
        "it.skrape.browserpoc.BenchmarkWorkerKt", name, origin, offers.orEmpty(),
    ).redirectError(ProcessBuilder.Redirect.INHERIT).start()
    private val reader = process.inputReader()
    private val commands = process.outputWriter()
    val startupMs: Long

    init {
        try {
            val ready = CompletableFuture.supplyAsync { reader.readLine() }.get(30, TimeUnit.SECONDS)
            check(ready == "ready") { "$name did not start" }
            startupMs = start.elapsedNow().inWholeMilliseconds
        } catch (e: Exception) {
            close()
            throw e
        }
    }

    fun run(case: ComparisonCase): JsonObject {
        if (!process.isAlive) return failure("Worker unavailable after earlier failure", "unavailable")
        val metrics = ProcessTreeSample(process.toHandle(), profile = offers != null)
        metrics.sample()
        val limit = case.request.timeout.inWholeMilliseconds + 5_000
        val start = TimeSource.Monotonic.markNow()
        val result = try {
            commands.write(case.name)
            commands.newLine()
            commands.flush()
            val response = CompletableFuture.supplyAsync { reader.readLine() }
            while (!response.isDone && start.elapsedNow().inWholeMilliseconds < limit) {
                try {
                    response.get(SAMPLE_MS, TimeUnit.MILLISECONDS)
                } catch (_: TimeoutException) {
                    metrics.sample()
                }
            }
            if (!response.isDone) {
                stop()
                failure("Worker exceeded ${limit}ms", "timeout")
            } else {
                Json.parseToJsonElement(checkNotNull(response.get()) { "Worker exited" }).jsonObject
            }
        } catch (e: InterruptedException) {
            throw e
        } catch (e: Exception) {
            stop()
            failure("Worker protocol failed: ${e.javaClass.simpleName}")
        }
        if (process.isAlive) metrics.sample()
        return JsonObject(result + metrics.metrics())
    }

    private fun stop() {
        process.descendants().use { children -> children.forEach { it.destroyForcibly() } }
        process.destroyForcibly()
        process.waitFor(5, TimeUnit.SECONDS)
    }

    override fun close() {
        try {
            commands.close()
            if (!process.waitFor(3, TimeUnit.SECONDS)) stop()
        } finally {
            if (process.isAlive) stop()
            reader.close()
        }
    }
}

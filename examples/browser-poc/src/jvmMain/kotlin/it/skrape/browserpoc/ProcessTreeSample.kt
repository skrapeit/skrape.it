package it.skrape.browserpoc

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.io.IOException

// Sample from the coordinator so its CPU and memory do not count towards the worker.
// Processes that start and exit between observations can escape sampling entirely.
internal class ProcessTreeSample(private val root: ProcessHandle) {
    private val linux = System.getProperty("os.name") == "Linux"
    private val previousCpu = mutableMapOf<ProcessHandle, Long?>()
    private var cpuNanos: Long? = null
    private var peakRssKiB: Long? = null
    private var peakThreads: Long? = null
    private var samples = 0
    private var incompleteSamples = 0

    fun sample() {
        val processes = root.descendants().use { listOf(root) + it.toList() }
        var rss = 0L
        var threads = 0L
        var incomplete = false
        for (process in processes) {
            if (!sampleCpu(process)) incomplete = true
            if (!linux) continue
            val status = process.linuxStatus()
            if (status == null) {
                incomplete = true
            } else {
                rss += status.rssKiB
                threads += status.threads
            }
        }
        if (threads > 0) {
            peakRssKiB = maxOf(peakRssKiB ?: 0L, rss)
            peakThreads = maxOf(peakThreads ?: 0L, threads)
        }
        if (incomplete) incompleteSamples++
        samples++
    }

    private fun sampleCpu(process: ProcessHandle): Boolean {
        // The worker and pre-existing children need a baseline. New children count from launch.
        val previous = previousCpu.getOrDefault(process, if (samples == 0) null else 0L)
        val now = process.info().totalCpuDuration().orElse(null)?.toNanos()
        previousCpu[process] = now ?: previous
        if (now == null) return false
        if (previous != null) cpuNanos = (cpuNanos ?: 0L) + (now - previous).coerceAtLeast(0L)
        return true
    }

    fun metrics(): JsonObject = buildJsonObject {
        put("cpuMs", cpuNanos?.div(1_000_000.0))
        put("peakRssKiB", peakRssKiB)
        put("peakThreads", peakThreads)
        put("samples", samples)
        put("incompleteSamples", incompleteSamples)
    }
}

private data class LinuxStatus(val rssKiB: Long, val threads: Long)

private fun ProcessHandle.linuxStatus(): LinuxStatus? = try {
    File("/proc/${pid()}/status").useLines { lines ->
        var rss: Long? = null
        for (line in lines) {
            if (line.startsWith("VmRSS:")) rss = line.substringAfter(':').trim().substringBefore(' ').toLongOrNull()
            if (line.startsWith("Threads:")) {
                val threads = line.substringAfter(':').trim().toLongOrNull()
                if (rss != null && threads != null) return@useLines LinuxStatus(rss, threads)
            }
        }
        null
    }
} catch (_: IOException) {
    // A renderer can disappear after the process tree was enumerated.
    null
}

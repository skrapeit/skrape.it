package it.skrape.browserpoc

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.io.IOException

// Sample from the coordinator so its CPU and memory do not count towards the worker.
// Processes that start and exit between observations can escape sampling entirely.
internal class ProcessTreeSample(private val root: ProcessHandle, profile: Boolean = false) {
    private val linux = System.getProperty("os.name") == "Linux"
    private val totals = ProcessTreeTotals(linux, profileRoot = root.takeIf { profile })

    fun sample() {
        val processes = root.descendants().use { listOf(root) + it.toList() }
        totals.record(processes.map { process ->
            val cpu = process.info().totalCpuDuration().orElse(null)?.toNanos()
            ProcessReading(process, cpu, if (linux) process.linuxStatus() else null)
        })
    }

    fun metrics(): JsonObject = totals.metrics()
}

internal class ProcessReading<P>(val process: P, val cpuNanos: Long?, val status: LinuxStatus?)

internal class ProcessTreeTotals<P>(private val linux: Boolean, private val profileRoot: P? = null) {
    private val previousCpu = mutableMapOf<P, Long?>()
    private var cpuNanos: Long? = null
    private var peakRssKiB: Long? = null
    private var peakThreads: Long? = null
    private var samples = 0
    private var incompleteSamples = 0
    private val observedChildren = mutableSetOf<P>()
    private var childHwmKiB: Long? = null

    fun record(readings: List<ProcessReading<P>>) {
        var rss = 0L
        var threads = 0L
        var incomplete = false
        for (reading in readings) {
            if (!sampleCpu(reading.process, reading.cpuNanos)) incomplete = true
            if (!linux) continue
            val status = reading.status
            if (status == null) {
                incomplete = true
            } else {
                rss += status.rssKiB
                threads += status.threads
                // The long-lived adapter JVM would carry its high water mark across cases.
                if (profileRoot != null && reading.process != profileRoot && status.hwmKiB != null) {
                    observedChildren += reading.process
                    childHwmKiB = maxOf(childHwmKiB ?: 0L, status.hwmKiB)
                }
            }
        }
        if (threads > 0) {
            peakRssKiB = maxOf(peakRssKiB ?: 0L, rss)
            peakThreads = maxOf(peakThreads ?: 0L, threads)
        }
        if (incomplete) incompleteSamples++
        samples++
    }

    private fun sampleCpu(process: P, now: Long?): Boolean {
        // The worker and pre-existing children need a baseline. New children count from launch.
        val previous = previousCpu.getOrDefault(process, if (samples == 0) null else 0L)
        previousCpu[process] = now ?: previous
        if (now == null) return false
        if (previous != null) cpuNanos = (cpuNanos ?: 0L) + (now - previous).coerceAtLeast(0L)
        return true
    }

    fun metrics(): JsonObject = buildJsonObject {
        put("cpuMs", cpuNanos?.div(1_000_000.0))
        put("peakRssKiB", peakRssKiB)
        if (profileRoot != null) {
            put("childHwmKiB", childHwmKiB)
            put("childrenObserved", observedChildren.size)
        }
        put("peakThreads", peakThreads)
        put("samples", samples)
        put("incompleteSamples", incompleteSamples)
    }
}

internal data class LinuxStatus(val rssKiB: Long, val threads: Long, val hwmKiB: Long? = null)

private fun ProcessHandle.linuxStatus(): LinuxStatus? = try {
    File("/proc/${pid()}/status").useLines { lines ->
        var rss: Long? = null
        var highWater: Long? = null
        for (line in lines) {
            if (line.startsWith("VmHWM:")) highWater = line.substringAfter(':').trim().substringBefore(' ').toLongOrNull()
            if (line.startsWith("VmRSS:")) rss = line.substringAfter(':').trim().substringBefore(' ').toLongOrNull()
            if (line.startsWith("Threads:")) {
                val threads = line.substringAfter(':').trim().toLongOrNull()
                if (rss != null && threads != null) return@useLines LinuxStatus(rss, threads, highWater)
            }
        }
        null
    }
} catch (_: IOException) {
    // A renderer can disappear after the process tree was enumerated.
    null
}

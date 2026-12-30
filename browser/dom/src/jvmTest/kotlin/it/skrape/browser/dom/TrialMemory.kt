package it.skrape.browser.dom

import java.io.File
import java.io.IOException

// Each trial runs in its own JVM. Its only descendants are DOM workers.
internal class TrialMemory {
    private val jvm = ProcessHandle.current()
    private val linux = System.getProperty("os.name") == "Linux"

    fun sample(): TrialReading {
        val children = jvm.descendants().use { it.toList() }
        return TrialReading(rssKiB(jvm), children.map(::rssKiB))
    }

    private fun rssKiB(process: ProcessHandle): Long? {
        if (!linux) return null
        return try {
            File("/proc/${process.pid()}/status").useLines(block = ::residentKiB)
        } catch (_: IOException) {
            // A worker can exit between enumeration and reading its status.
            null
        }
    }
}

private val RSS_LINE = Regex("""VmRSS:\s+([0-9]+)\s+kB\s*""")

internal fun residentKiB(lines: Sequence<String>): Long? {
    val line = lines.firstOrNull { it.startsWith("VmRSS:") } ?: return null
    return RSS_LINE.matchEntire(line)?.groupValues?.get(1)?.toLongOrNull()
}

internal class TrialReading(val jvmRssKiB: Long?, descendants: List<Long?>) {
    val children = descendants.size
    val childRssKiB = if (children == 0 && jvmRssKiB == null) null else descendants.completeSum()
    val treeRssKiB = listOf(jvmRssKiB, childRssKiB).completeSum()
    val incomplete = treeRssKiB == null
}

private fun List<Long?>.completeSum(): Long? {
    var sum = 0L
    for (value in this) {
        if (value == null || value > Long.MAX_VALUE - sum) return null
        sum += value
    }
    return sum
}

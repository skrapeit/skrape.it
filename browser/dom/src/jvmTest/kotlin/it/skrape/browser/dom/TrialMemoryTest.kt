package it.skrape.browser.dom

import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.assertions.isEqualTo
import strikt.assertions.isFalse
import strikt.assertions.isNull
import strikt.assertions.isTrue

internal class TrialMemoryTest {
    @Test
    fun readsCurrentRssInsteadOfTheHighWaterMark() {
        val lines = sequenceOf("VmHWM:\t  1024 kB", "VmRSS:\t   320 kB", "RssAnon: 128 kB")
        expectThat(residentKiB(lines)).isEqualTo(320L)
        expectThat(residentKiB(sequenceOf("VmRSS: 0 kB"))).isEqualTo(0L)
    }

    @Test
    fun missingOrMalformedRssIsUnavailable() {
        val invalid = listOf(
            "VmHWM: 10 kB", "VmRSS:", "VmRSS: -1 kB", "VmRSS: 15 MB", "VmRSS: 9223372036854775808 kB",
        )
        for (line in invalid) {
            expectThat(residentKiB(sequenceOf(line))).isNull()
        }
    }

    @Test
    fun sumsOnlyChildrenOfThisSampleAndCountsTheJvmOnce() {
        val busy = TrialReading(100, listOf(20, 30))
        expectThat(busy.children).isEqualTo(2)
        expectThat(busy.childRssKiB).isEqualTo(50L)
        expectThat(busy.treeRssKiB).isEqualTo(150L)
        expectThat(busy.incomplete).isFalse()

        val idle = TrialReading(80, emptyList())
        expectThat(idle.children).isEqualTo(0)
        expectThat(idle.childRssKiB).isEqualTo(0L)
        expectThat(idle.treeRssKiB).isEqualTo(80L)
    }

    @Test
    fun incompleteOrOverflowingChildTotalsKeepOnlyTheJvmReading() {
        for (rss in listOf(listOf(20L, null), listOf(null, null), listOf(Long.MAX_VALUE, 1L))) {
            val reading = TrialReading(100, rss)
            expectThat(reading.children).isEqualTo(2)
            expectThat(reading.jvmRssKiB).isEqualTo(100L)
            expectThat(reading.childRssKiB).isNull()
            expectThat(reading.treeRssKiB).isNull()
            expectThat(reading.incomplete).isTrue()
        }
    }

    @Test
    fun unavailableProcfsNeverReportsZeroMemory() {
        val unavailable = TrialReading(null, emptyList())
        expectThat(unavailable.childRssKiB).isNull()
        expectThat(unavailable.treeRssKiB).isNull()
        expectThat(unavailable.incomplete).isTrue()

        val childOnly = TrialReading(null, listOf(20))
        expectThat(childOnly.childRssKiB).isEqualTo(20L)
        expectThat(childOnly.treeRssKiB).isNull()
    }
}

package it.skrape.browserpoc

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.assertions.isEqualTo

class ProcessTreeSampleTest {
    @Test
    fun `worker high water marks exclude the adapter JVM and are never added together`() {
        val totals = ProcessTreeTotals(linux = true, profileRoot = "adapter")
        val adapter = ProcessReading("adapter", 0L, LinuxStatus(90, 1, 200))
        totals.record(listOf(adapter))
        expectThat(totals.metrics()["childHwmKiB"]).isEqualTo(JsonNull)
        totals.record(listOf(adapter, ProcessReading("a", 0, LinuxStatus(30, 2, 55))))
        totals.record(listOf(adapter, ProcessReading("a", 0, LinuxStatus(20, 2, 65))))
        totals.record(listOf(adapter, ProcessReading("b", 0, LinuxStatus(40, 2, 42))))
        val metrics = totals.metrics()
        expectThat(metrics["childrenObserved"]).isEqualTo(JsonPrimitive(2))
        expectThat(metrics["childHwmKiB"]).isEqualTo(JsonPrimitive(65))
        expectThat(metrics["peakRssKiB"]).isEqualTo(JsonPrimitive(130))
    }

    @Test
    fun `CPU counts new children from launch and peaks use simultaneous readings`() {
        val totals = ProcessTreeTotals<String>(linux = true)
        totals.record(listOf(
            ProcessReading("worker", 100_000_000, LinuxStatus(90, 1)),
            ProcessReading("existing", 50_000_000, LinuxStatus(10, 9)),
        ))
        expectThat(totals.metrics()["cpuMs"]).isEqualTo(JsonNull)

        totals.record(listOf(
            ProcessReading("worker", 104_000_000, LinuxStatus(80, 3)),
            ProcessReading("existing", 51_000_000, LinuxStatus(30, 2)),
            ProcessReading("new", 7_000_000, LinuxStatus(40, 2)),
        ))
        expectThat(totals.metrics()["cpuMs"]).isEqualTo(JsonPrimitive(12.0))

        totals.record(listOf(
            ProcessReading("worker", 106_000_000, LinuxStatus(45, 6)),
            ProcessReading("existing", null, null),
            ProcessReading("new", 7_000_000, LinuxStatus(30, 8)),
        ))
        totals.record(listOf(
            ProcessReading("worker", 107_000_000, LinuxStatus(80, 2)),
            ProcessReading("existing", 54_000_000, LinuxStatus(60, 1)),
        ))
        val metrics = totals.metrics()
        expectThat(metrics["cpuMs"]).isEqualTo(JsonPrimitive(18.0))
        expectThat(metrics["peakRssKiB"]).isEqualTo(JsonPrimitive(150))
        expectThat(metrics["peakThreads"]).isEqualTo(JsonPrimitive(14))
        expectThat(metrics["samples"]).isEqualTo(JsonPrimitive(4))
        expectThat(metrics["incompleteSamples"]).isEqualTo(JsonPrimitive(1))
    }

    @Test
    fun `hosts without procfs report unavailable peaks without marking a CPU sample incomplete`() {
        val totals = ProcessTreeTotals<String>(linux = false)
        totals.record(listOf(ProcessReading("worker", 0, null)))
        totals.record(listOf(ProcessReading("worker", 500_000, null)))
        val metrics = totals.metrics()
        expectThat(metrics["cpuMs"]).isEqualTo(JsonPrimitive(0.5))
        expectThat(metrics["peakRssKiB"]).isEqualTo(JsonNull)
        expectThat(metrics["peakThreads"]).isEqualTo(JsonNull)
        expectThat(metrics["incompleteSamples"]).isEqualTo(JsonPrimitive(0))
    }
}

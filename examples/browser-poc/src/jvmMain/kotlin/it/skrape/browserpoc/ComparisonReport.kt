package it.skrape.browserpoc

import it.skrape.browser.cdp.CdpBackend
import it.skrape.browser.dom.DomBackend
import it.skrape.fetcher.HttpFetcher
import it.skrape.fixtures.Fixtures
import it.skrape.fixtures.TodoMvc
import java.io.File
import java.io.OutputStream
import java.security.DigestInputStream
import java.security.MessageDigest
import java.time.Instant
import java.util.HexFormat
import kotlin.math.ceil
import kotlinx.serialization.json.*

internal fun JsonObject.passed() = getValue("status").jsonPrimitive.content in setOf("pass", "expected-timeout", "expected-missing")

private fun List<Double>.percentile(percent: Int): Double? =
    if (isEmpty()) null else sorted()[ceil(size * percent / 100.0).toInt() - 1]

internal fun summarize(rows: List<JsonObject>): JsonArray = buildJsonArray {
    val groups = rows.groupBy { listOf(it.getValue("phase"), it.getValue("engine"), it.getValue("case")) }
    for ((key, group) in groups) {
        val passed = group.filter { it.passed() }
        val times = passed.map { it.getValue("elapsedMs").jsonPrimitive.double }
        fun numbers(field: String) = group.mapNotNull { it[field]?.jsonPrimitive?.doubleOrNull }
        addJsonObject {
            put("phase", key[0])
            put("engine", key[1])
            put("case", key[2])
            put("attempts", group.size)
            put("successes", times.size)
            put("failures", group.size - times.size)
            put("unavailable", group.count { it["status"] == JsonPrimitive("unavailable") })
            put("timeouts", group.count { it["status"] == JsonPrimitive("timeout") })
            put("expectedTimeouts", group.count { it["status"] == JsonPrimitive("expected-timeout") })
            put("expectedMisses", group.count { it["status"] == JsonPrimitive("expected-missing") })
            put("p50Ms", times.percentile(50))
            put("p95Ms", times.percentile(95))
            put("cpuSamples", numbers("cpuMs").size)
            put("medianCpuMs", numbers("cpuMs").percentile(50))
            put("peakRssKiB", numbers("peakRssKiB").maxOrNull()?.toLong())
            put("peakThreads", numbers("peakThreads").maxOrNull()?.toLong())
            if (group.any { "childHwmKiB" in it }) {
                put("childHwmSamples", numbers("childHwmKiB").size)
                put("childHwmKiB", numbers("childHwmKiB").maxOrNull()?.toLong())
            }
            if (group.any { "profile" in it || "childHwmKiB" in it }) {
                val profiles = passed.mapNotNull { it["profile"]?.jsonObject }
                put("profileSamples", profiles.size)
                putJsonObject("profile") {
                    for (field in profiles.flatMap { it.keys }.distinct()) {
                        val values = profiles.map { it.getValue(field).jsonPrimitive.double }
                        putJsonObject(field) {
                            put("p50", values.percentile(50))
                            put("p95", values.percentile(95))
                        }
                    }
                }
            }
        }
    }
}

private fun File.sha256(): String {
    val digest = MessageDigest.getInstance("SHA-256")
    DigestInputStream(inputStream(), digest).use { it.transferTo(OutputStream.nullOutputStream()) }
    return HexFormat.of().formatHex(digest.digest())
}

private fun Class<*>.artifact() = File(protectionDomain.codeSource.location.toURI())

internal fun environment(engines: List<String>, mode: String) = buildJsonObject {
    val full = mode != "smoke"
    fun label(key: String) = System.getenv(key)?.takeIf { it.isNotBlank() }.also {
        require(!full || it != null) { "Set $key for $mode" }
    }
    val runtime = Runtime.getRuntime()
    put("started", Instant.now().toString())
    if (mode.isProfile()) put("mode", mode)
    put("revision", label("SKRAPE_REVISION"))
    put("os", "${System.getProperty("os.name")} ${System.getProperty("os.version")} ${System.getProperty("os.arch")}")
    put("jvm", "${System.getProperty("java.vendor")} ${System.getProperty("java.runtime.version")}")
    put("coordinatorProcessors", runtime.availableProcessors())
    put("coordinatorMaxHeapBytes", runtime.maxMemory())
    putJsonObject("cgroupV2") {
        for (limit in listOf("cpu.max", "memory.max", "pids.max")) {
            put(limit, runCatching { File("/sys/fs/cgroup/$limit").readText().trim() }.getOrNull())
        }
    }
    put("fixtures", Fixtures::class.java.artifact().name)
    putJsonObject("artifactSha256") {
        for (type in listOf(Fixtures::class.java, CdpBackend::class.java, HttpFetcher::class.java, ComparisonCase::class.java)) {
            val artifact = type.artifact()
            put(artifact.name, if (artifact.isFile) artifact.sha256() else null)
        }
    }
    put("todoMvc", if (full) TodoMvc.REVISION else null)
    put("resourcePolicy", "Loopback fixtures, same-origin GETs, domBrowser BROWSER, CDP browser defaults")
    put("sampleIntervalMs", SAMPLE_MS)
    putJsonObject("engines") {
        for (engine in engines) {
            val prefix = "SKRAPE_${engine.uppercase()}"
            val file = if (engine == "dom") {
                DomBackend::class.java.artifact()
            } else {
                File(System.getenv(prefix))
            }
            val readable = file.isFile && file.canRead()
            require(mode != "blood" || readable && file.canExecute()) {
                "SKRAPE_BLOOD must point to a readable executable for qualification"
            }
            putJsonObject(engine) {
                put("version", if (engine == "dom") file.name else label("${prefix}_VERSION"))
                put("sha256", if (readable) file.sha256() else null)
            }
        }
    }
    putJsonArray("omissions") {
        if (!full) add("Smoke mode skips TodoMVC, warm-up and repeated measurements.")
        if (mode.isProfile()) {
            add("DOM profiling only. Failed renders, including the expected selector miss, have no completed profile.")
            if (mode == "profile-loss") add("Intentional accuracy losses only. No warm-up or baseline fixtures.")
        } else if (mode == "blood") {
            add("Blood qualification skips other engines, warm-up and repeated measurements.")
        } else {
            for (engine in listOf("chromium", "blood") - engines.toSet()) add("$engine executable not supplied.")
        }
        if (System.getProperty("os.name") != "Linux") add("Tree RSS and thread counts require Linux procfs. CPU can be unavailable.")
        add("CPU and peaks are sampled. Brief children may be missed and RSS may count shared pages more than once.")
        add("Each render launches a fresh browser or worker. Warm runs reuse only the adapter JVM.")
    }
}

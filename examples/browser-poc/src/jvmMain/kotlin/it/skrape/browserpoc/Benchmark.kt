package it.skrape.browserpoc

import it.skrape.fixtures.Fixtures
import it.skrape.fixtures.TodoMvc
import java.io.File
import kotlinx.serialization.json.*

/** Run local checks without contacting a live site. See the example README for machine setup. */
fun main(args: Array<String>) {
    require(args.size == 2 && args[0] == "smoke" ||
        args.size == 3 && args[0] == "blood" ||
        args.size == 4 && args[0] in setOf("measure", "profile", "profile-loss")) {
        "Usage: smoke <report.json> | blood <report.json> <TodoMVC.zip> | " +
            "(measure|profile|profile-loss) <report.json> <TodoMVC.zip> <rounds>"
    }
    val mode = args[0]
    val output = File(args[1])
    val rounds = args.getOrNull(3)?.toInt() ?: 1
    require(rounds in 1..100)
    val names = benchmarkEngines(mode, System.getenv("SKRAPE_CHROMIUM"), System.getenv("SKRAPE_BLOOD"))
    val host = environment(names, mode)
    val archive = if (mode == "smoke") null else TodoMvc(File(args[2]))
    archive.use {
        (if (archive == null) Fixtures() else Fixtures(archive)).use { site ->
            val cases = smokeCases(site.baseUrl) + if (archive != null) todoCases(site.baseUrl) else emptyList()
            val offers = if (mode.isProfile()) OfferSite() else null
            val workers = mutableMapOf<String, Result<EngineProcess>>()
            try {
                for (name in names) workers[name] = startWorker(name, site.baseUrl, offers?.origin)
                val rows = mutableListOf<JsonObject>()
                fun run(phase: String, round: Int, scenarios: List<ComparisonCase>) {
                    for ((index, case) in scenarios.withIndex()) {
                        for (name in rotated(names, round + index)) {
                            val result = workers.getValue(name).fold({ it.run(case) }, { error ->
                                failure("Worker startup failed: ${error.javaClass.simpleName}", "unavailable")
                            })
                            rows += buildJsonObject {
                                put("phase", phase)
                                put("round", round)
                                put("engine", name)
                                put("case", case.name)
                                put("deadlineMs", case.request.timeout.inWholeMilliseconds)
                                for ((key, value) in result) put(key, value)
                            }
                            println("$phase $round $name ${case.name} $result")
                        }
                    }
                }
                when (mode) {
                    "profile-loss" -> {
                        val loss = lossCases(checkNotNull(offers).origin)
                        repeat(rounds) { run("negative", it + 1, rotated(loss, it)) }
                    }
                    "measure", "profile" -> {
                        val pair = offers?.let { offerCases(it.origin) }.orEmpty()
                        run("first-render", 0, cases.take(1))
                        run("warmup", 0, cases + pair)
                        repeat(rounds) { run("measured", it + 1, cases + rotated(pair, it)) }
                    }
                    "blood" -> run("qualification", 1, cases)
                    else -> run("smoke", 1, cases)
                }
                val report = buildJsonObject {
                    put("schema", 1)
                    put("host", host)
                    putJsonObject("workerStartupMs") {
                        for ((name, worker) in workers) put(name, worker.getOrNull()?.startupMs)
                    }
                    put("rounds", rounds)
                    put("summary", summarize(rows))
                    put("raw", JsonArray(rows))
                }
                output.absoluteFile.parentFile.mkdirs()
                output.writeText(Json { prettyPrint = true }.encodeToString(JsonObject.serializer(), report) + "\n")
                val failures = rows.count { !it.passed() }
                check(failures == 0) { "$failures of ${rows.size} attempts failed. See $output" }
            } finally {
                try {
                    workers.values.forEach { it.getOrNull()?.close() }
                } finally {
                    offers?.close()
                }
            }
        }
    }
}

internal fun benchmarkEngines(mode: String, chromium: String?, blood: String?): List<String> {
    if (mode.isProfile()) return listOf("dom")
    if (mode == "blood") {
        require(!blood.isNullOrBlank()) { "Set SKRAPE_BLOOD for Blood qualification" }
        return listOf("blood")
    }
    require(mode != "measure" || !chromium.isNullOrBlank()) { "Set SKRAPE_CHROMIUM for a full comparison" }
    return buildList {
        add("dom")
        if (!chromium.isNullOrBlank()) add("chromium")
        if (!blood.isNullOrBlank()) add("blood")
    }
}

internal fun <T> rotated(values: List<T>, offset: Int): List<T> =
    List(values.size) { values[(it + offset) % values.size] }

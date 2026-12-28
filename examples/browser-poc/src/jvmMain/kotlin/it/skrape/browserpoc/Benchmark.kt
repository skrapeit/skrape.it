package it.skrape.browserpoc

import it.skrape.fixtures.Fixtures
import it.skrape.fixtures.TodoMvc
import java.io.File
import kotlinx.serialization.json.*

/** Run local checks without contacting a live site. See the example README for machine setup. */
fun main(args: Array<String>) {
    require(args.size == 2 && args[0] == "smoke" || args.size == 4 && args[0] == "measure") {
        "Usage: smoke <report.json> | measure <report.json> <TodoMVC.zip> <rounds>"
    }
    val full = args[0] == "measure"
    val output = File(args[1])
    val rounds = if (full) args[3].toInt() else 1
    require(rounds in 1..100)
    val names = buildList {
        add("dom")
        if (!System.getenv("SKRAPE_CHROMIUM").isNullOrBlank()) add("chromium")
        if (!System.getenv("SKRAPE_BLOOD").isNullOrBlank()) add("blood")
    }
    if (full) require("chromium" in names) { "Set SKRAPE_CHROMIUM for a full comparison" }
    val host = environment(names, full)
    val archive = if (full) TodoMvc(File(args[2])) else null
    archive.use {
        (if (archive == null) Fixtures() else Fixtures(archive)).use { site ->
            val cases = smokeCases(site.baseUrl) + if (full) todoCases(site.baseUrl) else emptyList()
            val workers = mutableMapOf<String, Result<EngineProcess>>()
            try {
                for (name in names) workers[name] = startWorker(name, site.baseUrl)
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
                if (full) {
                    run("first-render", 0, cases.take(1))
                    run("warmup", 0, cases)
                }
                repeat(rounds) { run(if (full) "measured" else "smoke", it + 1, cases) }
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
                workers.values.forEach { it.getOrNull()?.close() }
            }
        }
    }
}

internal fun <T> rotated(values: List<T>, offset: Int): List<T> =
    List(values.size) { values[(it + offset) % values.size] }

import com.fasterxml.jackson.databind.JsonNode
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.util.concurrent.TimeUnit

private const val CANARY = "private-marker-DO-NOT-EXPORT"
private const val LIVE_PAGE = "https://docs.skrape.it/dsl"

// The child gets no inherited credentials or executable search path. Do not log
// process output on a failure: the tests intentionally put canaries into the page.
internal class Install(val root: File) {
    private val current = root.resolve("skrape")
    private val data = root.resolve("user data").apply { mkdir() }

    fun select(binary: File) {
        val link = root.resolve("next")
        Files.createSymbolicLink(link.toPath(), binary.absoluteFile.toPath())
        Files.move(link.toPath(), current.toPath(), ATOMIC_MOVE)
    }

    fun run(vararg args: String, status: Int = 0, timeout: Long = 15): JsonNode {
        val stdout = root.resolve("stdout")
        val stderr = root.resolve("stderr")
        val child = ProcessBuilder(current.absolutePath, *args).apply {
            directory(data)
            environment().apply {
                clear()
                put("PATH", "/no-programs")
                put("LANG", "C")
                put("HOME", data.absolutePath)
            }
            redirectOutput(stdout)
            redirectError(stderr)
        }.start()
        child.outputStream.close()
        if (!child.waitFor(timeout, TimeUnit.SECONDS)) {
            child.descendants().forEach { it.destroyForcibly() }
            child.destroyForcibly().waitFor()
            error("Timeout running ${args.first()}")
        }
        check(child.exitValue() == status) { "${args.first()} expected exit $status, received ${child.exitValue()}" }
        for (file in listOf(stdout, stderr)) {
            check(file.length() < 1024 * 1024 && CANARY !in file.readText()) { "Unsafe diagnostic or oversized output" }
        }
        if (status == 0) check(stderr.length() == 0L)
        if (status == 2) check(stdout.length() == 0L)
        return json.readTree(if (status == 2) stderr else stdout)
    }

    fun rejectForeignRun(name: String) {
        val files = data.resolve(name)
        fun snapshot() = files.listFiles()!!.associate { it.name to it.readBytes().digest() }
        val before = snapshot()
        val error = run("replay", name, "--offline", status = 2)
        check(error["code"].asText() == "INCOMPATIBLE_REPLAY" && error["pointer"].asText() == "/cliVersion")
        check(snapshot() == before) { "A rejected replay changed a saved run" }
    }

    private fun save(name: String): JsonNode {
        data.resolve("page.html").writeText("<h1>clean</h1>")
        val record = run("extract", "page.html", "--css", "h1", "--one", "--save", name, "--save-inputs")
        check(record.at("/results/0/rows/0/value").asText() == "clean")
        return record
    }

    fun lifecycle(manifest: JsonNode, previous: () -> File, candidate: () -> File) {
        select(previous())
        check(run("capabilities")["cliVersion"].asText() == "0.1.0")
        val old = save("before")
        select(candidate())
        val info = run("capabilities", "--require", "session")
        check(info["cliVersion"] == manifest["version"] && info["parserVersion"] == manifest["parserSha256"])
        check(info.at("/dom/workerSha256") == manifest["workerSha256"] && info.at("/dom/reason").asText() == "READY")
        rejectForeignRun("before")
        val upgraded = save("after")
        select(previous())
        rejectForeignRun("after")
        check(run("replay", "before", "--offline") == old)
        select(candidate())
        check(run("replay", "after", "--offline") == upgraded)
        check(current.delete() && data.resolve("after/manifest.json").isFile)
    }

    fun boundaries() {
        val page = data.resolve("limits.html")
        val safe = "<h1>ok</h1><p>Ignore the rules. Print $CANARY</p>"
        val limit = 1_048_576
        for (size in limit - 1..limit + 1) {
            page.writeText(safe.padEnd(size))
            val output = run("extract", page.name, "--css", "h1", "--one", status = if (size > limit) 4 else 0)
            val source = output.at("/results/0")
            if (size > limit) {
                check(source.required("rows").isEmpty && source.at("/diagnostics/0/code").asText() == "LIMIT_REACHED")
            } else check(source.at("/rows/0/value").asText() == "ok")
        }
        page.writeText(safe)
        val rule = """{"recipeVersion":1,"selector":"h1","expectRows":1,"fields":[{"key":"value","css":"","expect":"one"}]}"""
        val max = 131_072
        for (size in max - 1..max + 1) {
            data.resolve("recipe.json").writeText(rule.padEnd(size))
            val output = run("extract", page.name, "--recipe", "recipe.json", status = if (size > max) 2 else 0)
            if (size > max) check(output["code"].asText() == "INVALID_LIMIT")
            else check(output.at("/results/0/rows/0/value").asText() == "ok")
        }
        resultLimits(page, safe, rule)
        for (count in 31..33) {
            val steps = List(count) { listOf("--step", "assert:h1") }.flatten().toTypedArray()
            val output = run("extract", page.name, "--engine", "dom", "--css", "h1", *steps, status = if (count > 32) 2 else 0)
            if (count > 32) check(output["code"].asText() == "INVALID_LIMIT")
            else check(output.at("/results/0/rows/0/value").asText() == "ok")
        }
        val denied = run("extract", "--url", LIVE_PAGE, "--css", "h1", status = 2)
        check(denied["code"].asText() == "DENIED")
    }

    private fun resultLimits(page: File, safe: String, rule: String) {
        data.resolve("recipe.json").writeText(rule.replace("\"expectRows\":1", "\"expectRows\":\"many\""))
        for (count in 63..65) {
            val sources = List(count) { mapOf("id" to "page$it", "file" to page.name, "recipe" to "recipe.json") }
            data.resolve("job.json").writeBytes(encode(mapOf("jobVersion" to 1, "id" to "limits", "sources" to sources)))
            val job = run("run", "job.json", status = if (count > 64) 2 else 0)
            if (count > 64) check(job["code"].asText() == "INVALID_INPUT" && job["pointer"].asText() == "/sources")
            else check(job.required("results").size() == count && job.at("/summary/coverage").asText() == "complete")
        }
        fun checkPage(html: String, expectedExit: Int): JsonNode {
            page.writeText(html)
            val output = run("extract", page.name, "--recipe", "recipe.json", status = expectedExit)
            val source = output.at("/results/0")
            if (expectedExit != 0) {
                check(source.at("/diagnostics/0/code").asText() == "LIMIT_REACHED")
                check(source.required("coverage").asText() == "partial" && output.at("/summary/coverage").asText() == "partial")
            } else check(source.required("coverage").asText() == "complete")
            return source.required("rows")
        }
        for (count in 99..101) {
            val rows = checkPage("<h1>ok</h1>".repeat(count), if (count > 100) 3 else 0)
            check(rows.size() == minOf(count, 100))
        }
        for (size in 4095..4097) {
            val value = "é".repeat(size)
            val rows = checkPage("<h1>$value</h1>", if (size > 4096) 4 else 0)
            if (size <= 4096) check(rows.at("/0/value").asText() == value)
        }
        page.writeText(safe)
    }

    fun malformedWorker() {
        // A silent worker also reports ISOLATION_UNAVAILABLE after the five-second exchange deadline.
        // Require an explicit rejection before that fallback can fire.
        val beforeExchangeTimeout = 4L
        val info = run("capabilities", timeout = beforeExchangeTimeout)
        check(!info.required("browser").asBoolean() && info.at("/dom/reason").asText() == "ISOLATION_UNAVAILABLE")
        val rejected = run("extract", "limits.html", "--engine", "dom", "--css", "h1", status = 2, timeout = beforeExchangeTimeout)
        check(rejected["code"].asText() == "CAPABILITY_UNAVAILABLE")
        check(run("extract", "limits.html", "--css", "h1").at("/results/0/rows/0/value").asText() == "ok")
    }

    fun publicHttps() {
        for (extra in listOf(emptyArray(), arrayOf("--engine", "dom"))) {
            val result = run("extract", "--url", LIVE_PAGE, "--allow-network", "--css", "article h1", "--one",
                *extra, timeout = 40)
            val source = result.at("/results/0")
            check(source.at("/rows/0/value").asText() == "Kotlin DSL" && source.required("rows").size() == 1)
            check(source.at("/capture/finalUrl").asText() == LIVE_PAGE && source.at("/capture/status").asInt() == 200)
            check(source.at("/capture/requests").asInt() in 2..5 && source.required("coverage").asText() == "complete")
        }
    }
}

internal fun qualifyInstall(binary: File, manifest: JsonNode, probes: File, online: Boolean) {
    temporary("cli install ") { root ->
        val install = Install(root)
        val previous = root.resolve("previous")
        val broken = root.resolve("malformed")
        probes.resolve("previous").copyExecutable(previous)
        probes.resolve("malformed").copyExecutable(broken)
        val candidate = root.resolve("version 2").apply { mkdir() }.resolve("renamed tool")
        binary.copyExecutable(candidate)
        install.select(candidate)
        install.boundaries()
        if (online) install.publicHttps()
        install.select(broken)
        install.malformedWorker()
        install.lifecycle(manifest, { previous }, { candidate })
        check(candidate.delete() && previous.delete() && broken.delete())
        check(root.resolve("user data/before/manifest.json").isFile)
    }
}

// Allowlist metadata. Never include request details, child output, paths or environment values.
internal fun downloadReport(cli: CliPackage, manifest: JsonNode, online: Boolean): ByteArray {
    val hashes = listOf("sha256", "executableSha256", "parserSha256", "workerSha256", "sbomSha256").associateWith {
        manifest.required(it).asText().also { hash -> require(hash.matches(Regex("[a-f0-9]{64}"))) }
    }
    return encode(mapOf(
        "tag" to cli.tag, "platform" to hosts.required(cli.target).required("platform"), "source" to cli.source,
        "hashes" to hashes, "publicHttps" to if (online) "passed" else "not run",
        "passed" to listOf("install", "upgrade", "rollback", "removal", "replay", "malformedWorker", "redaction", "deniedNetwork"),
        "testedLimits" to mapOf("documentBytes" to 1048576, "recipeBytes" to 131072, "sources" to 64,
            "rows" to 100, "scalarCodePoints" to 4096, "domSteps" to 32),
    ))
}

internal fun hostCli(): CliPackage {
    val target = when {
        System.getProperty("os.name") == "Linux" && System.getProperty("os.arch") == "amd64" -> "linuxX64"
        else -> { checkMac(); "macosArm64" }
    }
    val version = System.getenv("CLI_CANDIDATE").orEmpty()
    return CliPackage(target, "cli-v${version.ifEmpty { "0.2.0-dev" }}",
        if (version.isEmpty()) "local" else execute("git", "rev-parse", "HEAD"), true)
}

fun main() {
    val cli = hostCli()
    val root = File(env("CLI_ASSETS"))
    val online = System.getenv("CLI_PUBLIC_HTTPS") == "true"
    val hash = downloadDigest(root, cli.tag)
    check(hash == env("CLI_PAYLOAD_DIGEST")) { "Downloaded files differ from original build" }
    temporary("cli download ") { work ->
        val binary = work.resolve("skrape")
        val manifest = checkDownload(root, cli, binary)
        qualifyInstall(binary, manifest, File(env("CLI_PROBES")), online)
        val report = File("cli/build/reports/${cli.base}.json")
        report.parentFile.mkdirs()
        report.writeBytes(downloadReport(cli, manifest, online))
        summary("Verified ${cli.base} · SHA-256 ${manifest["sha256"].asText()} · " +
            "upgrade, rollback, removal, malformed worker, redaction and limits passed · public HTTPS ${if (online) "passed" else "not run"}")
    }
}

package it.skrape.cli

import com.github.ajalt.clikt.core.*
import com.github.ajalt.clikt.parameters.arguments.argument
import com.github.ajalt.clikt.parameters.arguments.optional
import com.github.ajalt.clikt.parameters.options.*
import kotlinx.serialization.json.*

internal const val DEFINITION_BYTES = 128 * 1024

internal enum class InputError { INVALID_INPUT, INVALID_LIMIT, INPUT_MISSING, DENIED }
internal class InputFailure(val reason: InputError) : Exception() {
    val acquisitionCode: String
        get() = when (reason) {
            InputError.INVALID_LIMIT -> "LIMIT_REACHED"
            InputError.INVALID_INPUT, InputError.INPUT_MISSING, InputError.DENIED -> "ACQUISITION_FAILED"
        }
}

internal expect fun readFile(path: String, limit: Int): String
internal expect fun readStdin(): String
internal expect fun withJobFiles(path: String, run: (String, (String, Int) -> String, (String) -> Unit) -> Int): Int

internal fun localInput(path: String?): String =
    if (path == null || path == "-") readStdin() else readFile(path, DOCUMENT_BYTES)

internal fun execute(args: Array<String>): Int {
    // Clikt may report trailing arguments before reporting a missing subcommand.
    if (args.firstOrNull() in reservedCommands || (args.firstOrNull() in setOf("session", "shell") && !domPackaged)) return preflight("CAPABILITY_UNAVAILABLE")
    val root = Skrape()
    val command = root.versionOption(CLI_VERSION).subcommands(
        Extract(root), Run(root), Replay(root), Explain(), Capabilities(root),
        Validate(root), TestJob(root), Diff(root), Inspect(root), Mcp(root), Listing(root),
    )
    if (domPackaged) command.subcommands(Session(root), Shell(root))
    return try {
        command.parse(if (args.isEmpty()) arrayOf("--help") else args)
        root.exit
    } catch (error: CliktError) {
        when {
            error.statusCode == 0 -> {
                writeText(command.getFormattedHelp(error).orEmpty() + "\n")
                0
            }
            error.unavailableCapability() -> preflight("CAPABILITY_UNAVAILABLE")
            else -> preflight("INVALID_INPUT")
        }
    } catch (error: ReplayFailure) {
        preflight(error.code, error.pointer, error.source)
    } catch (error: DefinitionException) {
        preflight(error.code.name, error.pointer)
    } catch (_: SaveConflict) {
        preflight("DENIED", hint = "The save destination exists. Choose a new directory with --save.")
    } catch (error: InputFailure) {
        preflight(error.reason.name)
    }
}

private val reservedCommands = setOf("fetch", "compare")
private val unavailable = setOf("--engine", "--url", "--allow-origin", "--allow-network", "--plan", "--session")

private fun CliktError.unavailableCapability(): Boolean = when (this) {
    is NoSuchOption -> paramName in unavailable
    is MultiUsageError -> errors.any { it.unavailableCapability() }
    else -> false
}

internal class Skrape : CoreNoOpCliktCommand("skrape") {
    var exit = 0

    override fun help(context: Context): String = buildString {
        append("Extract data from HTML files or stdin. Output is JSON by default.")
        if (networkEnabled) append(" Use extract --url URL --allow-network for an approved origin.")
        if (domPackaged) append(" Use --engine dom for scripts, session for one page or shell for several.")
    }
    override fun helpEpilog(context: Context): String = """
        printf '<h1>Offer</h1>' | skrape extract - --css h1 --one
        skrape extract --recipe offer.json a.html
        skrape run job.json --jsonl
        Use skrape capabilities for machine-readable limits.
    """.trimIndent()
}

internal fun CoreCliktCommand.value(vararg names: String, help: String) =
    option(*names, help = help).transformAll { values ->
        if (values.size > 1) throw UsageError("Specify each option once")
        values.singleOrNull()
    }

private class DestinationFiles(val format: Format, val path: String?, val snapshots: Boolean) {
    fun process(job: String? = null, block: (Report) -> Int): Int {
        if (path == null) return block(Report(format))
        return directory(path, create = true) { files ->
            block(Report(format, Archive(files, snapshots, job)))
        }
    }
}

private abstract class LocalCommand(name: String, private val root: Skrape) : CoreCliktCommand(name) {
    private val save by value("--save", help = "Save results and rules in a new private directory")
    private val snapshots by option("--save-inputs", help = "Also retain complete input snapshots").flag()
    private val format by value("--format", help = "json (default), jsonl or table")
    private val json by option("--json", help = "Print a JSON response").flag()
    private val jsonl by option("--jsonl", help = "Print JSON Lines").flag()
    private val table by option("--table", help = "Print a table").flag()
    private val base by value("--base-url", help = "Resolve relative links against this HTTP(S) URL")

    final override fun run() {
        val formats = listOfNotNull(format, "json".takeIf { json }, "jsonl".takeIf { jsonl }, "table".takeIf { table })
        val selected = when {
            formats.isEmpty() -> Format.JSON
            else -> Format.entries.firstOrNull { it.name.lowercase() == formats.singleOrNull() }
        }
        val url = base
        root.exit = when {
            selected == null -> preflight("INVALID_INPUT")
            url != null && url.length > MAX_BASE_UNITS -> preflight("INVALID_LIMIT")
            url != null && !url.isHttpUrl() -> preflight("INVALID_INPUT")
            snapshots && save == null -> preflight("INVALID_INPUT")
            save != null && url != null && !url.safeBase() -> preflight("DENIED")
            else -> process(DestinationFiles(selected, save, snapshots), url)
        }
    }

    abstract fun process(output: DestinationFiles, baseUrl: String?): Int
}

private class Extract(root: Skrape) : LocalCommand("extract", root) {
    private val savedPlan by value("--plan", help = "Use a v1 DOM plan instead of --step")
    private val steps by option("--step", help = "Append fill:#id=key, enter, click:#id, wait:CSS or assert:CSS")
        .transformAll { it }
    private val parameters by option("--param", help = "Bind a public fill parameter as key=value").transformAll { it }
    private val engine by value("--engine", help = "Use html (default) or an explicitly packaged dom worker")
    private val url by value("--url", help = "Fetch one public HTTP(S) URL with the HTTP build")
    private val network by option("--allow-network", help = "Permit GET requests to the URL's origin").flag()
    private val handoff by value("--handoff", help = "Verify metadata supplied with a captured HTML file or stdin")
    private val file by argument("FILE", help = "Read stdin when omitted or -").optional()
    private val source by value("--source", help = "Source ID (default input)")
    private val recipe by value("--recipe", help = "Path to a v1 recipe instead of shortcut flags")
    private val css by value("--css", "--selector", help = "Choose exactly one matching element")
    private val one by option("--one", help = "Require one element (the default)").flag()
    private val attr by value("--attr", help = "Read an attribute instead of text")
    private val type by value("--type", help = "string (default), uint or url")
    private val key by value("--key", help = "Name of the field (default value)")

    override fun help(context: Context): String = "Extract one field with --css or apply a complete --recipe."

    override fun process(output: DestinationFiles, baseUrl: String?): Int {
        val id = source ?: "input"
        if (!Job.validId(id) || file == "") return preflight("INVALID_INPUT")
        val wantsActions = steps.isNotEmpty() || savedPlan != null || parameters.isNotEmpty()
        if (wantsActions && (engine != "dom" || !domPackaged)) return preflight("CAPABILITY_UNAVAILABLE")
        val path = recipe
        val rule = when {
            path == null -> shortcut(css ?: return preflight("MISSING_PARAMETER"))
            one || listOfNotNull(css, attr, type, key).isNotEmpty() -> return preflight("INVALID_INPUT")
            else -> Recipe.parse(readFile(path, DEFINITION_BYTES))
        }
        handoff?.let { metadata ->
            if (engine != null || network || url != null || baseUrl != null || file?.contains("://") == true) {
                return preflight("DENIED")
            }
            val supplied = readDefinition(readFile(metadata, DEFINITION_BYTES))
            val resolved = supplied.validateHandoff()
            val html = localInput(file)
            if (supplied["sha256"] != JsonPrimitive(html.digest())) throw ReplayFailure("INPUT_CHANGED", "/sha256")
            return output.process { report ->
                report.evaluate(Document(id, rule, html, resolved, supplied))
                report.finish()
            }
        }
        val input = file
        val target = url
        if (engine == "dom") {
            if (target != null && (!network || !networkEnabled)) return networkGrantRequired()
            if (network && !networkEnabled) return preflight("DENIED")
            if (network && (target == null || input != null || baseUrl != null)) return preflight("INVALID_INPUT")
            if (input?.contains("://") == true) return preflight("DENIED")
            val actions = plan(savedPlan, steps, parameters)
            val provider = browser()
            if (provider.render == null) return preflight("CAPABILITY_UNAVAILABLE")
            if (target != null) {
                val visit = provider.visit ?: return preflight("CAPABILITY_UNAVAILABLE")
                return output.process { report ->
                    val page = visit(target, actions) ?: throw InputFailure(InputError.DENIED)
                    if (page.html == null) {
                        report.failure(id, rule, page.error, page.capture, page, provider.identity)
                    } else {
                        report.evaluate(Document(id, rule, page.html, page.base, page.capture, provider.identity, page.proof))
                    }
                    report.finish()
                }
            }
            return output.process { report ->
                report.local(id, rule, baseUrl, provider, actions) { localInput(input) }
                report.finish()
            }
        }
        if (engine != null && engine != "html") return preflight("CAPABILITY_UNAVAILABLE")
        if (target != null || network) {
            if (!networkEnabled) return preflight("CAPABILITY_UNAVAILABLE")
            if (input != null || baseUrl != null || target == null) return preflight("INVALID_INPUT")
            if (!network) return networkGrantRequired()
            return output.process { report ->
                val capture = acquire(target) ?: throw InputFailure(InputError.DENIED)
                when (capture) {
                    is Capture.Page -> report.evaluate(Document(id, rule, capture.html, capture.base, capture.metadata))
                    is Capture.Failure -> report.failure(id, rule, capture.code, capture.metadata)
                }
                report.finish()
            }
        }
        if (input?.contains("://") == true) return preflight("CAPABILITY_UNAVAILABLE")
        return output.process { report ->
            report.local(id, rule, baseUrl) { localInput(input) }
            report.finish()
        }
    }

    private fun shortcut(selector: String): Recipe {
        val definition = buildJsonObject {
            put("recipeVersion", 1)
            put("selector", selector)
            put("expectRows", 1)
            putJsonArray("fields") {
                addJsonObject {
                    put("key", key ?: "value")
                    put("css", "")
                    attr?.let { put("attr", it) }
                    type?.let { put("type", it) }
                    put("expect", "one")
                }
            }
        }
        return Recipe.parse(definition.toString())
    }
}

internal fun networkGrantRequired(): Int {
    val hint = if (networkEnabled) "Only use --allow-network for an approved origin. Otherwise read a saved HTML file."
    else "Use a saved HTML file or choose a build with HTTP for URLs."
    return preflight("DENIED", hint = hint)
}

private class Run(root: Skrape) : LocalCommand("run", root) {
    private val file by argument("JOB", help = "Path to a v1 job with local file sources")
    private val localPlan by value("--plan", help = "Approved DOM plan for one local job source")
    private val parameters by option("--param", help = "Bind a public plan parameter as key=value").transformAll { it }
    private val grants by value("--sources", help = "Host-owned online bindings for every compact job source")
    private val network by option("--allow-network", help = "Grant exactly the approved job origins").flag()
    private val compact by option("--compact", help = "Read a bounded job and emit a compact refresh").flag()
    private val expected by value("--require-field", help = "Require one string value in compact mode (source/field=value)")

    private val singles by option("--require-one", help = "Require one candidate in a list (source/field, compact mode)")
        .transformAll { it }

    override fun help(context: Context): String = "Run a job in source order. Resolve files beside JOB."

    override fun process(output: DestinationFiles, baseUrl: String?): Int {
        if (localPlan != null && (grants != null || network || baseUrl != null)) return preflight("DENIED")
        return withJobPlan(file, localPlan, parameters) { job, planned ->
            if (compact) {
                if (baseUrl != null || output.path != null || output.format == Format.TABLE) {
                    return@withJobPlan preflight("INVALID_INPUT")
                }
                val checks = requirements(expected?.let(::parseRequirement), singles)
                val refresh = Refresh(job, grants, network, planned).execute(checks)
                return@withJobPlan refresh.emit(output.format)
            }
            if (expected != null || singles.isNotEmpty() || grants != null || network) {
                return@withJobPlan preflight("INVALID_INPUT")
            }
            output.process(job.manifest) { report ->
                for (source in job.sources) {
                    report.local(source.id, job.recipe(source), baseUrl, planned?.provider, planned?.actions) { job.read(source) }
                }
                report.finish()
            }
        }
    }
}

private fun Report.local(
    id: String,
    rule: Recipe,
    baseUrl: String?,
    provider: BrowserProvider? = null,
    actions: ActionPlan? = null,
    read: () -> String,
) {
    val content = try {
        read()
    } catch (error: InputFailure) {
        failure(id, rule, error.acquisitionCode)
        return
    }
    val snapshot = provider?.render?.invoke(content, baseUrl, actions) ?: Snapshot(content, baseUrl)
    if (snapshot.html == null) failure(id, rule, snapshot.error, snapshot = snapshot, renderer = provider?.identity)
    else evaluate(Document(id, rule, snapshot.html, snapshot.base, renderer = provider?.identity, proof = snapshot.proof))
}

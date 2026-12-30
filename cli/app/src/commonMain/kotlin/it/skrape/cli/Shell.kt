package it.skrape.cli

import com.github.ajalt.clikt.core.*
import com.github.ajalt.clikt.parameters.options.*
import kotlinx.serialization.json.*

internal const val MAX_SESSIONS = 4

internal class ShellOptions(
    val pages: Map<String, () -> SessionOptions>,
    val mode: ChannelMode,
    val network: Boolean,
    val budget: SessionBudget,
)

internal class Shell(private val root: Skrape) : CoreCliktCommand("shell") {
    private val files by option("--page", help = "Bind a name to a local page as NAME=FILE").transformAll { it }
    private val urls by option("--url", help = "Bind a name to a reviewed address as NAME=URL").transformAll { it }
    private val network by option("--allow-network", help = "Grant the listed starting origins").flag()
    private val actions by value("--plan", help = "Action plan for these pages")
    private val recipe by value("--recipe", help = "Single-row recipe for these pages")
    private val parameters by option("--param", help = "Public fill parameter as key=value").transformAll { it }
    private val seconds by value("--seconds", help = "Maximum owner lifetime in seconds (1..1800)")
    private val idle by value("--idle-seconds", help = "Idle time per page in seconds (1..300)")
    private val jsonl by option("--jsonl", help = "Require explicit handles and revisions in JSON Lines").flag()
    private val mcp by option("--mcp", help = "Expose the approved names over MCP stdio").flag()

    override fun help(context: Context) =
        "Open up to four independent pages. Try open NAME, sessions, use NAME, @NAME status, close or quit."

    override fun run() {
        val mode = when {
            mcp && jsonl -> invalid()
            mcp -> ChannelMode.MCP
            jsonl -> ChannelMode.JSONL
            else -> ChannelMode.PROMPT
        }
        if (files.size + urls.size !in 1..MAX_SESSIONS) throw InputFailure(InputError.INVALID_LIMIT)
        if (network != urls.isNotEmpty() || network && !networkEnabled) throw InputFailure(InputError.DENIED)
        val lifetime = seconds.budget(SESSION_SECONDS)
        val idleLimit = idle.budget(IDLE_SECONDS)
        val budget = SessionBudget(lifetime, IDLE_SECONDS)
        val plan = plan(actions ?: invalid(), emptyList(), parameters) ?: invalid()
        val rule = Recipe.parse(readFile(recipe ?: invalid(), DEFINITION_BYTES))
        if (!rule.expectsSingleRow) invalid()
        val pages = mutableMapOf<String, () -> SessionOptions>()
        fun approve(binding: String, online: Boolean) {
            val name = binding.substringBefore('=')
            val path = binding.substringAfter('=', "")
            if (!Job.validId(name) || name in pages || path.isBlank() || path == "-") invalid()
            if (!online && "://" in path) invalid()
            val url = if (online) jobTarget(path) ?: throw InputFailure(InputError.DENIED) else null
            val html = if (online) null else readFile(path, DOCUMENT_BYTES)
            pages[name] = {
                SessionOptions(html, url, plan, rule, ChannelMode.JSONL, SessionBudget(lifetime, idleLimit), null)
            }
        }
        files.forEach { approve(it, false) }
        urls.forEach { approve(it, true) }
        val run = browser().shell ?: throw ReplayFailure("CAPABILITY_UNAVAILABLE")
        root.exit = run(ShellOptions(pages, mode, network, budget))
    }

    private fun invalid(): Nothing = throw InputFailure(InputError.INVALID_INPUT)
}

/** The prompt is the only client with an implicit selection. Agents always supply a revision. */
internal class ShellPrompt {
    var selected: String? = null
        private set

    fun command(line: String, handles: Map<String, JsonObject>): JsonObject {
        if (line == "quit") return JsonObject(emptyMap())
        val op = line.substringBefore(' ')
        val name = line.substringAfter(' ', "")
        if (op == "open" || op == "use") return buildJsonObject {
            put("op", op)
            put("name", name)
        }
        if (line == "sessions") return buildJsonObject { put("op", "sessions") }
        val target = when {
            op.startsWith('@') -> op.drop(1)
            op == "close" && name.isNotEmpty() -> name
            else -> selected
        }
        return buildJsonObject {
            val handle = handles[target]
            handle?.get("session")?.let { put("session", it) }
            handle?.get("revision")?.let { put("ifRevision", it) }
            promptOperation(when {
                op.startsWith('@') -> name
                op == "close" -> "close"
                else -> line
            })
        }
    }

    fun select(name: String?) {
        selected = name
    }
}

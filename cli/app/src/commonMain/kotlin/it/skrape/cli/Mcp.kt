package it.skrape.cli

import com.github.ajalt.clikt.core.*
import com.github.ajalt.clikt.parameters.options.*
import kotlinx.serialization.json.*

internal const val MCP_VERSION = "2025-11-25"
internal const val MCP_DOCUMENTS = 8
internal const val MCP_RESULT_BYTES = 16384

internal expect fun readFrames(consume: (String?) -> Unit)

internal class Mcp(private val root: Skrape) : CoreCliktCommand("mcp") {
    private val grants by value("--sources", help = "Host-owned online bindings for every --job source")
    private val network by option("--allow-network", help = "Grant exactly the approved job origins").flag()
    private val localPlan by value("--plan", help = "Reviewed DOM plan for one local job source")
    private val parameters by option("--param", help = "Bind a public plan parameter as key=value").transformAll { it }
    private val approvedJob by value("--job", help = "Approve one v1 job and its named local files")
    private val bindings by option("--document", help = "Bind HANDLE=FILE at startup (repeat up to eight times)")
        .transformAll { it }

    override fun help(context: Context) = "Serve MCP tools over stdio for one client. Offline unless the host grants job origins."

    override fun run() {
        if (localPlan != null || parameters.isNotEmpty()) {
            if (approvedJob == null || grants != null || network) throw InputFailure(InputError.DENIED)
        }
        approvedJob?.let { file ->
            if (bindings.isNotEmpty()) throw InputFailure(InputError.INVALID_INPUT)
            root.exit = withJobPlan(file, localPlan, parameters) { job, planned ->
                serve(McpTools(emptyMap(), Refresh(job, grants, network, planned)))
                0
            }
            return
        }
        if (grants != null || network) throw InputFailure(InputError.DENIED)
        if (bindings.size !in 1..MCP_DOCUMENTS) throw InputFailure(InputError.INVALID_LIMIT)
        val paths = mutableMapOf<String, String>()
        for (binding in bindings) {
            val handle = binding.substringBefore('=')
            val path = binding.substringAfter('=', "")
            if (!Job.validId(handle) || handle in paths || path.isBlank() || "://" in path || path == "-") {
                throw InputFailure(InputError.INVALID_INPUT)
            }
            paths[handle] = path
        }
        serve(McpTools(paths.mapValues { readFile(it.value, DOCUMENT_BYTES) }))
    }

    private fun serve(tools: McpTools) {
        val server = Connection()
        readFrames { line ->
            server.receive(line, tools::list) { _, name, args -> tools.call(name, args) }?.let { writeText("$it\n") }
        }
    }
}

internal fun JsonObject.text(name: String): String? = (get(name) as? JsonPrimitive)?.takeIf { it.isString }?.content

private enum class Phase { NEW, INITIALIZING, READY }

internal class Connection {
    private var phase = Phase.NEW

    fun receive(
        line: String?,
        list: () -> JsonObject,
        call: (JsonPrimitive, String, JsonObject) -> JsonObject?,
    ): JsonObject? {
        val message = try {
            line?.let(::readEnvelope)
        } catch (_: DefinitionException) {
            null
        } ?: return error(JsonNull, -32700, "Invalid JSON frame")
        val method = message.text("method")
        val id = message["id"]
        if (message.text("jsonrpc") != "2.0" || method == null || "result" in message || "error" in message) {
            return error(JsonNull, -32600, "Invalid request")
        }
        val params = message["params"] ?: JsonObject(emptyMap())
        if (id == null) {
            if (method == "notifications/initialized" && phase == Phase.INITIALIZING && params is JsonObject) {
                phase = Phase.READY
            }
            return null
        }
        if (id !is JsonPrimitive || (if (id.isString) id.content.length > 256 else id.longOrNull == null)) {
            return error(JsonNull, -32600, "Invalid request id")
        }
        if (params !is JsonObject) return error(id, -32602, "Expected an object")
        val result = when {
            method == "initialize" && phase == Phase.NEW -> {
                val client = params["clientInfo"] as? JsonObject
                if (params.text("protocolVersion").isNullOrEmpty() || params["capabilities"] !is JsonObject ||
                    client?.text("name") == null || client.text("version") == null) {
                    return error(id, -32602, "Invalid client parameters")
                }
                phase = Phase.INITIALIZING
                buildJsonObject {
                    put("protocolVersion", MCP_VERSION)
                    putJsonObject("capabilities") { putJsonObject("tools") {} }
                    putJsonObject("serverInfo") {
                        put("name", "skrape")
                        put("version", CLI_VERSION)
                    }
                }
            }
            method == "ping" -> JsonObject(emptyMap())
            phase != Phase.READY -> return error(id, -32002, "Initialize first")
            method == "tools/list" -> {
                if ("cursor" in params) return error(id, -32602, "Unknown cursor")
                list()
            }
            method == "tools/call" -> {
                val name = params.text("name") ?: return error(id, -32602, "Specify a tool")
                val arguments = params["arguments"] ?: JsonObject(emptyMap())
                if (arguments !is JsonObject || "task" in params) return error(id, -32602, "Invalid tool call")
                call(id, name, arguments) ?: return error(id, -32602, "Unknown tool")
            }
            else -> return error(id, -32601, "Method not found")
        }
        return response(id, result)
    }

    fun response(id: JsonPrimitive, result: JsonObject) = buildJsonObject {
        put("jsonrpc", "2.0")
        put("id", id)
        put("result", result)
    }

    private fun error(id: JsonElement, code: Int, message: String): JsonObject = buildJsonObject {
        put("jsonrpc", "2.0")
        put("id", id)
        putJsonObject("error") {
            put("code", code)
            put("message", message)
        }
    }
}

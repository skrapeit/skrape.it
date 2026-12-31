package it.skrape.cli

import kotlinx.serialization.json.JsonObject

internal expect val domPackaged: Boolean
internal expect fun browser(): BrowserProvider

internal class BrowserProvider(
    val reason: String,
    val layout: String? = null,
    val identity: String? = null,
    val render: ((String, String?, ActionPlan?) -> Snapshot)? = null,
    val visit: ((String, ActionPlan?) -> Snapshot?)? = null,
    val session: ((SessionOptions) -> Int)? = null,
    val shell: ((ShellOptions) -> Int)? = null,
)

internal data class Snapshot(
    val html: String? = null,
    val base: String? = null,
    val error: String = "ACQUISITION_FAILED",
    val step: Int? = null,
    val matched: Int? = null,
    val proof: ActionProof? = null,
    val capture: JsonObject? = null,
)

internal class Interrupted(val signal: Int) : Exception()

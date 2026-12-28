package it.skrape.cli

internal expect val domPackaged: Boolean
internal expect fun browser(): OfflineBrowser

internal class OfflineBrowser(
    val reason: String,
    val layout: String? = null,
    val identity: String? = null,
    val render: ((String, String?, ActionPlan?) -> Snapshot)? = null,
)

internal data class Snapshot(
    val html: String? = null,
    val base: String? = null,
    val error: String = "ACQUISITION_FAILED",
    val step: Int? = null,
    val matched: Int? = null,
    val proof: ActionProof? = null,
)

internal class Interrupted(val signal: Int) : Exception()

package it.skrape.cli

internal expect val domPackaged: Boolean
internal expect fun browser(): OfflineBrowser

internal class OfflineBrowser(
    val reason: String,
    val layout: String? = null,
    val identity: String? = null,
    val render: ((String, String?) -> Snapshot)? = null,
)

internal class Snapshot(val html: String? = null, val base: String? = null, val error: String = "ACQUISITION_FAILED")

internal class Interrupted(val signal: Int) : Exception()

package it.skrape.cli

import kotlinx.serialization.json.*
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

internal expect fun jobTarget(raw: String): String?

private fun invalidGrant(): Nothing = throw InputFailure(InputError.INVALID_INPUT)

private class ApprovedPage(val url: String, val actions: ActionPlan?)

/** The launching host owns this data. No argument of run_job can supply any part of the grant. */
internal class RefreshGrant private constructor(
    private val pages: Map<String, ApprovedPage>,
    private val provider: BrowserProvider?,
    private var remaining: Int,
    val maxAge: Duration,
) {
    fun reserve() {
        if (remaining <= 0) throw ReplayFailure("LIMIT_REACHED")
        remaining--
    }

    fun read(id: String): Snapshot {
        val page = pages.getValue(id)
        if (page.actions != null) {
            return checkNotNull(provider?.visit).invoke(page.url, page.actions) ?: Snapshot()
        }
        return when (val input = acquire(page.url)) {
            is Capture.Page -> Snapshot(input.html, input.base, capture = input.metadata)
            is Capture.Failure -> Snapshot(error = input.code, capture = input.metadata)
            null -> Snapshot()
        }
    }

    companion object {
        fun load(job: PreparedJob, file: String?, network: Boolean): RefreshGrant? {
            if (!network && file == null) return null
            if (!network || !networkEnabled || file == null) throw InputFailure(InputError.DENIED)
            val root = readEnvelope(readFile(file, DEFINITION_BYTES))
            if (root.keys != setOf("grantVersion", "job", "maxCalls", "maxAgeSeconds", "sources")) invalidGrant()
            if (root["grantVersion"].countAt("/grantVersion") != 1L) throw ReplayFailure("UNSUPPORTED_VERSION")
            if (root.text("job") != job.id) throw InputFailure(InputError.DENIED)
            val calls = root.limit("maxCalls", 8)
            val seconds = root.limit("maxAgeSeconds", 300)
            val sources = root["sources"] as? JsonObject ?: invalidGrant()
            if (sources.keys != job.sources.map { it.id }.toSet()) invalidGrant()
            val pages = sources.mapValues { (_, spec) -> approve(spec as? JsonObject ?: invalidGrant()) }
            if (pages.values.map { it.url }.toSet().size != pages.size) throw ReplayFailure("DUPLICATE_ID", "/sources")
            val provider = if (pages.values.any { it.actions != null }) {
                browser().takeIf { it.visit != null } ?: throw ReplayFailure("CAPABILITY_UNAVAILABLE")
            } else null
            return RefreshGrant(pages, provider, calls, seconds.seconds)
        }

        private fun JsonObject.limit(name: String, maximum: Int): Int =
            get(name).countAt("/$name").takeIf { it in 1L..maximum.toLong() }?.toInt()
                ?: throw InputFailure(InputError.INVALID_LIMIT)

        private fun approve(spec: JsonObject): ApprovedPage {
            val url = jobTarget(spec.text("url") ?: invalidGrant()) ?: throw InputFailure(InputError.DENIED)
            if (spec.keys == setOf("url")) return ApprovedPage(url, null)
            if (spec.keys != setOf("url", "plan", "parameters")) invalidGrant()
            val steps = parseSteps(spec["plan"] as? JsonObject ?: invalidGrant())
            val bindings = spec["parameters"] as? JsonObject ?: invalidGrant()
            if (bindings.keys != steps.mapNotNull { it.parameter }.toSet()) invalidGrant()
            val values = bindings.keys.associateWith { key ->
                bindings.text(key)?.takeIf { it.length <= 256 } ?: invalidGrant()
            }
            return ApprovedPage(url, ActionPlan(steps, values))
        }
    }
}

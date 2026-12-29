package it.skrape.cli

import kotlinx.serialization.json.*
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

internal expect fun jobTarget(raw: String): String?

internal const val GRANT_VERSION = 1
internal const val MAX_GRANT_CALLS = 8
internal const val MAX_AGE_SECONDS = 300

private fun invalidGrant(pointer: String = ""): Nothing = throw ReplayFailure("INVALID_INPUT", pointer)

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
            if (root["grantVersion"].countAt("/grantVersion") != GRANT_VERSION.toLong()) throw ReplayFailure("UNSUPPORTED_VERSION", "/grantVersion")
            if (root.text("job") != job.id) throw ReplayFailure("DENIED", "/job")
            val calls = root.limit("maxCalls", MAX_GRANT_CALLS)
            val seconds = root.limit("maxAgeSeconds", MAX_AGE_SECONDS)
            val sources = root["sources"] as? JsonObject ?: invalidGrant("/sources")
            if (sources.keys != job.sources.map { it.id }.toSet()) invalidGrant("/sources")
            val pages = sources.mapValues { (id, spec) ->
                try {
                    approve(spec as? JsonObject ?: invalidGrant())
                } catch (error: ReplayFailure) {
                    throw ReplayFailure(error.code, "/sources/$id${error.pointer}", id)
                }
            }
            if (pages.values.map { it.url }.toSet().size != pages.size) throw ReplayFailure("DUPLICATE_ID", "/sources")
            val provider = if (pages.values.any { it.actions != null }) {
                browser().takeIf { it.visit != null } ?: throw ReplayFailure("CAPABILITY_UNAVAILABLE")
            } else null
            return RefreshGrant(pages, provider, calls, seconds.seconds)
        }

        private fun JsonObject.limit(name: String, maximum: Int): Int =
            get(name).countAt("/$name").takeIf { it in 1L..maximum.toLong() }?.toInt()
                ?: throw ReplayFailure("INVALID_LIMIT", "/$name")

        private fun approve(spec: JsonObject): ApprovedPage {
            val url = jobTarget(spec.text("url") ?: invalidGrant("/url")) ?: throw ReplayFailure("DENIED", "/url")
            if (spec.keys == setOf("url")) return ApprovedPage(url, null)
            if (spec.keys != setOf("url", "plan", "parameters")) invalidGrant()
            val steps = try {
                parseSteps(spec["plan"] as? JsonObject ?: invalidGrant())
            } catch (error: DefinitionException) {
                throw ReplayFailure(error.code.name, "/plan${error.pointer}")
            } catch (error: ReplayFailure) {
                throw ReplayFailure(error.code, "/plan${error.pointer}")
            }
            val bindings = spec["parameters"] as? JsonObject ?: invalidGrant("/parameters")
            if (bindings.keys != steps.mapNotNull { it.parameter }.toSet()) invalidGrant("/parameters")
            val values = bindings.keys.associateWith { key ->
                bindings.text(key)?.takeIf { it.length <= 256 } ?: invalidGrant("/parameters/$key")
            }
            return ApprovedPage(url, ActionPlan(steps, values))
        }
    }
}

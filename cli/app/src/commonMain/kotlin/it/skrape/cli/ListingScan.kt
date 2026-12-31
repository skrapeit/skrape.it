package it.skrape.cli

import kotlinx.serialization.json.*
import kotlin.time.TimeSource

internal const val LISTING_PAGES = 4
internal const val LISTING_REQUESTS = 2 * LISTING_PAGES
internal const val LISTING_BYTES = 2 * DOCUMENT_BYTES
internal const val LISTING_MILLIS = 20_000L

internal class ListingScan(private val rules: ListingRules, val start: String) {
    private val began = TimeSource.Monotonic.markNow()
    private val pages = mutableListOf<JsonObject>()
    private val rows = linkedMapOf<JsonElement, JsonObject>()
    private val conflicts = mutableSetOf<JsonElement>()
    private val unresolved = mutableSetOf<JsonElement>()
    private var bytes = 0
    private var requests = 0
    private var failure: String? = null
    private val complete get() = failure == null && conflicts.isEmpty()
    private fun remaining() = rules.millis - began.elapsedNow().inWholeMilliseconds

    fun visit(load: (String, Long, Int) -> Capture?) {
        val visited = mutableSetOf<String>()
        var address = start
        while (true) {
            failure = when {
                !listingAddress(address) || address.listingOrigin() != start.listingOrigin() -> "DENIED"
                !visited.add(address) -> "CYCLE"
                pages.size >= LISTING_PAGES || bytes >= LISTING_BYTES || requests >= LISTING_REQUESTS -> "LIMIT_REACHED"
                remaining() <= 0 -> "TIMEOUT"
                else -> null
            }
            if (failure != null) return
            val input = try {
                load(address, remaining(), minOf(DOCUMENT_BYTES, LISTING_BYTES - bytes))
            } catch (error: InputFailure) {
                failure = if (error.reason == InputError.INVALID_LIMIT) "LIMIT_REACHED" else error.reason.name
                null
            }
            requests += input?.metadata?.get("requests")?.jsonPrimitive?.int ?: 0
            if (input !is Capture.Page || remaining() <= 0) {
                failure = when {
                    remaining() <= 0 -> "TIMEOUT"
                    else -> failure ?: input?.metadata?.text("reason") ?: "INPUT_MISSING"
                }
                pages += buildJsonObject {
                    put("url", address)
                    put("reason", failure)
                    if (input != null && input.metadata.isNotEmpty()) put("capture", input.metadata)
                }
                return
            }
            bytes += input.html.encodeToByteArray().size
            val next = record(address, input)
            if (remaining() <= 0) failure = "TIMEOUT"
            if (failure != null || next == null) return
            address = next
        }
    }

    private fun record(address: String, input: Capture.Page): String? {
        val evaluation = rules.rule.evaluate(input.html, address)
        val links = rules.link.evaluate(input.html, address)
        val end = targetCount(input.html, rules.end)
        val next = links.rows.singleOrNull()?.text("next")
        val problem = evaluation.diagnostics.firstOrNull()
        failure = when {
            !evaluation.complete || !links.complete || end == null -> "LIMIT_REACHED"
            problem != null -> problem.code.name
            links.diagnostics.isNotEmpty() -> "INVALID_NEXT"
            links.rows.isEmpty() && end == 1 -> null
            next != null && end == 0 -> null
            else -> "AMBIGUOUS_COVERAGE"
        }
        pages += buildJsonObject {
            put("url", address)
            put("sha256", input.html.digest())
            if (input.metadata.isNotEmpty()) put("capture", input.metadata)
            if (links.complete) put("nextMatches", links.rows.size)
            put("endMatches", end)
            putJsonArray("observations") {
                for ((index, row) in evaluation.rows.withIndex()) {
                    val id = row.rowIdentity(rules.key)
                    if (id == null) {
                        if (failure == null) failure = "MISSING_KEY"
                        continue
                    }
                    val diagnostic = evaluation.diagnostics.firstOrNull { it.row == index + 1 }
                    if (diagnostic != null) {
                        unresolved.add(id)
                    } else {
                        val prior = rows[id]
                        if (prior == null) rows[id] = row
                        else if (prior != row) conflicts.add(id)
                    }
                    addJsonObject {
                        if (diagnostic != null) put("reason", diagnostic.code.name)
                        put("identity", id)
                        put("row", index + 1)
                        put("rowSha256", row.toString().digest())
                        put("evidence", "page${pages.size + 1}/${index + 1}/${rules.key}/1")
                    }
                }
            }
        }
        return next
    }

    private fun confirmed() = rows.filterKeys { it !in conflicts && it !in unresolved }.values.toList()

    private fun report() = buildJsonObject {
        put("complete", complete)
        if (complete) put("count", rows.size)
        else put("reason", failure ?: "CONFLICTING_ID")
        put("requests", requests)
        put("decodedBytes", bytes)
        put("pages", JsonArray(pages))
        putJsonArray("conflicts") { conflicts.forEach { add(it) } }
        putJsonArray("unresolved") { unresolved.forEach { add(it) } }
        put("rows", JsonArray(confirmed()))
    }

    fun emit(before: ListingScan?): Int {
        val reliable = complete && before?.complete != false
        val exit = if (reliable) 0 else 3
        val response = buildJsonObject {
            put("listingVersion", 1)
            put("key", rules.key)
            put("recipeSha256", rules.rule.definition.digest())
            put("nextSelector", rules.next)
            put("endSelector", rules.end)
            put("current", report())
            if (before != null) {
                put("baseline", before.report())
                val changes = buildJsonArray {
                    if (!before.complete) return@buildJsonArray
                    for ((id, left, right, kind) in compareRows(rules.key, before.confirmed(), confirmed())) {
                        if (kind == null || (!complete && kind != RowChange.ADDED)) continue
                        addJsonObject {
                            put("identity", id)
                            put("kind", kind.wire)
                            put("old", left?.value ?: JsonNull)
                            put("new", right?.value ?: JsonNull)
                        }
                    }
                }
                put("changes", changes)
                put("comparison", when {
                    !reliable -> "partial"
                    changes.isEmpty() -> "unchanged"
                    else -> "changed"
                })
            }
            put("exit", exit)
        }
        val text = response.toString()
        if (text.encodeToByteArray().size > RESULT_BYTES) throw OutputFailure()
        writeText("$text\n")
        return exit
    }
}

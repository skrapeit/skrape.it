package it.skrape.cli

import com.github.ajalt.clikt.core.*
import com.github.ajalt.clikt.parameters.options.*
import kotlinx.serialization.json.*

internal class Listing(private val root: Skrape) : CoreCliktCommand("listing") {
    private val recipe by value("--recipe", help = "Row recipe with expectRows many")
    private val key by value("--key", help = "Required scalar identity across pages")
    private val next by value("--next", help = "One next link, e.g. a[rel=next]")
    private val end by value("--end", help = "Unique terminal marker, e.g. #end")
    private val baseline by value("--against", help = "Prior capture manifest with the same start URL")
    private val captures by value("--captures", help = "Read a local capture manifest")
    private val url by value("--url", help = "Start at one HTTP(S) URL")
    private val network by option("--allow-network", help = "Allow GETs on the starting origin").flag()
    private val timeout by value("--timeout-ms", help = "Lower the per-scan deadline (default 20000)")

    override fun help(context: Context) = "Experimental. Compare a bounded listing by row identity."

    override fun run() {
        val path = recipe ?: missing()
        val rules = ListingRules(path, key ?: missing(), next ?: missing(), end ?: missing(), deadline())
        val manifest = captures
        val start = url
        if ((manifest == null) == (start == null)) invalid()
        if (network != (start != null)) throw InputFailure(InputError.DENIED)
        if (network && !networkEnabled) throw ReplayFailure("CAPABILITY_UNAVAILABLE")
        fun compare(current: ListingSource): Int {
            val prior = baseline ?: return current.scan(rules).emit(null)
            return withCaptures(prior) { previous ->
                if (previous.start != current.start) invalid("/start")
                val before = previous.scan(rules)
                current.scan(rules).emit(before)
            }
        }
        root.exit = if (start != null) {
            if (!listingAddress(start) || jobTarget(start.substringBefore('?')) != start.substringBefore('?')) {
                throw InputFailure(InputError.DENIED)
            }
            compare(ListingSource(start) { address, millis, bytes -> listingPage(address, millis, bytes) })
        } else {
            withCaptures(checkNotNull(manifest), ::compare)
        }
    }

    private fun deadline(): Long {
        val value = timeout ?: return LISTING_MILLIS
        return value.toLongOrNull()?.takeIf { it in 1..LISTING_MILLIS } ?: throw InputFailure(InputError.INVALID_LIMIT)
    }
}

private fun missing(): Nothing = throw ReplayFailure("MISSING_PARAMETER")
private fun invalid(pointer: String = ""): Nothing = throw ReplayFailure("INVALID_INPUT", pointer)

private val addressPattern = Regex("""https?://[a-z0-9.-]+(:[0-9]+)?/[a-zA-Z0-9_./~-]*(\?page=[0-9]{1,6})?""")
private val anchorPattern = Regex("""a(\[rel=next]|[#.][A-Za-z][A-Za-z0-9_-]{0,63})""")

internal fun String.listingOrigin(): String = substringBefore("://") + "://" + substringAfter("://").substringBefore('/')

internal fun listingAddress(url: String): Boolean =
    url.length <= MAX_BASE_UNITS && addressPattern.matches(url) && url.isHttpUrl() &&
        url.substringBefore('?').split('/').none { it == "." || it == ".." }

internal class ListingRules(path: String, val key: String, val next: String, val end: String, val millis: Long) {
    val rule = Recipe.parse(readFile(path, DEFINITION_BYTES))
    val link: Recipe

    init {
        if (!rule.declaresScalar(key)) invalid("/fields")
        if (!rule.expectsManyRows) invalid("/expectRows")
        if (!anchorPattern.matches(next) || !validTarget(end, mutation = true)) invalid()
        link = Recipe.parse(buildJsonObject {
            put("recipeVersion", 1)
            put("selector", next)
            put("expectRows", "many")
            putJsonArray("fields") {
                addJsonObject {
                    put("key", "next")
                    put("css", "")
                    put("attr", "href")
                    put("type", "url")
                    put("expect", "one")
                }
            }
        }.toString())
    }
}

private class ListingSource(
    val start: String,
    val load: (String, Long, Int) -> Capture?,
) {
    fun scan(rules: ListingRules) = ListingScan(rules, start).apply { visit(load) }
}

private fun withCaptures(path: String, run: (ListingSource) -> Int): Int =
    withJobFiles(path) { manifest, read, inspect ->
        val spec = readDefinition(manifest)
        if (spec.keys.any { it !in setOf("listingVersion", "start", "pages") }) invalid()
        if (spec["listingVersion"].countAt("/listingVersion") != 1L) {
            throw ReplayFailure("UNSUPPORTED_VERSION", "/listingVersion")
        }
        val start = spec.text("start")?.takeIf(::listingAddress) ?: invalid("/start")
        val entries = spec["pages"] as? JsonArray ?: invalid("/pages")
        if (entries.size !in 1..LISTING_PAGES) throw ReplayFailure("INVALID_LIMIT", "/pages")
        val files = mutableMapOf<String, String>()
        val names = mutableSetOf(path.substringAfterLast('/').lowercase())
        for ((index, item) in entries.withIndex()) {
            val pointer = "/pages/$index"
            val entry = item as? JsonObject ?: invalid(pointer)
            if (entry.keys.any { it != "url" && it != "file" }) invalid(pointer)
            val address = entry.text("url") ?: invalid("$pointer/url")
            if (!listingAddress(address) || address.listingOrigin() != start.listingOrigin() || address in files) {
                invalid("$pointer/url")
            }
            val name = entry.text("file") ?: invalid("$pointer/file")
            if (!Job.validId(name) || !names.add(name.lowercase())) invalid("$pointer/file")
            try {
                inspect(name)
            } catch (error: InputFailure) {
                throw ReplayFailure(error.reason.name, "$pointer/file")
            }
            files[address] = name
        }
        run(ListingSource(start) { address, _, bytes ->
            files[address]?.let { Capture.Page(read(it, bytes), address, JsonObject(emptyMap())) }
        })
    }

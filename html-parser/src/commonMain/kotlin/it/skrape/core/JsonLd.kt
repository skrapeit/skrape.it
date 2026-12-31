@file:MustUseReturnValues

package it.skrape.core

import it.skrape.internal.parser.asciiLowercase

private const val MAX_LENGTH = 1_000_000
private const val MAX_DEPTH = 64

/**
 * Collect all `application/ld+json` scripts from a document or selected subtree in parsed order.
 * Includes a selected script itself and scripts inside templates. The media type is matched
 * without parameters and ignores ASCII case. Empty and invalid blocks are retained.
 *
 * `page.extract(jsonLdBlocks)` reads inline data only. It never executes a script, follows
 * a `src` or resolves a JSON-LD context.
 */
public val jsonLdBlocks: Extractor<List<JsonLdBlock>> = extractor {
    val scripts = element.subtree.filter { it.normalizedTagName == "script" }
    buildList {
        scripts.forEachIndexed { index, script ->
            val type = script.attribute("type")?.substringBefore(';')?.trim { it in " \t\r\n\u000C" }
            if (type?.asciiLowercase() == "application/ld+json") {
                add(JsonLdBlock(index, script.textContent))
            }
        }
    }
}

/**
 * A snapshot of one script. [scriptIndex] is its zero-based position among **all** scripts
 * in the selected tree. [raw] is the parsed script text, without trimming or JSON decoding.
 */
public class JsonLdBlock internal constructor(
    public val scriptIndex: Int,
    public val raw: String,
) {
    /**
     * Pass [raw] once to a caller-supplied strict JSON [decoder] after limiting the input.
     * For example, use `block.decode(decoder = Json::parseToJsonElement)` with kotlinx.serialization.
     *
     * [maxLength] counts UTF-16 code units and [maxDepth] counts nested objects and arrays.
     * Defaults are the maximum allowed values. The checks apply separately to each block.
     * The decoder is responsible for JSON syntax and mapping. Its exceptions propagate unchanged.
     *
     * @throws IllegalArgumentException for limits outside 1..1,000,000 or 1..64 respectively,
     * excess length or nesting, or a closing delimiter with no open container.
     */
    public fun <T> decode(
        maxLength: Int = MAX_LENGTH,
        maxDepth: Int = MAX_DEPTH,
        decoder: (String) -> T,
    ): T {
        require(maxLength in 1..MAX_LENGTH) { "maxLength must be in 1..$MAX_LENGTH" }
        require(maxDepth in 1..MAX_DEPTH) { "maxDepth must be in 1..$MAX_DEPTH" }
        require(raw.length <= maxLength) { "Script $scriptIndex exceeds $maxLength UTF-16 code units" }
        checkDepth(maxDepth)
        return decoder(raw)
    }

    private fun checkDepth(limit: Int) {
        var depth = 0
        var inString = false
        var escaped = false
        for (c in raw) {
            when {
                escaped -> escaped = false
                inString && c == '\\' -> escaped = true
                c == '"' -> inString = !inString
                inString -> continue
                c == '[' || c == '{' -> {
                    depth++
                    require(depth <= limit) { "Script $scriptIndex exceeds JSON depth $limit" }
                }
                c == ']' || c == '}' -> {
                    require(depth > 0) { "Unexpected closing delimiter in script $scriptIndex" }
                    depth--
                }
            }
        }
    }
}

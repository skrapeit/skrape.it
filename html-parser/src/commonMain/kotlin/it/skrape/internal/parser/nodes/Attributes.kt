package it.skrape.internal.parser.nodes

import it.skrape.internal.parser.util.QuietAppendable

import it.skrape.internal.parser.ParseSettings

/**
 * The attributes of an Element.
 * <p>
 * During parsing, attributes in with the same name in an element are deduplicated, according to the configured parser's
 * attribute case-sensitive setting. It is possible to have duplicate attributes subsequently if
 * {@link #add(String, String)} vs {@link #put(String, String)} is used.
 * </p>
 * <p>
 * Attribute name and value comparisons are generally <b>case sensitive</b>. By default for HTML, attribute names are
 * normalized to lower-case on parsing. That means you should use lower-case strings when referring to attributes by
 * name.
 * </p>
 *
 */

internal class Attributes private constructor(
    private var entries: Array<String?>,
    private var used: Int,
) : Iterable<Attribute> {
    // Even slots hold keys, odd slots their values. Null distinguishes a valueless
    // attribute from an explicit empty string. Only the first used slots are live.
    constructor() : this(arrayOfNulls(2), 0)

    internal var foreign: Boolean = false

    private fun keyAt(index: Int): String = checkNotNull(entries[index])

    private fun find(key: String, ignoreCase: Boolean = false, limit: Int = used): Int {
        var index = 0
        while (index < limit) {
            if (key.equals(entries[index], ignoreCase)) return index
            index += 2
        }
        return -1
    }

    private fun valueAt(index: Int): String = if (index < 0) "" else entries[index + 1].orEmpty()

    operator fun get(key: String): String = valueAt(find(key))
    fun getIgnoreCase(key: String): String = valueAt(find(key, true))
    fun hasKey(key: String): Boolean = find(key) >= 0
    fun hasKeyIgnoreCase(key: String): Boolean = find(key, true) >= 0

    fun add(key: String, value: String?): Attributes = apply {
        if (used == entries.size) entries = entries.copyOf(used * 2)
        entries[used] = key
        entries[used + 1] = value
        used += 2
    }

    fun put(key: String, value: String?, ignoreCase: Boolean = false) {
        val index = find(key, ignoreCase)
        if (index < 0) {
            add(key, value)
        } else {
            entries[index] = key
            entries[index + 1] = value
        }
    }

    fun putIgnoreCase(key: String, value: String?) = put(key, value, true)
    fun put(attribute: Attribute) = put(attribute.key, attribute.value)

    fun remove(key: String) {
        val index = find(key)
        if (index < 0) return
        entries.copyInto(entries, destinationOffset = index, startIndex = index + 2, endIndex = used)
        truncate(used - 2)
    }

    private fun truncate(end: Int) {
        entries.fill(null, end, used)
        used = end
    }

    fun size(): Int {
        var count = 0
        for (index in 0 until used step 2) if (!isInternalKey(keyAt(index))) count++
        return count
    }

    fun isEmpty(): Boolean {
        for (index in 0 until used step 2) if (!isInternalKey(keyAt(index))) return false
        return true
    }

    fun addAll(incoming: Attributes) {
        incoming.forEach { put(it) }
    }

    override fun iterator(): Iterator<Attribute> = iterator {
        for (index in 0 until used step 2) {
            val key = keyAt(index)
            if (!isInternalKey(key)) yield(Attribute(key, entries[index + 1], foreign))
        }
    }

    fun html(accum: QuietAppendable, out: Document.OutputSettings) {
        for (index in 0 until used step 2) {
            val key = keyAt(index)
            if (isInternalKey(key)) continue
            val validKey = Attribute.getValidKey(key, out.syntax()) ?: continue
            Attribute.htmlNoValidate(validKey, entries[index + 1], accum.append(' '), out)
        }
    }

    // A start tag in a noscript fallback can become literal text.
    override fun toString(): String = buildString {
        html(QuietAppendable.wrap(this), Document.OutputSettings())
    }

    override fun equals(other: Any?): Boolean {
        if (other !is Attributes || used != other.used) return false
        if (used >= 128) {
            val counts = mutableMapOf<Pair<String, String?>, Int>()
            for (i in 0 until used step 2) {
                val pair = keyAt(i) to entries[i + 1]
                counts[pair] = (counts[pair] ?: 0) + 1
            }
            for (i in 0 until used step 2) {
                val pair = other.keyAt(i) to other.entries[i + 1]
                val count = counts[pair] ?: return false
                if (count == 1) counts.remove(pair) else counts[pair] = count - 1
            }
            return true
        }
        return (0 until used step 2).all { index ->
            (0 until used step 2).any { match ->
                entries[index] == other.entries[match] && entries[index + 1] == other.entries[match + 1]
            }
        }
    }

    override fun hashCode(): Int = (0 until used step 2).sumOf { index ->
        31 * keyAt(index).hashCode() + entries[index + 1].hashCode()
    }

    fun clone(): Attributes = Attributes(entries.copyOf(), used).also { it.foreign = foreign }

    internal fun convertXmlCharacters() {
        for (index in 0 until used step 2) {
            if (isInternalKey(keyAt(index))) continue
            val value = entries[index + 1] ?: continue
            entries[index + 1] = XmlInfoset.text(value)
        }
    }

    internal fun adjustNames(adjust: (String) -> String) {
        for (index in 0 until used step 2) entries[index] = adjust(keyAt(index))
    }

    fun normalize() {
        for (index in 0 until used step 2) {
            val key = keyAt(index)
            if (!isInternalKey(key)) entries[index] = key.lowercase()
        }
    }

    fun deduplicate(settings: ParseSettings) {
        if (used < 4) return
        val ignoreCase = !settings.preserveAttributeCase()
        // The compacted prefix contains the first occurrence of each key in source order.
        var write = 2
        var read = 2
        while (read < used) {
            val key = keyAt(read)
            if (find(key, ignoreCase, limit = write) < 0) {
                if (write != read) {
                    entries[write] = key
                    entries[write + 1] = entries[read + 1]
                }
                write += 2
            }
            read += 2
        }
        if (write < used) truncate(write)
    }

    companion object {
        fun internalKey(key: String): String = "/" + key
        private fun isInternalKey(key: String): Boolean = key.length > 1 && key[0] == '/'
    }
}

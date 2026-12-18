package it.skrape.internal.parser.nodes

/** Even slots hold keys, odd slots their values. Null denotes a valueless attribute. */
internal class Attributes(source: Attributes? = null) : Iterable<Attribute> {
    private var entries: Array<String?> = source?.entries?.copyOf() ?: arrayOfNulls(2)
    private var used: Int = source?.used ?: 0
    private val indices get() = 0 until used step 2
    var foreign: Boolean = source?.foreign ?: false
    // Tokenization only sees source attributes, before the DOM can add internal keys.
    val entryCount get() = used / 2
    val size get() = indices.count { !isInternalKey(entries.keyAt(it)) }

    fun value(key: String, ignoreCase: Boolean = false): String? {
        val index = entries.findKey(key, used, ignoreCase)
        return if (index < 0) null else entries[index + 1].orEmpty()
    }

    fun add(key: String, value: String?): Attributes = apply {
        if (used == entries.size) entries = entries.copyOf(used * 2)
        entries[used] = key
        entries[used + 1] = value
        used += 2
    }

    fun put(key: String, value: String?, ignoreCase: Boolean = false) {
        val index = entries.findKey(key, used, ignoreCase)
        if (index < 0) {
            add(key, value)
        } else {
            entries[index] = key
            entries[index + 1] = value
        }
    }

    // Includes valueless attributes. Internal metadata is never script-visible.
    fun removeForScript(name: String) {
        if (isInternalKey(name)) return
        val index = entries.findKey(name, used)
        if (index < 0) return
        entries.copyInto(entries, index, index + 2, used)
        used -= 2
        entries.fill(null, used, used + 2)
    }

    fun deduplicate() {
        if (used <= 2) return
        // The compacted prefix contains the first occurrence of each key in source order.
        var write = 2
        var read = 2
        while (read < used) {
            val key = entries.keyAt(read)
            if (entries.findKey(key, write) < 0) {
                if (write != read) {
                    entries[write] = key
                    entries[write + 1] = entries[read + 1]
                }
                write += 2
            }
            read += 2
        }
        if (write < used) {
            entries.fill(null, write, used)
            used = write
        }
    }

    fun transform(key: (String) -> String, value: (String) -> String = { it }) {
        for (index in indices) {
            val name = entries.keyAt(index)
            if (!isInternalKey(name)) {
                entries[index] = key(name)
                entries[index + 1] = entries[index + 1]?.let(value)
            }
        }
    }

    fun html(accum: Appendable, out: Document.OutputSettings) {
        for (index in indices) {
            val name = entries.keyAt(index)
            if (!isInternalKey(name)) {
                val key = Attribute.getValidKey(name, out.syntax) ?: continue
                Attribute.htmlNoValidate(key, entries[index + 1], accum.append(' '), out)
            }
        }
    }

    override fun iterator(): Iterator<Attribute> = iterator {
        for (index in indices) {
            val key = entries.keyAt(index)
            if (!isInternalKey(key)) yield(Attribute(key, entries[index + 1], foreign))
        }
    }

    override fun toString(): String = buildString { html(this, Document.OutputSettings.HTML) }

    override fun equals(other: Any?): Boolean =
        other is Attributes && used == other.used &&
            (this === other || entries.sameEntries(other.entries, used))

    override fun hashCode(): Int = indices.sumOf { index ->
        HASH_MULTIPLIER * entries.keyAt(index).hashCode() + entries[index + 1].hashCode()
    }
}

private const val HASH_MULTIPLIER = 31
private fun isInternalKey(key: String) = key.length > 1 && key[0] == '/'

private fun Array<String?>.findKey(key: String, limit: Int, ignoreCase: Boolean = false): Int {
    var index = 0
    while (index < limit) {
        if (key.equals(this[index], ignoreCase)) return index
        index += 2
    }
    return -1
}

private fun Array<String?>.sameEntries(other: Array<String?>, used: Int): Boolean {
    if ((0 until used).all { this[it] == other[it] }) return true
    // Formatting equality ignores order, including for attributes adjusted after parsing.
    fun Array<String?>.counts() = (0 until used step 2).groupingBy { this[it] to this[it + 1] }.eachCount()
    return counts() == other.counts()
}

private fun Array<String?>.keyAt(index: Int) = checkNotNull(this[index])

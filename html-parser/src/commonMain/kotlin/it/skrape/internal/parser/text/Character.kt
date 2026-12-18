package it.skrape.internal.parser.text

internal const val MAX_CODE_POINT = 0x10FFFF
private const val SUPPLEMENTARY_START = 0x10000
private const val SURROGATE_BITS = 10
private const val SURROGATE_MASK = 0x3FF

internal fun CharSequence.codePointValueAt(index: Int): Int {
    val high = this[index]
    val low = getOrNull(index + 1)
    if (!high.isHighSurrogate() || low == null || !low.isLowSurrogate()) return high.code
    return SUPPLEMENTARY_START + ((high - Char.MIN_HIGH_SURROGATE) shl SURROGATE_BITS) + (low - Char.MIN_LOW_SURROGATE)
}

internal fun Appendable.appendUnicodeScalar(codePoint: Int) {
    if (codePoint < SUPPLEMENTARY_START) {
        append(codePoint.toChar())
    } else {
        val offset = codePoint - SUPPLEMENTARY_START
        append(Char.MIN_HIGH_SURROGATE + (offset ushr SURROGATE_BITS))
        append(Char.MIN_LOW_SURROGATE + (offset and SURROGATE_MASK))
    }
}

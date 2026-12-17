package it.skrape.internal.parser.util

internal class QuietAppendable(private val target: Appendable) {
    fun append(value: CharSequence?) = apply { target.append(value) }
    fun append(value: Char) = apply { target.append(value) }
    fun append(chars: CharArray, offset: Int, len: Int) = apply {
        target.append(chars.concatToString(offset, offset + len))
    }
    override fun toString() = target.toString()
    companion object {
        fun wrap(a: Appendable) = QuietAppendable(a)
    }
}

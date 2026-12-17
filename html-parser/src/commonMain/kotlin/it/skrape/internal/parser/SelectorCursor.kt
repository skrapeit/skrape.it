package it.skrape.internal.parser

internal fun TokenQueue.isEmpty(): Boolean = reader.isEmpty()

internal fun TokenQueue.consume(): Char = reader.consume()

internal fun TokenQueue.advance() {
    if (!isEmpty()) reader.advance()
}

internal fun TokenQueue.current(): Char = reader.current()

internal fun TokenQueue.matches(seq: String): Boolean = reader.matchesIgnoreCase(seq)

internal fun TokenQueue.matches(c: Char): Boolean {
    return reader.matches(c)
}

internal fun TokenQueue.matchChomp(seq: String): Boolean = reader.matchConsumeIgnoreCase(seq)

internal fun TokenQueue.matchChomp(c: Char): Boolean {
    if (reader.matches(c)) {
        consume()
        return true
    }
    return false
}

internal fun TokenQueue.consumeToAny(seq: Array<String>): String = buildString {
    while (!this@consumeToAny.isEmpty() && seq.none(reader::matchesIgnoreCase)) append(consume())
}

internal fun TokenQueue.consumeWhitespace(): Boolean {
    var seen = false
    while (current().isWhitespace()) {
        advance()
        seen = true
    }
    return seen
}

internal fun TokenQueue.remainder(): String = reader.consumeToEnd()

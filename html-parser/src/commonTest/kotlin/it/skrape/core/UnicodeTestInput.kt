package it.skrape.core

/** Construct at runtime. Incremental Kotlin/JS compilation can encode a lone surrogate literal as '?'. */
internal fun unpairedHighSurrogate(): Char = Char(0xD800)

package it.skrape.browserpoc

import kotlinx.serialization.json.JsonPrimitive

internal fun jsString(value: String): String = JsonPrimitive(value).toString()

internal fun scriptExpression(source: String): String =
    "(function () { (function () {\n$source\n})(); return 'ok'; })()"

package it.skrape.cli

import io.ktor.http.*

internal fun publicName(host: String): Boolean {
    val labels = host.split('.')
    return host.length <= 253 && labels.size > 1 &&
        labels.all { label ->
            label.length in 1..63 && label.first() != '-' && label.last() != '-' &&
                label.all { it in 'a'..'z' || it in '0'..'9' || it == '-' }
        } && labels.last().all { it in 'a'..'z' } &&
        labels.last() !in setOf("localhost", "local", "internal", "invalid", "test", "onion", "arpa", "example")
}

// The resolver supplies canonical dotted decimal. Conservatively exclude special-use blocks.
internal fun publicAddress(address: String): Boolean {
    val parts = address.split('.').map { it.toIntOrNull() ?: return false }
    if (parts.size != 4 || parts.any { it !in 0..255 }) return false
    val (a, b, c) = parts
    return when (a) {
        0, 10, 127 -> false
        100 -> b !in 64..127
        169 -> b != 254
        172 -> b !in 16..31
        192 -> b != 168 && !(b == 0 && c in setOf(0, 2)) && !(b == 88 && c == 99) &&
            !(b == 31 && c == 196) && !(b == 52 && c == 193) && !(b == 175 && c == 48)
        198 -> b !in 18..19 && !(b == 51 && c == 100)
        203 -> b != 0 || c != 113
        else -> a < 224
    }
}

internal fun destination(raw: String): Url? {
    if (raw.length > MAX_BASE_UNITS || !raw.isHttpUrl()) return null
    val authority = raw.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#')
    if (authority.isEmpty() || authority.any { it !in "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789.:-" }) {
        return null
    }
    val url = try {
        Url(raw.substringBefore('#'))
    } catch (_: IllegalArgumentException) {
        return null
    }
    if (url.host.isEmpty() || url.user != null || url.password != null) return null
    // Avoid a mismatch between the robots path and path normalization by the transport.
    if (url.encodedPath.split('/').any { it == "." || it == ".." }) return null
    return url.takeUnless { '%' in it.encodedPath || ';' in it.encodedPath || it.toString().length > MAX_BASE_UNITS }
}

internal fun Url.redirect(location: String): Url? {
    if (location.isBlank() || location.length > MAX_BASE_UNITS || location.any { it == '\\' || it.isISOControl() }) return null
    val next = when {
        location.startsWith("//") -> protocol.name + ":" + location
        location.startsWith('/') -> origin() + location
        location.startsWith('?') -> redacted() + location
        ':' in location.substringBefore('/') -> location
        else -> redacted().substringBeforeLast('/') + "/" + location
    }
    return destination(next)?.takeIf { it.origin() == origin() }
}

internal fun Url.origin(): String = protocol.name + "://" + hostWithPortIfSpecified
internal fun Url.redacted(): String = origin() + encodedPath.ifEmpty { "/" }

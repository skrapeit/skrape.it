package it.skrape.browser.protocol

/** Compiled into both ends of the private, length-prefixed worker protocol. */
internal object WorkerWire {
    const val HANDSHAKE = "skrape-dom/1"
    const val PROFILE_BYTES = 128
    const val DOCUMENT_BYTES = 4 * 1024 * 1024
    const val RESOURCE_BYTES = 12 * 1024 * 1024
    const val URL_BYTES = 8192
    const val SCRIPT_BYTES = 16384
    const val ACTIONS = 64
    const val SESSION = ACTIONS + 1
    const val INSPECT = SESSION + 1
    const val INERT = INSPECT + 1
    const val PREVIEW = INERT + 1
    const val ANIMATED = PREVIEW + 1
    const val TICK = ANIMATED + 1
    const val POLICY_BYTES = 64 * 1024
    const val FLAGS_BYTES = 16
    const val POLICY = TICK + 1
    const val REQUEST_BYTES = URL_BYTES + 4096 + 80 * 1024
    const val TICKS = 7200
    const val ELAPSED_MS = 1000
    const val TICK_BYTES = 16 * 1024
    const val BOXES = 1024
    const val LAYOUT_BYTES = 256 * 1024
    const val FRAMES = 64
    const val REQUESTS = 256

    // Fetch/XHR carry a header after the resource kind. Three status digits,
    // redirect flag, optional changed URL, optional tab-separated response type
    // and exposed headers, LF, then the original body.
    const val FETCH_HEADER_BYTES = URL_BYTES + 16 * 1024 + 5

    const val TEXT = '+'
    // A module whose response URL changed carries that URL, LF, then the original source.
    const val REDIRECTED_MODULE = 'M'
    const val WASM = 'W'
    const val BINARY = 'B'

    fun fitsUrl(value: String): Boolean =
        value.length <= URL_BYTES && value.encodeToByteArray().size <= URL_BYTES
}

/** The host sends only the checks required by the active document policies. */
internal object PolicyFlag {
    const val SCRIPT_ELEMENT = 's'
    const val STYLE_ELEMENT = 'c'
    const val HASHED_STYLE_ATTRIBUTE = 'a'
    const val BLOCK_STYLE_ATTRIBUTES = 'x'
    const val BLOCK_EVAL = 'e'
    const val BLOCK_WASM = 'w'
    const val FORM_ACTION = 'f'
    const val BASE_URI = 'b'
}

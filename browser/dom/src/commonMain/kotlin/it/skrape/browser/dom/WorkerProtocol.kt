package it.skrape.browser.dom

import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserStep
import it.skrape.browser.protocol.Destination
import it.skrape.browser.protocol.PreviewWire
import it.skrape.browser.protocol.ResourceRequest
import it.skrape.browser.protocol.WorkerWire
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

private const val OK_STATUS = 200

private fun workerResource(payload: String): Pair<ResourceRequest, String> = try {
    ResourceRequest.decode(payload)
} catch (failure: IllegalArgumentException) {
    throw BrowserFailure("Invalid worker resource", failure)
}

// No redirect, unchanged URL. Reuse this prefix on the common path.
private val ordinaryFetch = "${OK_STATUS}0\n".encodeToByteArray()

private fun DocumentResponse.moduleHeader(request: ResourceRequest): ByteArray? {
    if (!redirected || request.destination != Destination.MODULE) return null
    val finalUrl = url.pageUrl()
    requireBrowser(WorkerWire.fitsUrl(finalUrl) && '\n' !in finalUrl, "Invalid module URL")
    return "$finalUrl\n".encodeToByteArray()
}

private fun DocumentResponse.fetchHeader(requested: String, request: ResourceRequest?): ByteArray {
    val destination = url.networkUrl.takeUnless { it == requested }.orEmpty()
    val status = response.status.code
    val unchanged = !redirected && destination.isEmpty()
    if (status == OK_STATUS && unchanged && request == null) return ordinaryFetch
    val header = buildString {
        append(status).append(if (redirected) '1' else '0').append(destination)
        if (request != null) {
            append(if (cors) "\tcors" else "\tbasic")
            for ([name, value] in visibleHeaders(request.credentials)) {
                if (length + name.length + value.length + 3 > WorkerWire.FETCH_HEADER_BYTES) break
                append('\t').append(name).append(':').append(value)
            }
        }
        append('\n')
    }.encodeToByteArray()
    requireBrowser(header.size <= WorkerWire.FETCH_HEADER_BYTES && '\n' !in destination, "Invalid response URL")
    return header
}

/** One bounded conversation. Process ownership and cancellation belong to the transport. */
internal class WorkerProtocol(
    private val pipe: WorkerPipe,
    private val session: Boolean = false,
    private val animationRead: String? = null,
    private val checks: WorkerChecks? = null,
    private val timing: ((String) -> Unit)? = null,
) {
    private var remainingInput = 7 * 1024 * 1024
    private var started = false
    private var remainingOutput = WorkerWire.RESOURCE_BYTES

    suspend fun exchange(
        url: String,
        html: String,
        steps: List<BrowserStep>,
        services: DocumentServices,
        capture: WorkerCapture? = null,
    ): RenderedDocument {
        requireBrowser(steps.size <= WorkerWire.ACTIONS, "Too many browser actions")
        val interactive = session && capture?.inert != true
        sendRequest(url, html, steps, capture, (services as? ResourceServices)?.contentPolicy)
        return when (receive(services)) {
            "done" -> result(steps.size, capture, final = true).also {
                requireBrowser(!interactive || it.navigation != null, "Page ended without navigation")
            }
            "frame" -> {
                requireBrowser(interactive, "Unexpected interactive frame")
                result(steps.size, capture, final = false)
            }
            else -> throw BrowserFailure("Unexpected animation tick")
        }
    }

    suspend fun animationFrame(elapsed: Int, services: DocumentServices): AnimationReply {
        pipe.sendTick(elapsed)
        requireBrowser(receive(services) == "tick", "Expected animation tick")
        val payload = read(WorkerWire.TICK_BYTES)
        val flag = payload.firstOrNull()
        requireBrowser(flag == '0' || flag == '1', "Invalid animation tick")
        return AnimationReply(payload.substring(1), flag == '1')
    }

    private fun sendRequest(
        url: String,
        html: String,
        steps: List<BrowserStep>,
        capture: WorkerCapture?,
        policy: ContentPolicy?,
    ) {
        if (!started) {
            pipe.writeText(url, WorkerWire.URL_BYTES)
            pipe.writeText(html, WorkerWire.DOCUMENT_BYTES)
            if (policy != null) {
                pipe.writeInt(WorkerWire.POLICY)
                pipe.writeText(policy.flags(), WorkerWire.FLAGS_BYTES)
            }
            if (session && capture?.inert != true) {
                pipe.writeInt(if (animationRead == null) WorkerWire.SESSION else WorkerWire.ANIMATED)
                if (animationRead != null) pipe.writeText(animationRead, WorkerWire.SCRIPT_BYTES)
            }
            started = true
        }
        if (capture?.inert == true) {
            pipe.writeInt(WorkerWire.INERT)
        } else {
            if (capture != null) pipe.writeInt(if (capture.preview) WorkerWire.PREVIEW else WorkerWire.INSPECT)
            pipe.writeInt(steps.size)
            steps.forEach { pipe.writeText(it.script(advanceTimers = animationRead == null), WorkerWire.SCRIPT_BYTES) }
        }
        pipe.flush()
    }

    private suspend fun receive(services: DocumentServices): String {
        repeat(WorkerWire.REQUESTS + 1) {
            currentCoroutineContext().ensureActive()
            when (val operation = read(32)) {
                "done", "frame", "tick" -> return operation
                "failure" -> {
                    val detail = read()
                    throw BrowserFailure("Script failed: $detail", IllegalStateException(detail))
                }
                else -> respond(operation, services)
            }
        }
        throw BrowserFailure("Session message limit exceeded")
    }

    private suspend fun respond(operation: String, services: DocumentServices) {
        fun policy() = (services as? ResourceServices)?.contentPolicy
            ?: throw BrowserFailure("Unexpected policy request")

        fun sendDecision(allowed: Boolean) = sendResponse(if (allowed) "1" else "")

        when (operation) {
            "resource" -> {
                val [request, url] = workerResource(read(WorkerWire.REQUEST_BYTES))
                sendResource(services, url, request)
            }
            "meta" -> {
                val policy = policy()
                policy.add(read(WorkerWire.POLICY_BYTES), meta = true)
                sendResponse(policy.flags())
            }
            "script-src-elem", "style-src-elem", "style-src-attr" -> {
                val verifier = checks ?: throw BrowserFailure("Unexpected policy request")
                sendDecision(verifier.allowsInline(policy(), operation, read(WorkerWire.DOCUMENT_BYTES)))
            }
            "base-uri", "form-action" -> sendDecision(policy().allowsUrl(operation, read()))
            "cookies" -> {
                requireBrowser(read().isEmpty(), "Unexpected cookie payload")
                sendResponse(services.cookies())
            }
            "setCookie" -> {
                services.setCookie(read())
                sendResponse("")
            }
            else -> throw BrowserFailure("Invalid worker reply")
        }
    }

    @Suppress("ReturnCount") // Each branch must send exactly one frame.
    private suspend fun sendResource(services: DocumentServices, url: String, request: ResourceRequest) {
        val forFetch = request.destination == Destination.FETCH
        if (services !is ResourceServices) {
            if (request.fetch.method != "GET") return sendResponse("")
            return sendTextResource(services.resource(url), if (forFetch) ordinaryFetch else null)
        }
        val resource = services.loadResource(url, request) ?: return sendResponse("")
        if (forFetch && resource.opaque) return sendTextResource("", "0000\n".encodeToByteArray())
        if (services.contentPolicy != null && checks?.intact(resource, request.integrity) != true) {
            return sendResponse("")
        }
        val browserRequest = request.takeIf { services.contentPolicy != null }
        val header = if (forFetch) resource.fetchHeader(url, browserRequest) else null
        val moduleHeader = resource.moduleHeader(request)
        val bytes = resource.binaryBody
        when {
            bytes != null -> {
                val wasm = resource.response.contentType.equals("application/wasm", ignoreCase = true)
                sendFrame(if (wasm) WorkerWire.WASM else WorkerWire.BINARY, bytes, header)
            }
            moduleHeader != null -> sendTextResource(resource.response.body, moduleHeader, WorkerWire.REDIRECTED_MODULE)
            else -> sendTextResource(resource.response.body, header)
        }
    }

    private fun sendTextResource(text: String?, header: ByteArray?, kind: Char = WorkerWire.TEXT) {
        if (text == null) return sendResponse("")
        requireBrowser(text.length <= WorkerWire.DOCUMENT_BYTES, "Worker input exceeds limit")
        sendFrame(kind, text.encodeToByteArray(), header)
    }

    private fun sendFrame(kind: Char, bytes: ByteArray, header: ByteArray?) {
        val size = bytes.size + 1 + (header?.size ?: 0)
        requireBrowser(bytes.size <= WorkerWire.DOCUMENT_BYTES && size <= remainingOutput, "Worker input exceeds limit")
        pipe.writeInt(size)
        pipe.write(byteArrayOf(kind.code.toByte()))
        if (header != null) pipe.write(header)
        pipe.write(bytes)
        remainingOutput -= size
        pipe.flush()
    }

    private fun sendResponse(response: String) {
        remainingOutput -= pipe.writeText(response, minOf(remainingOutput, WorkerWire.DOCUMENT_BYTES + 1))
        pipe.flush()
    }

    private fun result(count: Int, capture: WorkerCapture?, final: Boolean): RenderedDocument {
        val consumed = read().toIntOrNull() ?: throw BrowserFailure("Invalid step count")
        val destination = read().ifEmpty { null }
        val url = read()
        val html = read(WorkerWire.DOCUMENT_BYTES)
        val diagnostics = read(256 * 1024)
        val validCount = if (destination == null) consumed == count else consumed in 0..count
        requireBrowser(validCount, "Invalid step count")
        val document = RenderedDocument(
            html, url, destination?.let { ScriptNavigation(it, consumed) },
            diagnostics.lines().filter(String::isNotBlank),
        )
        capture?.accept(document, read(WorkerWire.LAYOUT_BYTES))
        if (capture?.preview == true) capture.details(read(PreviewWire.BYTES), read(PreviewWire.RESULT_BYTES))
        if (final) {
            // The one timing field has its own cap. Profiling never changes the document quota.
            timing?.invoke(read(WorkerWire.PROFILE_BYTES, metadata = true))
            requireBrowser(pipe.atEnd(), "Trailing worker output")
        } else {
            requireBrowser(destination == null, "Interactive page already navigated")
        }
        return document
    }

    private fun read(limit: Int = WorkerWire.URL_BYTES, metadata: Boolean = false): String {
        val size = pipe.readInt()
        requireBrowser(size in 0..limit && (metadata || size <= remainingInput), "Invalid worker frame")
        if (!metadata) remainingInput -= size
        val data = ByteArray(size).also(pipe::readFully)
        return try {
            data.decodeToString(throwOnInvalidSequence = true)
        } catch (failure: CharacterCodingException) {
            throw BrowserFailure("Invalid UTF-8 in worker reply", failure)
        }
    }
}

private fun WorkerPipe.sendTick(elapsed: Int) {
    writeInt(WorkerWire.TICK)
    writeInt(elapsed)
    flush()
}

private fun WorkerPipe.writeText(text: String, limit: Int): Int {
    requireBrowser(text.length <= limit, "Worker input exceeds limit")
    val bytes = text.encodeToByteArray()
    requireBrowser(bytes.size <= limit, "Worker input exceeds limit")
    writeInt(bytes.size)
    write(bytes)
    return bytes.size
}

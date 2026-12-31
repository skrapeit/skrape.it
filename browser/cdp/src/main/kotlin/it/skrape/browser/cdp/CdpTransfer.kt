package it.skrape.browser.cdp

import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserStep
import kotlin.io.encoding.Base64
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

private const val WORLD = "skrape-file-transfer"
private const val BINDING = "skrapeTransfer"
private const val NO_CONTENT = 204
private const val READ_SIZE = 64 * 1024

private fun verify(valid: Boolean) {
    if (!valid) throw BrowserFailure("Unexpected Chromium file transfer")
}

/** One command thread, one trusted click, one network request. Never enable Chromium disk downloads. */
internal class CdpTransfer(
    private val click: String,
    private val target: DownloadTarget,
    private val upload: BrowserUpload?,
) : CdpExtension {
    private var worldId: String? = null
    private var approved = false
    private var networkId: String? = null
    private var paused: JsonObject? = null
    lateinit var file: BrowserFile
        private set

    override fun beforeNavigation(page: CdpPage) {
        page.browserCommand("Browser.setDownloadBehavior", buildJsonObject { put("behavior", "deny") })
        page.command("Page.setInterceptFileChooserDialog", buildJsonObject {
            put("enabled", true)
            put("cancel", true)
        })
    }

    override fun intercept(event: JsonObject): Boolean {
        val data = event.getValue("params").jsonObject
        when (event.text("method")) {
            "Runtime.bindingCalled" -> {
                verify(worldId != null && data.text("executionContextId") == worldId && data.text("name") == BINDING)
                verify(!approved && data.text("payload") == "approved")
                approved = true
            }
            "Network.requestWillBeSent" -> if (worldId != null) {
                verify(networkId == null && data.text("hasUserGesture") == "true")
                networkId = data.text("requestId")
            }
            "Fetch.requestPaused" -> {
                verify(worldId != null && paused == null)
                paused = data
                return true
            }
        }
        return false
    }

    override fun afterActions(page: CdpPage, navigation: CdpNavigation) {
        val document = page.mainFrame()
        verify(document.text("url")?.startsWith(target.origin + "/") == true)
        val frame = checkNotNull(document.text("id"))
        page.command("Fetch.enable", buildJsonObject {
            putJsonArray("patterns") { addJsonObject { put("resourceType", "Document") } }
        })
        worldId = page.prepareTransfer(frame, click, target.url, upload)
        page.perform(BrowserStep.Click(click))
        // A paused navigation can block Runtime.evaluate. Wait for the event from the
        // isolated world before releasing the corresponding request to the network.
        while (!approved) page.dispatchNextEvent()
        val request = awaitPaused(page, frame)
        verify("responseStatusCode" !in request && "redirectedRequestId" !in request)
        val id = checkNotNull(request.text("requestId"))
        page.command("Fetch.continueRequest", buildJsonObject {
            put("requestId", id)
            put("interceptResponse", true)
        })
        val response = awaitPaused(page, frame)
        verify(response.text("requestId") == id && response.text("responseStatusCode") == "200")
        val size = response.attachmentSize(target.maxBytes)
        val stream = page.command("Fetch.takeResponseBodyAsStream", buildJsonObject { put("requestId", id) })
        file = BrowserFile(target.name, page.readAttachment(checkNotNull(stream.text("stream")), size))
        // The attachment belongs to the caller. Keep the submitting document active.
        page.command("Fetch.fulfillRequest", buildJsonObject {
            put("requestId", id)
            put("responseCode", NO_CONTENT)
            put("body", "")
        })
    }

    private fun awaitPaused(page: CdpPage, frame: String): JsonObject {
        while (paused == null) page.dispatchNextEvent()
        val data = checkNotNull(paused)
        paused = null
        verify(networkId != null && data.text("networkId") == networkId && data.text("frameId") == frame)
        val request = data.getValue("request").jsonObject
        val method = if (upload == null) "GET" else "POST"
        verify(request.text("url") == target.url && request.text("method") == method)
        return data
    }
}

private fun JsonObject.attachmentSize(maxBytes: Int): Int {
    val headers = getValue("responseHeaders").jsonArray.map { it.jsonObject }
        .groupBy({ it.text("name")?.lowercase() }, { it.text("value")?.trim() })
    val disposition = headers["content-disposition"]?.singleOrNull()?.substringBefore(';')?.trim()
    verify(disposition.equals("attachment", ignoreCase = true))
    verify("transfer-encoding" !in headers && "content-encoding" !in headers && "content-range" !in headers)
    val size = headers["content-length"]?.singleOrNull()?.toIntOrNull() ?: 0
    verify(size in 1..maxBytes)
    return size
}

private fun CdpPage.readAttachment(handle: String, size: Int): ByteArray {
    val content = ByteArray(size)
    var offset = 0
    while (true) {
        // Read at most one byte past the declared size to verify EOF, even if the server lied.
        val limit = minOf(READ_SIZE, size - offset + 1)
        val result = command("IO.read", buildJsonObject {
            put("handle", handle)
            put("size", limit)
        })
        val data = checkNotNull(result.text("data"))
        val chunk = if (result.text("base64Encoded") == "true") Base64.decode(data) else data.encodeToByteArray()
        verify(chunk.size <= minOf(limit, size - offset))
        chunk.copyInto(content, offset)
        offset += chunk.size
        if (result.getValue("eof").jsonPrimitive.boolean) break
        verify(chunk.isNotEmpty())
    }
    verify(offset == size)
    command("IO.close", buildJsonObject { put("handle", handle) })
    return content
}

private fun CdpPage.prepareTransfer(frame: String, click: String, url: String, upload: BrowserUpload?): String {
    val world = command("Page.createIsolatedWorld", buildJsonObject {
        put("frameId", frame)
        put("worldName", WORLD)
    })
    command("Runtime.addBinding", buildJsonObject {
        put("name", BINDING)
        put("executionContextName", WORLD)
    })
    val files = buildJsonArray {
        upload?.files?.forEach { file ->
            addJsonObject {
                put("name", file.name)
                put("data", Base64.encode(file.bytes))
            }
        }
    }
    val id = world.getValue("executionContextId")
    val selector = JsonPrimitive(upload?.selector)
    val result = command("Runtime.evaluate", buildJsonObject {
        put("contextId", id)
        put("expression", "($PREPARE_TRANSFER)(${JsonPrimitive(click)}, ${JsonPrimitive(url)}, $selector, $files)")
        put("returnByValue", true)
    })
    verify(result.getValue("result").jsonObject.text("value") == "true")
    return id.jsonPrimitive.content
}

// Fetch interception applies to this page only. Reject other browsing contexts before
// assigning bytes and recheck the original controls after user code runs.
private const val PREPARE_TRANSFER = """
    (click, url, selector, files) => {
        if (location.origin !== new URL(url).origin || typeof $BINDING !== "function") return false;
        const submit = document.querySelector(click);
        function staysHere(element) {
            const target = element.getAttribute('target') ?? document.querySelector('base[target]')?.target;
            return !target || target.toLowerCase() === '_self';
        }
        function currentControl() {
            return submit?.isConnected && submit === document.querySelector(click);
        }
        // Recheck at dispatch time, before the default navigation. The isolated world
        // does not expose the approval signal to scripts in the main world.
        function guard(type, valid) {
            function check(event) {
                if (event.isTrusted && !event.defaultPrevented && valid(event)) return true;
                event.preventDefault();
                event.stopImmediatePropagation();
                $BINDING("rejected");
                return false;
            }
            window.addEventListener(type, check, true);
            window.addEventListener(type, event => {
                if (check(event) && (type === 'submit' || !selector)) $BINDING("approved");
            });
        }
        if (!selector) {
            const validLink = () => currentControl() && submit instanceof HTMLAnchorElement && staysHere(submit) &&
                !submit.hasAttribute('download') && submit.href === url;
            guard('click', event => validLink() && submit.contains(event.target));
            return validLink();
        }

        const input = document.querySelector(selector);
        const form = input?.form;
        const name = input?.name;
        function validForm() {
            return form && name && currentControl() && input.isConnected && input.form === form &&
                document.querySelector(selector) === input && input.name === name && input.type === 'file' &&
                !input.matches(':disabled') && (files.length === 1 || input.multiple) &&
                submit.form === form && submit.type === 'submit' && !submit.matches(':disabled') &&
                form.action === url && form.method === 'post' && form.enctype === 'multipart/form-data' &&
                staysHere(form) &&
                !['formaction', 'formmethod', 'formenctype', 'formtarget'].some(a => submit.hasAttribute(a));
        }
        if (!validForm()) return false;
        const list = new DataTransfer();
        for (const {name, data} of files) {
            const bytes = Uint8Array.from(atob(data), c => c.charCodeAt(0));
            list.items.add(new File([bytes], name, {type: 'application/octet-stream'}));
        }
        input.files = list.files;
        const assigned = Array.from(input.files);
        for (const type of ['input', 'change']) input.dispatchEvent(new Event(type, {bubbles: true}));
        const validUpload = () => validForm() && assigned.length === files.length &&
            input.files.length === files.length && assigned.every((file, i) => file === input.files[i]);
        guard('click', event => validUpload() && submit.contains(event.target));
        guard('submit', event => validUpload() && event.target === form && event.submitter === submit);
        return validUpload();
    }
"""

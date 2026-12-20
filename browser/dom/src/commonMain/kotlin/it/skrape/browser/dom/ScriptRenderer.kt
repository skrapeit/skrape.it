package it.skrape.browser.dom

import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserStep

/** A renderer owns one isolated document per call and must honour coroutine cancellation. */
public fun interface ScriptRenderer {
    /**
     * Run [steps] in order. A navigation ends this document. The backend loads its destination
     * and resumes with the unconsumed steps. Only use [services] during this call, sequentially.
     */
    public suspend fun render(
        url: String,
        html: String,
        steps: List<BrowserStep>,
        services: DocumentServices,
    ): RenderedDocument
}

/** Access to session state for the current document. No raw proxy credentials or client handles. */
public interface DocumentServices {
    /**
     * Load an absolute HTTP(S) URL. Invalid or denied initial URLs return null. By default,
     * non-2xx responses return null and a denied redirect aborts rendering. Browser mode
     * returns readable HTTP error bodies and null on a policy denial, including redirects.
     * Browser-mode transports can report unavailable resources with status zero.
     * Thrown transport failures and exhausted session limits abort rendering.
     */
    public suspend fun resource(url: String): String?

    /** Cookies visible to scripts on this document. */
    public fun cookies(): String

    /** Apply one document.cookie assignment, ignoring invalid values. */
    public fun setCookie(value: String)
}

/** The serialized DOM, its current URL and, for a full navigation, a continuation. */
public class RenderedDocument(
    public val html: String,
    public val url: String,
    public val navigation: ScriptNavigation? = null,
    scriptErrors: List<String> = emptyList(),
) {
    /** Diagnostics captured while evaluating page scripts, in evaluation order. */
    public val scriptErrors: List<String> = scriptErrors.toList()
}

/** Resume a GET after [completedSteps] actions. Only browser mode allows a change of origin. */
public class ScriptNavigation(public val destination: String, public val completedSteps: Int)

internal fun requireBrowser(condition: Boolean, reason: String) {
    if (!condition) throw BrowserFailure(reason)
}

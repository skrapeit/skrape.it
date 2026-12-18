package it.skrape.browser.scripted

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
    /** Load an absolute HTTP(S) URL. A denied or unavailable resource returns null. */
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
    public val scriptErrors: List<String> = emptyList(),
)

/** Resume after the action that initiated a same-origin GET navigation. */
public class ScriptNavigation(public val destination: String, public val completedSteps: Int)

internal fun requireBrowser(condition: Boolean, reason: String) {
    if (!condition) throw BrowserFailure(reason)
}

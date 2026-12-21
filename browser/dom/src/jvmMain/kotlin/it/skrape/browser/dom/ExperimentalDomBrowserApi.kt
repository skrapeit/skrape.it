package it.skrape.browser.dom

/**
 * Marks JVM APIs for visual previews, layout measurements and frame scheduling.
 * Opt in on the code that consumes these features. Regular scraping and DOM snapshots are stable.
 */
@RequiresOptIn(
    level = RequiresOptIn.Level.WARNING,
    message = "DOM preview, layout and animation APIs are experimental and may change between releases.",
)
@MustBeDocumented
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.CLASS, AnnotationTarget.FUNCTION)
public annotation class ExperimentalDomBrowserApi

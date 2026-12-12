package it.skrape.browser

@OptIn(ExperimentalMultiplatform::class)
@OptionalExpectation
@Target(AnnotationTarget.VALUE_PARAMETER)
@Retention(AnnotationRetention.BINARY)
internal expect annotation class Language(val value: String, val prefix: String = "", val suffix: String = "")

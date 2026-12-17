package it.skrape.internal.parser.exception

/**
 * Validation exceptions, as thrown by the methods in `Validate`.
 */
internal class ValidationException(msg: String?) : IllegalArgumentException(msg)

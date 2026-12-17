package it.skrape.internal.parser.helper

import it.skrape.internal.parser.exception.ValidationException

/**
 * Validators to check that method arguments meet expectations.
 */
internal object Validate {
    /**
     * Validates that the value is true
     * @param value object to test
     * @throws it.skrape.internal.parser.exception.ValidationException if the object is not true
     */
    fun isTrue(value: Boolean) {
        if (!value) throw ValidationException("Must be true")
    }

    /**
     * Validates that the value is true
     * @param value object to test
     * @param msg message to include in the Exception if validation fails
     * @throws it.skrape.internal.parser.exception.ValidationException if the object is not true
     */
    fun isTrue(value: Boolean, msg: String?) {
        if (!value) throw ValidationException(msg)
    }

    /**
     * Validates that the value is false
     * @param value object to test
     * @throws it.skrape.internal.parser.exception.ValidationException if the object is not false
     */
    fun isFalse(value: Boolean) {
        if (value) throw ValidationException("Must be false")
    }

    /**
     * Validates that the value is false
     * @param value object to test
     * @param msg message to include in the Exception if validation fails
     * @throws it.skrape.internal.parser.exception.ValidationException if the object is not false
     */
    fun isFalse(value: Boolean, msg: String?) {
        if (value) throw ValidationException(msg)
    }

    /**
     * Validates that the string is not null and is not empty
     * @param string the string to test
     * @throws it.skrape.internal.parser.exception.ValidationException if the string is null or empty
     */
    fun notEmpty(string: String?) {
        if (string.isNullOrEmpty()) throw ValidationException("String must not be empty")
    }

    /**
     * Validates that the string is not null and is not empty
     * @param string the string to test
     * @param msg message to include in the Exception if validation fails
     * @throws it.skrape.internal.parser.exception.ValidationException if the string is null or empty
     */
    fun notEmpty(string: String?, msg: String?) {
        if (string.isNullOrEmpty()) throw ValidationException(msg)
    }

    /**
     * Blow up if we reach an unexpected state.
     * @param msg message to think about
     * @throws IllegalStateException if we reach this state
     */
    fun wtf(msg: String?) {
        throw IllegalStateException(msg)
    }

    /**
     * Cause a failure.
     * @param msg message to output.
     * @throws IllegalStateException if we reach this state
     */
    fun fail(msg: String?) {
        throw ValidationException(msg)
    }
}

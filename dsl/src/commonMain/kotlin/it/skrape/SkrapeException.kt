package it.skrape

/** Operational failures from a selector, HTTP transport or browser. Caller cancellation propagates unchanged. */
public open class SkrapeException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

/** A request or render exhausted its own deadline. A caller's coroutine timeout is cancellation. */
public open class SkrapeTimeoutException(message: String, cause: Throwable? = null) : SkrapeException(message, cause)

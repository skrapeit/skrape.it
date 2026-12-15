package it.skrape.fetcher

/** Implement this interface to use a custom suspending transport with [skrape]. */
public interface Fetcher<T> {
    public suspend fun fetch(request: T): SkrapeResponse

    /** Return fresh mutable request state on every access. */
    public val requestBuilder: T
}

package it.skrape.fetcher

public interface Fetcher<T> {
    public suspend fun fetch(request: T): SkrapeResponse
    public val requestBuilder: T
}

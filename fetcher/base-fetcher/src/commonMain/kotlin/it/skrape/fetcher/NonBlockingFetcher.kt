package it.skrape.fetcher

public interface NonBlockingFetcher<T> {
    public suspend fun fetch(request: T): Result
    public val requestBuilder: T
}

package it.skrape.fetcher

internal actual suspend fun fetchViaProxy(request: Request, proxy: ProxyConfig): SkrapeResponse =
    throw UnsupportedOperationException("The iOS HTTP fetcher does not support request proxies")

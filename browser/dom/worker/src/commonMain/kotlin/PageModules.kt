package it.skrape.script.host

import it.skrape.browser.protocol.Credentials
import it.skrape.browser.protocol.Destination
import it.skrape.browser.protocol.ResourceRequest
import it.skrape.browser.protocol.WorkerWire
import it.skrape.script.port.Script

/** Module identity and import maps live for one document, just like the QuickJS module registry. */
internal class PageModules(private val page: String) {
    private class Module(val url: String, val credentials: Credentials, var loaded: Boolean = false)

    private val modules = mutableMapOf<String, Module>()
    private val imports = mutableMapOf<String, String>()

    fun registerImport(specifier: String, target: String) {
        require(specifier.length in 1..WorkerWire.URL_BYTES && target.length <= WorkerWire.URL_BYTES)
        require(target.isHttpUrl() && imports.size < 512)
        if (specifier !in imports) imports[specifier] = target
    }

    // Inline scripts have distinct referrers even when import.meta.url is identical.
    fun inline(source: String, base: String, credentials: Credentials): Script {
        val name = "inline:${modules.size}"
        modules[name] = Module(base, credentials, loaded = true)
        return Script(source, name, module = true)
    }

    fun baseUrl(name: String): String = modules[name]?.url ?: name.takeIf { it.isHttpUrl() } ?: page

    fun loaded(name: String): Boolean = modules[name]?.loaded == true

    fun registerEntry(url: String, credentials: Credentials) {
        modules[url] = Module(url, credentials, loaded = true)
    }

    fun loadDependency(url: String, load: (String, ResourceRequest) -> String?): String {
        val module = modules.getValue(url)
        val request = ResourceRequest(Destination.MODULE, credentials = module.credentials, dynamic = true)
        val source = load(url, request) ?: error("Module unavailable")
        module.loaded = true
        return source
    }

    fun resolve(specifier: String, referrer: String): String {
        require(specifier.length <= WorkerWire.URL_BYTES)
        val path = when {
            specifier.isHttpUrl() || specifier.startsWith("/") || specifier.startsWith("./") ||
                specifier.startsWith("../") -> resolveUrl(baseUrl(referrer), specifier)
            else -> mappedUrl(specifier)
        }
        require(path.isHttpUrl() && path.length <= WorkerWire.URL_BYTES && path.none { it <= ' ' })
        // Normalization also runs on cache hits. Keep the first loader's credentials.
        if (path !in modules) modules[path] = Module(path, modules[referrer]?.credentials ?: Credentials.SAME_ORIGIN)
        return path
    }

    private fun mappedUrl(specifier: String): String {
        imports[specifier]?.let { return it }
        val prefix = imports.keys.asSequence()
            .filter { it.endsWith('/') && specifier.startsWith(it) }
            .maxByOrNull(String::length) ?: error("Unknown module")
        val target = imports.getValue(prefix)
        val resolved = resolveUrl(target, specifier.removePrefix(prefix))
        require(resolved.startsWith(target)) { "Module escaped prefix" }
        return resolved
    }

    private fun String.isHttpUrl() = startsWith("https://") || startsWith("http://")
}

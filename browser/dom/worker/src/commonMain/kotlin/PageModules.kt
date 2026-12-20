package it.skrape.script.host

import it.skrape.browser.protocol.Credentials
import it.skrape.browser.protocol.Destination
import it.skrape.browser.protocol.ResourceRequest
import it.skrape.browser.protocol.WorkerWire
import it.skrape.script.port.Script

/** Module identity and import maps live for one document, just like the QuickJS module registry. */
internal class PageModules(private val page: String) {
    private class Module(val url: String, val credentials: Credentials) {
        var pending: String? = null
        var succeeded: Boolean? = null
    }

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
        modules[name] = Module(base, credentials)
        return Script(source, name, module = true)
    }

    // QuickJS requests import.meta.url only after compiling the module. Fetching
    // source alone must not make a failed dependency look like a cache hit.
    fun compiled(name: String): String {
        val module = modules.getValue(name)
        module.succeeded = true
        return module.url
    }

    fun registered(url: String): Boolean = url in modules

    fun succeeded(url: String): Boolean = modules.getValue(url).succeeded == true

    fun registerEntry(url: String, credentials: Credentials, source: String) {
        modules[url] = Module(url, credentials).apply { pending = source }
    }

    fun evaluate(script: Script, run: (Script) -> Boolean): Boolean {
        val module = modules.getValue(script.name)
        module.succeeded?.let { return it }
        module.pending = null
        val success = run(script)
        module.succeeded = success
        return success
    }

    fun loadDependency(url: String, load: (String, ResourceRequest) -> String?): String {
        val module = modules.getValue(url)
        // The parser can queue a second entry before an earlier script imports it.
        val request = ResourceRequest(Destination.MODULE, credentials = module.credentials, dynamic = true)
        val source = module.pending ?: load(url, request)
        module.pending = null
        module.succeeded = false
        return source ?: error("Module unavailable")
    }

    fun resolve(specifier: String, referrer: String): String {
        require(specifier.length <= WorkerWire.URL_BYTES)
        val base = modules[referrer]?.url ?: referrer.takeIf { it.isHttpUrl() } ?: page
        val path = when {
            specifier.isHttpUrl() || specifier.startsWith("/") || specifier.startsWith("./") ||
                specifier.startsWith("../") -> resolveUrl(base, specifier)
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

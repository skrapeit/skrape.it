package it.skrape.script.host

import it.skrape.browser.protocol.Credentials
import it.skrape.browser.protocol.Destination
import it.skrape.browser.protocol.ResourceRequest
import it.skrape.browser.protocol.WorkerWire
import it.skrape.script.port.Resource
import it.skrape.script.port.Script

/** Module identity and import maps live for one document, just like the QuickJS module registry. */
internal class PageModules(private val page: String) {
    // The request URL remains the registry key even when the response changes the referrer.
    private class Module(var baseUrl: String, val credentials: Credentials) {
        var pending: String? = null
        var succeeded: Boolean? = null
    }

    private val modules = mutableMapOf<String, Module>()
    private val imports = ImportTable()
    private val scopes = mutableMapOf<String, ImportTable>()
    private var orderedScopes: List<String>? = null
    private var mappings = 0

    // A map is parsed synchronously. Each table uses the base URL at the time of registration.
    private var active = imports
    private var mapBase = page

    fun selectScope(base: String, scope: String) {
        mapBase = base
        active = if (scope.isEmpty()) imports else {
            val url = validatedAddress(resolveUrl(base, scope))
            require(url.length <= WorkerWire.URL_BYTES)
            scopes.getOrPut(url) {
                require(scopes.size < 128)
                orderedScopes = null
                ImportTable()
            }
        }
    }

    fun registerImport(specifier: String, target: String) {
        require(specifier.length in 1..WorkerWire.URL_BYTES && target.length <= WorkerWire.URL_BYTES)
        val key = normalize(mapBase, specifier) ?: specifier
        if (key in active.entries) return
        require(mappings < 512)
        val address = try {
            normalize(mapBase, target)
        } catch (_: IllegalArgumentException) {
            null
        }
        active.entries[key] = address?.takeIf { !key.endsWith('/') || it.endsWith('/') }
        mappings++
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
        return module.baseUrl
    }

    fun registered(url: String): Boolean = url in modules

    fun succeeded(url: String): Boolean = modules.getValue(url).succeeded == true

    fun registerEntry(url: String, credentials: Credentials, source: Resource.Text) {
        modules[url] = Module(source.responseUrl ?: url, credentials).apply { pending = source.body }
    }

    fun evaluate(script: Script, run: (Script) -> Boolean): Boolean {
        val module = modules.getValue(script.name)
        module.succeeded?.let { return it }
        module.pending = null
        val success = run(script)
        module.succeeded = success
        return success
    }

    fun loadDependency(url: String, load: (String, ResourceRequest) -> Resource.Text?): String {
        val module = modules.getValue(url)
        // The parser can queue a second entry before an earlier script imports it.
        val request = ResourceRequest(Destination.MODULE, credentials = module.credentials, dynamic = true)
        check(module.succeeded != false) { "Module unavailable" }
        val pending = module.pending
        module.pending = null
        module.succeeded = false
        if (pending != null) return pending
        val source = load(url, request) ?: error("Module unavailable")
        module.baseUrl = source.responseUrl ?: url
        return source.body
    }

    fun resolve(specifier: String, referrer: String): String {
        require(specifier.length <= WorkerWire.URL_BYTES)
        val referrerModule = modules[referrer]
        val base = referrerModule?.baseUrl ?: referrer.takeIf { it.isHttpUrl() } ?: page
        val url = normalize(base, specifier)
        val key = url ?: specifier
        val path = scoped(base, key) ?: imports.lookup(key) ?: url ?: error("Unknown module")
        require(path.length <= WorkerWire.URL_BYTES)
        if (path !in modules) modules[path] = Module(path, referrerModule?.credentials ?: Credentials.SAME_ORIGIN)
        return path
    }

    private fun scoped(base: String, key: String): String? {
        if (scopes.isEmpty()) return null
        val prefixes = orderedScopes ?: scopes.keys.sortedByDescending(String::length).also { orderedScopes = it }
        for (prefix in prefixes) {
            if (base == prefix || prefix.endsWith('/') && base.startsWith(prefix)) {
                scopes.getValue(prefix).lookup(key)?.let { return it }
            }
        }
        return null
    }

    private fun normalize(base: String, name: String): String? {
        if (!name.isHttpUrl() && !name.startsWith("/") && !name.startsWith("./") && !name.startsWith("../")) return null
        return validatedAddress(resolveUrl(base, name))
    }

    private fun String.isHttpUrl() = startsWith("https://") || startsWith("http://")

    private class ImportTable {
        val entries = mutableMapOf<String, String?>()

        fun lookup(key: String): String? {
            if (entries.isEmpty()) return null
            if (key in entries) return entries[key] ?: error("Blocked import")
            val prefix = entries.keys.asSequence()
                .filter { it.endsWith('/') && key.startsWith(it) }
                .maxByOrNull(String::length)
                ?: return null
            val target = entries[prefix] ?: error("Blocked import")
            val suffix = key.drop(prefix.length)
            // Treat encoded dot segments like literal ones before checking the package boundary.
            val resolved = resolveUrl(target, suffix.normalizeDots())
            require(resolved.startsWith(target)) { "Module escaped prefix" }
            return validatedAddress(resolved)
        }

        private fun String.normalizeDots(): String {
            if (!contains("%2e", ignoreCase = true)) return this
            val path = substringBefore('?').substringBefore('#')
            val normalized = path.split('/').joinToString("/") { segment ->
                when (val decoded = segment.replace("%2e", ".", ignoreCase = true)) {
                    ".", ".." -> decoded
                    else -> segment
                }
            }
            return normalized + substring(path.length)
        }
    }
}

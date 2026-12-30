package it.skrape.verification

import kotlinx.serialization.json.*

private const val KTOR = "io.ktor"
private const val KOTLIN = "org.jetbrains.kotlin"
private const val KOTLINX = "org.jetbrains.kotlinx"
private val shared = setOf(KTOR to "ktor-http", KOTLINX to "kotlinx-coroutines-core")
private val contracts = mapOf(
    BASE to shared + setOf(GROUP to DSL, KOTLINX to "kotlinx-serialization-json"),
    ASYNC to setOf(GROUP to BASE, KTOR to "ktor-client-core", KTOR to "ktor-client-engine-defaults"),
    BROWSER to shared + setOf(GROUP to BASE, GROUP to PARSER, GROUP to DSL, KOTLINX to "kotlinx-serialization-json"),
    "$BROWSER-dom" to shared + (GROUP to BROWSER),
)
private val independent = setOf("$BROWSER-cdp", "$BROWSER-lightpanda", "$BROWSER-moli", "$BROWSER-dom", BLOOD)

internal class Dependencies(private val module: String, private val target: String, private val version: String) {
    private val suffix = if (target.isEmpty()) "" else "-$target"
    private val artifact = module + suffix
    private val native = target == "iosarm64" || target == "iossimulatorarm64" || target in desktop
    private val clients = when (module) {
        ASYNC, "skrapeit-extension-ktor" -> setOf("ktor-client-core")
        else -> emptySet()
    }
    private val implementation = when (module) {
        ASYNC -> setOf("ktor-client-engine-defaults")
        in contracts -> setOf("ktor-http")
        else -> emptySet()
    }

    fun verify(pom: List<Dependency>, variants: List<JsonObject>) {
        verifyKtorPom(pom)
        verifyDirect("POM", pom, isPom = true)
        val local = variants.filterNot { "available-at" in it }
        check(local.any { !it.isSources() }) { "No published binary variant for $artifact" }
        for (variant in local) {
            val name = variant.string("name")
            val dependencies = variant["dependencies"]?.jsonArray.orEmpty().map { it.jsonObject.dependency() }
            verifyDirect(name, dependencies, isPom = false, sources = variant.isSources())
            if (!variant.isSources()) verifyKtorVariant(variant, dependencies)
        }
    }

    private fun verifyDirect(label: String, deps: List<Dependency>, isPom: Boolean, sources: Boolean = false) {
        check(deps.none { it.coordinates.group == GROUP && it.coordinates.module == BLOOD }) {
            "$artifact $label pulls in the optional Blood Browser adapter"
        }
        if (module in independent) {
            check(deps.none { it.coordinates.group == "com.microsoft.playwright" }) { "$artifact requires Playwright" }
        }
        if (module in contracts && (target.isEmpty() || target in desktop)) {
            verifyContracts(label, deps, isPom, sources)
        }
        if (module in standaloneApi) verifyStandalone(label, deps, isPom, sources)
        if (module !in core) return
        for ((coordinates) in deps) {
            val (group, name) = coordinates
            val optional = group == GROUP && (name.startsWith(MATCHERS) || name.startsWith(MARKDOWN))
            val html = group == "org.jetbrains.kotlinx" && name.startsWith("kotlinx-html")
            check(!optional && !html) { "$artifact $label pulls in $coordinates" }
        }
    }

    private fun verifyContracts(label: String, deps: List<Dependency>, isPom: Boolean, sources: Boolean) {
        val platform = if (isPom) suffix else ""
        val scope = if (isPom && target.isEmpty()) "runtime" else "compile"
        val direct = contracts.getValue(module)
        val required = if (module == "$BROWSER-dom" && version == "0.0.0-native-contracts") {
            direct + ("com.squareup.okio" to "okio")
        } else direct
        val expected = if (sources) emptySet() else required.map { (group, name) ->
            group to (name + platform)
        }.toSet()
        val actual = deps.filterNot { it.coordinates.isStdlib() }
        val names = actual.map { it.coordinates.group to it.coordinates.module }
        check(names.size == expected.size && names.toSet() == expected) {
            "$artifact $label expected $expected, found $actual"
        }
        for ((coordinates, declaredScope) in actual) {
            check(declaredScope == scope && coordinates.version.isNotBlank()) {
                "$artifact $label invalid $coordinates or scope $declaredScope"
            }
            if (coordinates.group == GROUP) check(coordinates.version == version) {
                "$artifact $label expected $version, found $coordinates"
            }
        }
    }

    private fun verifyStandalone(label: String, deps: List<Dependency>, isPom: Boolean, sources: Boolean) {
        // Gradle selects the platform from the root module. Maven requires the target-specific artifact.
        val dependency = standaloneApi.getValue(module)
        val expected = if (dependency != null && !sources) {
            val name = if (isPom) dependency + suffix else dependency
            val scope = if (isPom && target.isEmpty()) "runtime" else "compile"
            listOf(Dependency(Coordinates(GROUP, name, version), scope))
        } else {
            emptyList()
        }
        val actual = deps.filterNot { it.coordinates.isStdlib() }
        check(actual == expected) { "$artifact $label expected $expected, found $actual" }
    }

    private fun Coordinates.isStdlib(): Boolean {
        val platform = if (target == "js" || target.startsWith("wasm-")) suffix else ""
        return group == KOTLIN && (module == "kotlin-stdlib" || module == "kotlin-stdlib$platform")
    }

    private fun verifyKtorVariant(variant: JsonObject, dependencies: List<Dependency>) {
        val usage = variant.getValue("attributes").jsonObject["org.gradle.usage"]?.jsonPrimitive?.content.orEmpty()
        val expected = if (usage.endsWith("-api") && !native) clients else clients + implementation
        val actual = dependencies.map { it.coordinates }.filter { it.group == KTOR }.map { it.module }.toSet()
        check(expected == actual) { "$artifact ${variant.string("name")} expected Ktor $expected, found $actual" }
    }

    private fun verifyKtorPom(pom: List<Dependency>) {
        val platform = if (target == "android" || module == "skrapeit-extension-ktor") "-jvm" else suffix
        val aggregate = target.isEmpty() && module != "skrapeit-extension-ktor"
        val expected = (clients + implementation).associate {
            val compile = native || it in clients && !aggregate
            it + platform to if (compile) "compile" else "runtime"
        }
        val actual = pom.filter { it.coordinates.group == KTOR }.associate { it.coordinates.module to it.scope }
        check(expected == actual) { "$artifact POM expected Ktor $expected, found $actual" }
    }
}

private fun JsonObject.isSources() = "sources" in string("name").lowercase()

private fun JsonObject.dependency(): Dependency {
    val version = get("version")?.jsonObject?.get("requires")?.jsonPrimitive?.content.orEmpty()
    return Dependency(Coordinates(string("group"), string("module"), version))
}

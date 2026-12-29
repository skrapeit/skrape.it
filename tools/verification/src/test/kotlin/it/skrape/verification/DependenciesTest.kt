package it.skrape.verification

import kotlinx.serialization.json.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import strikt.api.expectCatching
import strikt.assertions.isFailure
import strikt.assertions.isSuccess
import java.io.File

internal class DependenciesTest {
    private val verifier = Dependencies(PARSER, "jvm", "1.0")
    private val pom = Dependency(Coordinates(GROUP, "$DSL-jvm", "1.0"))
    private val api = variant("api")
    private val runtime = variant("runtime")

    @Test
    fun `Gradle selects the DSL platform while Maven uses the JVM coordinate`() {
        expectCatching { verifier.verify(listOf(pom), listOf(api, runtime)) }.isSuccess()
    }

    @Test
    fun `a valid Gradle module cannot hide a missing or misdirected POM dependency`() {
        for (deps in listOf(
            emptyList(),
            listOf(pom.copy(coordinates = pom.coordinates.copy(module = "$DSL-js"))),
            listOf(pom.copy(coordinates = pom.coordinates.copy(module = DSL))),
            listOf(pom.copy(coordinates = pom.coordinates.copy(version = "0.9"))),
            listOf(pom.copy(scope = "runtime")),
            listOf(pom, pom),
        )) {
            expectCatching { verifier.verify(deps, listOf(api, runtime)) }.isFailure()
        }
    }

    @Test
    fun `every Gradle binary variant must depend directly on the same DSL release`() {
        for (invalid in listOf(
            variant("runtime", module = "$DSL-jvm"),
            variant("runtime", version = "0.9"),
            variant("runtime", version = ""),
            variant("runtime", group = "other"),
            variant("runtime", module = "skrapeit-fetcher-base"),
            JsonObject(runtime - "dependencies"),
        )) {
            expectCatching { verifier.verify(listOf(pom), listOf(api, invalid)) }.isFailure()
        }
    }

    @Test
    fun `Ktor is a runtime dependency on Android but exported on iOS`(@TempDir dir: File) {
        val android = Dependencies("$BROWSER-dom", "android", "1.0")
        val ios = Dependencies("$BROWSER-dom", "iosarm64", "1.0")
        val file = dir.resolve("dom.pom")
        fun dependencies(target: String, platform: String, scope: String? = null) = with(file) {
            val artifact = "$BROWSER-dom-$target"
            writeText("""
                <project>
                  <groupId>$GROUP</groupId><artifactId>$artifact</artifactId><version>1.0</version>
                  <url>https://github.com/skrapeit/skrape.it/tree/master/docs/2.0</url>
                  <dependencies><dependency>
                    <groupId>io.ktor</groupId><artifactId>ktor-http-$platform</artifactId><version>3</version>
                    ${scope?.let { "<scope>$it</scope>" }.orEmpty()}
                  </dependency></dependencies>
                </project>
            """.trimIndent())
            readPom(Coordinates(GROUP, artifact, "1.0"))
        }
        val androidPom = dependencies("android", "jvm", "runtime")
        val iosPom = dependencies("iosarm64", "iosarm64")
        val withKtor = variant("api", module = "ktor-http", group = "io.ktor")
        val withoutKtor = JsonObject(api - "dependencies")
        val ktorRuntime = variant("runtime", module = "ktor-http", group = "io.ktor")
        expectCatching { android.verify(androidPom, listOf(withoutKtor, ktorRuntime)) }.isSuccess()
        expectCatching { android.verify(androidPom, listOf(withKtor, ktorRuntime)) }.isFailure()
        expectCatching { ios.verify(iosPom, listOf(withKtor)) }.isSuccess()
        expectCatching { ios.verify(iosPom, listOf(withoutKtor)) }.isFailure()
    }

    @Test
    fun `desktop DOM publications require the matching browser and no engine or bundled worker`() {
        val dependencies = listOf(
            Coordinates(GROUP, BROWSER, "1.0"),
            Coordinates("io.ktor", "ktor-http", "3"),
            Coordinates("org.jetbrains.kotlinx", "kotlinx-coroutines-core", "1"),
        )
        fun binary(entries: List<Coordinates>) = buildJsonObject {
            put("name", "api")
            putJsonObject("attributes") { put("org.gradle.usage", "kotlin-api") }
            putJsonArray("dependencies") {
                for ((group, module, version) in entries) addJsonObject {
                    put("group", group)
                    put("module", module)
                    putJsonObject("version") { put("requires", version) }
                }
            }
        }
        val metadata = listOf(binary(dependencies))
        for (target in desktop) {
            val dom = Dependencies("$BROWSER-dom", target, "1.0")
            val pom = dependencies.map { Dependency(it.copy(module = "${it.module}-$target")) }
            expectCatching { dom.verify(pom, metadata) }.isSuccess()
            val oldBrowser = pom.first().coordinates.copy(version = "0.9")
            expectCatching { dom.verify(pom.drop(1) + Dependency(oldBrowser), metadata) }.isFailure()
            val worker = Coordinates(GROUP, "quickjs-ng-kt", "1")
            expectCatching { dom.verify(pom + Dependency(worker), metadata) }.isFailure()
            val extra = listOf(binary(dependencies + worker))
            expectCatching { dom.verify(pom, extra) }.isFailure()
            val missing = listOf(binary(dependencies.drop(1)))
            expectCatching { dom.verify(pom, missing) }.isFailure()
            val engine = Coordinates("io.ktor", "ktor-client-curl", "3")
            expectCatching { dom.verify(pom, listOf(binary(dependencies + engine))) }.isFailure()
        }
    }

    @Test
    fun `parser metadata needs a binary variant and exposes the DSL only at runtime in the root POM`() {
        val parser = Dependencies(PARSER, "", "1.0")
        val metadata = Dependency(Coordinates(GROUP, DSL, "1.0"), "runtime")
        val sources = JsonObject(variant("sources") - "dependencies")
        expectCatching { parser.verify(listOf(metadata), listOf(api, sources)) }.isSuccess()
        expectCatching { parser.verify(listOf(metadata), listOf(sources)) }.isFailure()
        expectCatching { parser.verify(listOf(metadata.copy(scope = "compile")), listOf(api)) }.isFailure()
    }

    @Test
    fun `Markdown exports just the matching parser platform`() {
        val markdown = Dependencies(MARKDOWN, "jvm", "1.0")
        val parser = Dependency(Coordinates(GROUP, "$PARSER-jvm", "1.0"))
        val parserApi = variant("api", module = PARSER)
        val metadata = listOf(parserApi, variant("runtime", module = PARSER))
        expectCatching { markdown.verify(listOf(parser), metadata) }.isSuccess()
        expectCatching { markdown.verify(listOf(parser, pom), metadata) }.isFailure()
        val fetcher = variant("runtime", module = BASE)
        expectCatching { markdown.verify(listOf(parser), listOf(parserApi, fetcher)) }.isFailure()
    }

    @Test
    fun `Markdown stays out of the aggregate and its assertions dependency`() {
        val markdown = Dependency(Coordinates(GROUP, "$MARKDOWN-jvm", "1.0"))
        val clean = JsonObject(api - "dependencies")
        for (module in listOf("skrapeit", "skrapeit-assertions")) {
            val consumer = Dependencies(module, "jvm", "1.0")
            expectCatching { consumer.verify(emptyList(), listOf(clean)) }.isSuccess()
            expectCatching { consumer.verify(listOf(markdown), listOf(clean)) }.isFailure()
            val markdownRuntime = variant("runtime", module = MARKDOWN)
            expectCatching { consumer.verify(emptyList(), listOf(clean, markdownRuntime)) }.isFailure()
        }
    }

    @Test
    fun `the optional Blood Browser adapter stays out of the core and DOM dependency graphs`() {
        val blood = Dependency(Coordinates(GROUP, BLOOD, "1.0"))
        val clean = JsonObject(api - "dependencies")
        for (module in listOf("skrapeit", BROWSER, "$BROWSER-dom", "$BROWSER-cdp")) {
            val consumer = Dependencies(module, "jvm", "1.0")
            expectCatching { consumer.verify(listOf(blood), listOf(clean)) }.isFailure()
            val runtime = variant("runtime", module = BLOOD)
            expectCatching { consumer.verify(emptyList(), listOf(clean, runtime)) }.isFailure()
        }
    }

    @Test
    fun `the DSL may not depend on the parser`() {
        val dsl = Dependencies(DSL, "jvm", "1.0")
        expectCatching { dsl.verify(emptyList(), listOf(variant("api", module = PARSER))) }.isFailure()
    }

    private fun variant(name: String, module: String = DSL, version: String = "1.0", group: String = GROUP) =
        buildJsonObject {
            put("name", name)
            putJsonObject("attributes") { put("org.gradle.usage", "java-$name") }
            putJsonArray("dependencies") {
                addJsonObject {
                    put("group", group)
                    put("module", module)
                    putJsonObject("version") { put("requires", version) }
                }
            }
        }
}

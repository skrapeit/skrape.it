package it.skrape.verification

import kotlinx.serialization.json.*
import org.junit.jupiter.api.Test
import strikt.api.expectCatching
import strikt.assertions.isFailure
import strikt.assertions.isSuccess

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

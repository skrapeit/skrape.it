package it.skrape.verification

import java.io.File
import java.util.zip.ZipFile
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfSystemProperty
import strikt.api.expectThat
import strikt.api.expectThrows
import strikt.assertions.contains
import strikt.assertions.isEqualTo
import strikt.assertions.isNotNull
import strikt.assertions.message

@EnabledIfSystemProperty(named = "stagedVersion", matches = ".+")
internal class PublicationTest {
    @Test
    fun `the published HTTP client carries the ws pin outside the build that produced it`() {
        val version = System.getProperty("stagedVersion")
        val artifact = "$ASYNC-js"
        val path = "it/skrape/$artifact/$version/$artifact-$version.klib"
        val klib = File(System.getProperty("stagedRepository"), path)
        val manifest = ZipFile(klib).use { archive ->
            val entry = checkNotNull(archive.getEntry("package.json")) { "Missing npm manifest in $klib" }
            archive.getInputStream(entry).bufferedReader().use { Json.parseToJsonElement(it.readText()).jsonObject }
        }
        val ws = manifest.getValue("dependencies").jsonObject.getValue("ws").jsonPrimitive.content
        expectThat(ws).isEqualTo(System.getProperty("expectedWsVersion"))
    }

    @Test
    fun `the staged release cannot stand in for the desktop contracts repository`() {
        val path = System.getProperty("stagedRepository")
        val version = System.getProperty("stagedVersion")
        verifyPublications(path, version, nativeContracts = false)

        // The parser already has desktop variants. The first missing redirects must be at the HTTP boundary.
        expectThrows<IllegalStateException> {
            verifyPublications(path, version, nativeContracts = true)
        }.message.isNotNull().contains("Unexpected redirects for $BASE:")
    }
}

package it.skrape.verification

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfSystemProperty
import strikt.api.expectThrows
import strikt.assertions.contains
import strikt.assertions.isNotNull
import strikt.assertions.message

@EnabledIfSystemProperty(named = "stagedVersion", matches = ".+")
internal class PublicationTest {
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

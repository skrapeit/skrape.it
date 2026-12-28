package it.skrape.cli

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class JobTest {
    private val job = examples.getValue("job.json")

    @Test
    fun keepsInputOrderAndAcceptsSchemaIntegerVersions() {
        val parsed = Job.parse(job.replace(": 1,", ": 1.0e0,"))
        assertEquals("saved-offers", parsed.id)
        assertEquals(listOf("A", "D", "M"), parsed.sources.map { it.id })
        assertEquals(listOf("a.html", "d.html", "missing.html"), parsed.sources.map { it.file })
        assertEquals(setOf("offer.json"), parsed.sources.map { it.recipe }.toSet())
    }

    private fun rejects(text: String, pointer: String, code: PreflightCode = PreflightCode.INVALID_INPUT) {
        val error = assertFailsWith<DefinitionException> { Job.parse(text) }
        assertEquals(code, error.code)
        assertEquals(pointer, error.pointer)
    }

    @Test
    fun rejectsUnsupportedCapabilitiesAndRepeatedNames() {
        rejects(job.replace(": 1,", ": 2,"), "/jobVersion", PreflightCode.UNSUPPORTED_VERSION)
        rejects(job.replace("\"D\"", "\"A\""), "/sources/1/id", PreflightCode.DUPLICATE_ID)
        rejects(job.replace("\"file\"", "\"input\""), "/sources/0/input", PreflightCode.CAPABILITY_UNAVAILABLE)
        rejects(job.replace("\"file\"", "\"input\":\"Page\",\"file\""), "/sources/0")
        rejects(job.replace("\"file\"", "\"plan\":\"Plan\",\"file\""), "/sources/0")
        rejects(job.replace("\"file\"", "\"\\u0066ile\":\"secret\",\"file\""), "")
        rejects(job.replace("\"file\"", "\"script\":\"secret\",\"file\""), "/sources/0")
    }

    @Test
    fun restrictsJobReferencesToSimpleLocalNamesAndLimitsSources() {
        for (invalid in listOf("../secret", "..", "a.html/2", "a b", "a".repeat(65), "A\\n")) {
            rejects(job.replace("a.html", invalid), "/sources/0/file")
            rejects(job.replace("offer.json", invalid), "/sources/0/recipe")
        }
        for (count in listOf(0, 65)) {
            val sources = List(count) { """{"id":"s$it","recipe":"r","file":"a"}""" }
            rejects("""{"jobVersion":1,"id":"j","sources":$sources}""", "/sources")
        }
    }
}

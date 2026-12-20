package it.skrape.conformance

import it.skrape.internal.parser.*
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipFile

private const val FIXTURE_FILES = 76
private const val TOKEN_CASES = 6824
private const val TOKEN_RUNS = 7046
private const val XML_RUNS = 4
private const val STATIC_TREES = 1959
private const val SCRIPTING_TREES = 1939
private const val HOST_TREES = 6
internal const val ERROR_LIMIT = 10_000

@Tag("parser-conformance")
internal class ParserConformanceTest {
    @Test
    fun pinnedTokenizerAndTreeCases() = verifyCorpus()
}

private fun verifyCorpus() {
    val tokens = mutableListOf<TokenCase>()
    val trees = mutableListOf<TreeCase>()
    readFixtures { suite, name, data ->
        when (suite) {
            "tokenizer" -> tokens += tokenCases(name, data)
            "wpt" -> trees += treeCases(name, data)
            else -> error("Unknown suite $suite")
        }
    }
    check(tokens.map { it.source }.distinct().size == TOKEN_CASES)
    check(tokens.map { it.id }.distinct().size == tokens.size)
    check(trees.map { it.id }.distinct().size == trees.size)
    verify("HTML tokenizer", tokens.filterNot { it.xml }, TOKEN_RUNS) { it.verify() }
    verify("XML conversion", tokens.filter { it.xml }, XML_RUNS) { it.verify() }
    check(trees.groupingBy { it.mode }.eachCount() == mapOf("on" to 14, "off" to 28, "both" to 1931))
    val (scripts, ordinary) = trees.partition { it.id.startsWith("scripted_") }
    verify("Static trees", trees.filter { it.mode != "on" }, STATIC_TREES) { it.verify(false) }
    verify("Scripting enabled", ordinary.filter { it.mode != "off" }, SCRIPTING_TREES) { it.verify(true) }
    val hashes = scripts.map { digest("SHA-256", it.input.toByteArray()) }
    check(hashes == File("script-inputs.sha256").readLines()) { "Unreviewed script input" }
    verify("Trusted script host", scripts, HOST_TREES) { it.verify(true, host = true) }
}

private fun <T> verify(label: String, cases: List<T>, expected: Int, run: (T) -> Unit) {
    check(cases.size == expected) { "$label has ${cases.size} cases, expected $expected" }
    cases.forEach(run)
    println("$label passed all $expected cases")
}

private fun readFixtures(consume: (String, String, String) -> Unit) {
    val rows = File("suites.tsv").readLines().drop(1).map { it.split('\t') }
    val paths = rows.map { (suite, path) -> "$suite/${path.substringAfterLast('/')}" }
    check(paths.toSet().size == FIXTURE_FILES && paths.size == FIXTURE_FILES)
    ZipFile("inputs/fixtures.zip").use { archive ->
        check(archive.entries().asSequence().map { it.name }.sorted().toList() == paths.sorted())
        for ((path, row) in paths.zip(rows)) {
            val (suite, _, blob, size) = row
            val entry = archive.getEntry(path)
            check(entry.size == size.toLong()) { "Size mismatch in $path" }
            val bytes = archive.getInputStream(entry).use { it.readBytes() }
            val header = "blob ${bytes.size}\u0000".toByteArray()
            check(digest("SHA-1", header + bytes) == blob) { "Changed Git blob $path" }
            consume(suite, path.substringAfter('/'), bytes.decodeToString(throwOnInvalidSequence = true))
        }
    }
}

private fun digest(algorithm: String, bytes: ByteArray): String =
    MessageDigest.getInstance(algorithm).digest(bytes).toHexString()

internal fun compare(id: String, expected: Any, actual: Any) {
    check(actual == expected) { "$id\nExpected $expected\nActual $actual" }
}

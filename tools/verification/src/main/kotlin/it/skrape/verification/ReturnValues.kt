package it.skrape.verification

import java.io.File
import kotlin.io.path.createTempDirectory

private val warning = Regex("""ReturnValues\.kt:(\d+):\d+ Unused return value of '([^']+)'""")

internal fun main(args: Array<String>) {
    val (path, version) = args
    val fixture = File("examples/published-kmp/ReturnValues.kt")
    val expected = fixture.readLines().mapIndexedNotNull { index, line ->
        if ("// unused " in line) index + 1 to line.substringAfter("// unused ").trim() else null
    }.sortedBy { it.first }
    val project = createTempDirectory("skrapeit-return-values-").toFile()
    try {
        for (script in listOf("settings.gradle.kts", "build.gradle.kts")) {
            File("docs/2.0/quickstart", script).copyTo(project.resolve(script))
        }
        fixture.copyTo(project.resolve("src/main/kotlin/ReturnValues.kt"))
        val process = ProcessBuilder(
            "./gradlew", "-p", project.absolutePath, "compileKotlin", "--console=plain", "--no-build-cache",
            "-PskrapeitRepository=${File(path).absolutePath}", "-PskrapeitVersion=$version",
        ).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().use { it.readText() }
        println(output)
        check(process.waitFor() == 0) { "Could not compile ReturnValues.kt" }
        val actual = warning.findAll(output).map {
            val (line, name) = it.destructured
            line.toInt() to name
        }.sortedBy { it.first }.toList()
        check(expected.isNotEmpty() && actual == expected) { "Expected warnings $expected, found $actual" }
    } finally {
        project.deleteRecursively()
    }
}

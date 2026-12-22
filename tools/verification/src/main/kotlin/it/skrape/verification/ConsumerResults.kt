package it.skrape.verification

import java.io.File

private val consumer = File("examples/published-kmp")
private val apple = listOf("iosSimulatorArm64Test", "macosArm64Test", "wasmJsNodeTest", "wasmWasiWasmtimeTest")
private val portable = listOf("jvmTest", "jsNodeTest", "linuxX64Test")
private const val ANDROID_MINIMUM = 4
private const val IOS_MINIMUM = 17
private const val PARSER_MINIMUM = 2
private val minimum = mapOf("jvmTest" to 25, "testAndroidHostTest" to 17, "jsNodeTest" to 19, "jsBrowserTest" to 19)

internal fun main(args: Array<String>) {
    when (val target = args.single()) {
        "android" -> verifyReports(
            File("examples/android/app/build/outputs/androidTest-results/connected/release"),
            ANDROID_MINIMUM,
        )
        "ios" -> {
            verifyReports(consumer.results("iosSimulatorArm64Test"), IOS_MINIMUM)
            apple.forEach { verifyReports(consumer.resolve("parser").results(it), PARSER_MINIMUM) }
        }
        "portable" -> {
            minimum.forEach { (task, count) -> verifyReports(consumer.results(task), count) }
            portable.forEach { verifyReports(consumer.resolve("parser").results(it), PARSER_MINIMUM) }
        }
        else -> error("Unknown consumer target $target")
    }
}

private fun File.results(task: String) = resolve("build/test-results/$task")

internal fun verifyReports(directory: File, minimum: Int) {
    val files = checkNotNull(directory.listFiles()) { "Missing reports in $directory" }
    val reports = files.filter { it.name.startsWith("TEST-") && it.extension == "xml" }.map { it.xmlRoot() }
    val count = reports.sumOf { it.getAttribute("tests").toInt() }
    val problems = listOf("failures", "errors", "skipped").sumOf { key ->
        reports.sumOf { it.getAttribute(key).ifEmpty { "0" }.toInt() }
    }
    check(count >= minimum && problems == 0) {
        "$directory expected at least $minimum passing tests, got $count tests and $problems failures or skips"
    }
    println("$directory passed $count tests")
}

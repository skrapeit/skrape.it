package it.skrape.verification

import org.w3c.dom.Element
import java.io.File

private val consumer = File("examples/published-kmp")
private val parser = consumer.resolve("parser")
private val apple = listOf("iosSimulatorArm64Test", "macosArm64Test", "wasmJsNodeTest", "wasmWasiWasmtimeTest")
private val portable = listOf("jvmTest", "jsNodeTest", "linuxX64Test")
private const val ANDROID_MINIMUM = 4
private val minimum = mapOf("jvmTest" to 25, "testAndroidHostTest" to 18, "jsNodeTest" to 21, "jsBrowserTest" to 21)
private const val IOS_MINIMUM = 18
private val parserCases = setOf(
    "ParserTest.parsesWithoutTheHttpOrBrowserModules",
    "ParserTest.selectsRowsAfterRecoveringAnIncompleteTable",
    "ParserTest.distinguishesRawDomTextFromExplicitBreaks",
    "PublishedTimetableTest.readsASavedStationBoardWithAnUnannouncedPlatform",
)
private val sharedCases = setOf(
    "PublishedDomTest.rendersWithAnInjectedTransportAndRenderer",
    "PublishedDomTest.keepsCookiesAndResumesActionsAfterARedirect",
    "PublishedLibraryTest.usesTheFinalUrlForRelativeLinksAfterRedirects",
    "PublishedRemoteTest.rendersThroughThePublishedRemoteAdapter",
)

private fun requiredCases(task: String): Set<String> = sharedCases + when (task) {
    "jvmTest" -> setOf(
        "PublishedMigrationTest.readsSavedHtmlFromAFileAndAStream",
        "PublishedBrowserTest.rendersWithTheBundledWorker",
        "PublishedOfferWorkflowTest.selectsAVariantOnceAndRechecksItsPublicPageOffline",
    )
    "testAndroidHostTest" -> setOf("PublishedAndroidProxyTest.authenticatesPerRequestThroughThePublishedAndroidVariant")
    "iosSimulatorArm64Test" -> setOf("PublishedHttpIosTest.rejectsAnUnsupportedProxyBeforeFetching")
    "jsNodeTest", "jsBrowserTest" -> setOf(
        "PublishedHttpJsTest.fetchesHtmlFromTheTestServerAndResolvesRelativeLinks",
        "PublishedHttpJsTest.preservesHeadersExposedByFetchAndKeepsConcurrentUrlsSeparate",
    )
    else -> error("Unknown consumer test task $task")
}

internal fun main(args: Array<String>) {
    when (val target = args.single()) {
        "android" -> verifyReports(
            File("examples/android/app/build/outputs/androidTest-results/connected/release"),
            ANDROID_MINIMUM,
        )
        "ios" -> {
            verifyConsumer(consumer.results("iosSimulatorArm64Test"), IOS_MINIMUM)
            apple.forEach { verifyParser(parser.results(it)) }
        }
        "portable" -> {
            minimum.forEach { (task, count) -> verifyConsumer(consumer.results(task), count) }
            portable.forEach { verifyParser(parser.results(it)) }
        }
        else -> error("Unknown consumer target $target")
    }
}

private fun File.results(task: String) = resolve("build/test-results/$task")

internal fun verifyConsumer(directory: File, count: Int) =
    verifyReports(directory, count, requiredCases(directory.name).qualified())

internal fun verifyParser(directory: File) =
    verifyReports(directory, parserCases.size, parserCases.qualified())

private fun Set<String>.qualified(): Set<String> = mapTo(mutableSetOf()) { "it.skrape.consumer.$it" }

// JVM reports include parameter lists. Other targets decorate the class and method with runtime details.
private fun Element.caseNames(task: String): List<String> {
    val cases = getElementsByTagName("testcase")
    return (0 until cases.length).map {
        val case = cases.item(it) as Element
        val suite = case.getAttribute("classname").removePrefix("$task.")
        val method = case.getAttribute("name").substringBefore('[').substringBefore('(')
        "$suite.$method"
    }
}

internal fun verifyReports(directory: File, minimum: Int, requiredCases: Set<String> = emptySet()) {
    val files = checkNotNull(directory.listFiles()) { "Missing reports in $directory" }
    val reports = files.filter { it.name.startsWith("TEST-") && it.extension == "xml" }.map { it.xmlRoot() }
    val count = reports.sumOf { it.getAttribute("tests").toInt() }
    val problems = listOf("failures", "errors", "skipped").sumOf { key ->
        reports.sumOf { it.getAttribute(key).ifEmpty { "0" }.toInt() }
    }
    check(count >= minimum && problems == 0) {
        "$directory expected at least $minimum passing tests, got $count tests and $problems failures or skips"
    }
    val missing = requiredCases - reports.flatMap { it.caseNames(directory.name) }.toSet()
    check(missing.isEmpty()) { "$directory missing required tests $missing" }
    println("$directory passed $count tests")
}

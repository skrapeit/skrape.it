package it.skrape.verification

import kotlinx.serialization.json.*
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream

internal const val GROUP = "it.skrape"
internal const val PARSER = "skrapeit-html-parser"
internal const val DSL = "skrapeit-dsl"
internal const val MATCHERS = "skrapeit-assertions-kotlinx-html"
internal const val BROWSER = "skrapeit-browser"
private const val NOTICE = "META-INF/skrapeit-html-parser/THIRD-PARTY-NOTICES.txt"
internal val core = setOf(
    "skrapeit", "skrapeit-assertions", DSL, "skrapeit-fetcher-base", "skrapeit-fetcher-async", PARSER,
)
private val multiplatform = core + setOf(MATCHERS, BROWSER, "$BROWSER-remote", "$BROWSER-webview", "$BROWSER-dom")
private val backends = listOf("htmlunit", "playwright", "cdp", "lightpanda", "moli")
private val jvmOnly = backends.map { "$BROWSER-$it" } + listOf("skrapeit-extension-ktor", "skrapeit-extension-mock-mvc")
private val standard = setOf("jvm", "android", "iosarm64", "iossimulatorarm64", "js")
private val standalone = standard + setOf(
    "iosx64", "macosarm64", "linuxarm64", "linuxx64", "mingwx64", "watchosarm64", "watchosdevicearm64",
    "watchossimulatorarm64", "tvosarm64", "tvossimulatorarm64", "wasm-js", "wasm-wasi",
)

internal fun main(args: Array<String>) {
    val (path, version) = args
    val repository = Repository(File(path, "it/skrape"), version)
    for (module in multiplatform) {
        val targets = if (module == PARSER || module == DSL) standalone else standard
        repository.verify(module, targets = targets)
        targets.forEach { repository.verify(module, it) }
        println("Verified $GROUP:$module:$version and ${targets.size} target publications")
    }
    jvmOnly.forEach { repository.verify(it) }
    println("Verified ${jvmOnly.size} JVM backends and extensions")
}

private class Repository(private val group: File, private val version: String) {
    private val notice = File("html-parser/src/commonMain/resources", NOTICE).readBytes()

    fun verify(module: String, target: String = "", targets: Set<String> = emptySet()) {
        val artifact = if (target.isEmpty()) module else "$module-$target"
        val directory = group.resolve("$artifact/$version")
        fun published(suffix: String): File = directory.resolve("$artifact-$version$suffix").also {
            check(it.isFile && it.length() > 0) { "Missing or empty file $it" }
        }
        val binary = published(extension(target))
        if (target == "android") verifyAndroidManifest(binary)
        published("-sources.jar")
        published("-javadoc.jar")
        val metadata = Json.parseToJsonElement(published(".module").readText()).jsonObject
        val component = metadata.getValue("component").jsonObject
        check(component.coordinates() == Coordinates(GROUP, module, version)) { "Wrong component for $artifact" }
        val variants = metadata.getValue("variants").jsonArray.map { it.jsonObject }
        val redirects = variants.mapNotNull { it["available-at"]?.jsonObject?.coordinates() }
        val expected = targets.map { Coordinates(GROUP, "$module-$it", version) }
        check(redirects.toSet() == expected.toSet()) { "Unexpected redirects for $artifact: $redirects" }
        val pom = published(".pom").readPom(Coordinates(GROUP, artifact, version))
        Dependencies(module, target, version).verify(pom, variants)
        if (module == PARSER) verifyNotices(directory)
        if (module == "$BROWSER-dom" && target == "jvm") verifyRenderers(binary)
    }

    private fun extension(target: String) = when (target) {
        "android" -> ".aar"
        "", "jvm" -> ".jar"
        else -> ".klib"
    }

    private fun verifyAndroidManifest(artifact: File) {
        ZipFile(artifact).use { aar ->
            val entry = checkNotNull(aar.getEntry("AndroidManifest.xml")) { "Missing manifest in $artifact" }
            val manifest = aar.getInputStream(entry).use { it.xmlRoot() }
            val sdk = manifest.getElementsByTagName("uses-sdk").item(0)
            val minimum = sdk?.attributes
                ?.getNamedItemNS("http://schemas.android.com/apk/res/android", "minSdkVersion")?.nodeValue
            check(minimum == "28") { "$artifact expected minSdk 28, found $minimum" }
        }
    }

    private fun verifyRenderers(artifact: File) {
        ZipFile(artifact).use { jar ->
            fun resource(name: String): ByteArray {
                val entry = checkNotNull(jar.getEntry("it/skrape/dom/$name")) { "Missing $name in $artifact" }
                return jar.getInputStream(entry).use { it.readBytes() }
            }

            val manifest = resource("SHA256SUMS").decodeToString().lines()
            for (target in listOf("linuxX64", "linuxArm64", "macosArm64")) {
                val digest = MessageDigest.getInstance("SHA-256").digest(resource(target)).toHexString()
                check("$digest  $target" in manifest) { "Incorrect renderer digest for $target" }
            }
            check(resource("native.sb").isNotEmpty())
            check(resource("THIRD-PARTY-NOTICES.txt").contentEquals(notice))
            val nativeNotices = resource("NATIVE-NOTICES.txt").decodeToString()
            val attributions = listOf(
                "Marcin Kolny", "UNICODE LICENSE V3", "Unicode, Inc.",
                "JetBrains", "Apache License", "END OF TERMS AND CONDITIONS",
                "Apache Harmony", "Boost Software License", "Stephen Colebourne",
                "libbacktrace_LICENSE.txt", "llvm_license.txt", "unicode_LICENSE.txt",
            )
            for (attribution in attributions) {
                check(attribution in nativeNotices) { "Missing $attribution in $artifact" }
            }
            for (name in listOf("QUICKJS-LICENSE", "POLYWASM-LICENSE")) {
                check(resource(name).contentEquals(File("browser/dom/worker/$name").readBytes()))
            }
        }
    }

    private fun verifyNotices(directory: File) {
        val files = checkNotNull(directory.listFiles())
        for (file in files.filter { it.extension in setOf("aar", "jar", "klib") }) {
            val bundled = ZipFile(file).use { archive ->
                if (file.extension == "aar") {
                    ZipInputStream(archive.getInputStream(archive.getEntry("classes.jar"))).use { classes ->
                        checkNotNull(generateSequence { classes.nextEntry }.firstOrNull { it.name == NOTICE })
                        classes.readBytes()
                    }
                } else {
                    val entry = archive.entries().asSequence().single { it.name.endsWith(NOTICE) }
                    archive.getInputStream(entry).use { it.readBytes() }
                }
            }
            check(bundled.contentEquals(notice)) { "Incorrect parser notice in $file" }
        }
    }
}

internal fun JsonObject.string(key: String) = getValue(key).jsonPrimitive.content
private fun JsonObject.coordinates() = Coordinates(string("group"), string("module"), string("version"))

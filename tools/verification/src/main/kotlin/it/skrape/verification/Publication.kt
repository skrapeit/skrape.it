package it.skrape.verification

import kotlinx.serialization.json.*
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream

internal const val GROUP = "it.skrape"
internal const val PARSER = "skrapeit-html-parser"
internal const val MARKDOWN = "skrapeit-markdown"
internal const val DSL = "skrapeit-dsl"
internal const val MATCHERS = "skrapeit-assertions-kotlinx-html"
internal const val BROWSER = "skrapeit-browser"
internal const val BLOOD = "$BROWSER-blood"
internal const val BASE = "skrapeit-fetcher-base"
internal const val ASYNC = "skrapeit-fetcher-async"
internal val desktop = setOf("macosarm64", "linuxx64", "linuxarm64")
private const val NOTICE = "META-INF/skrapeit-html-parser/THIRD-PARTY-NOTICES.txt"
internal val core = setOf("skrapeit", "skrapeit-assertions", BASE, ASYNC)
internal val standaloneApi = mapOf(DSL to null, PARSER to DSL, MARKDOWN to PARSER)
private val multiplatform = core + standaloneApi.keys +
    setOf(MATCHERS, BROWSER, "$BROWSER-remote", "$BROWSER-webview", "$BROWSER-dom")
private val backends = listOf("htmlunit", "playwright", "cdp", "lightpanda", "moli")
private val jvmOnly = backends.map { "$BROWSER-$it" } + listOf("skrapeit-extension-ktor", "skrapeit-extension-mock-mvc")
private val standard = setOf("jvm", "android", "iosarm64", "iossimulatorarm64", "js")
private val standaloneTargets = standard + desktop + setOf(
    "iosx64", "mingwx64", "watchosarm64", "watchosdevicearm64",
    "watchossimulatorarm64", "tvosarm64", "tvossimulatorarm64", "wasm-js", "wasm-wasi",
)

internal fun main(args: Array<String>) {
    val (path, version) = args
    val mode = args.getOrNull(2)
    val manifest = if (mode == "--release-manifest") File(args[3]) else null
    verifyPublications(path, version, nativeContracts = mode == "--native-contracts", manifest = manifest)
}

internal fun verifyPublications(path: String, version: String, nativeContracts: Boolean, manifest: File? = null) {
    val repository = Repository(File(path, "it/skrape"), version)
    val expanded = setOf(BASE, ASYNC, BROWSER, "$BROWSER-dom")
    for (module in multiplatform) {
        if (module == MARKDOWN && !version.endsWith("-SNAPSHOT")) continue
        val targets = when {
            module in standaloneApi -> standaloneTargets
            nativeContracts && module in expanded -> standard + desktop
            else -> standard
        }
        repository.verify(module, targets = targets)
        targets.forEach { repository.verify(module, it) }
        println("Verified $GROUP:$module:$version and ${targets.size} target publications")
    }
    val jvm = if (version.endsWith("-SNAPSHOT")) jvmOnly + BLOOD else jvmOnly
    jvm.forEach { repository.verify(it) }
    println("Verified ${jvm.size} JVM backends and extensions")
    repository.reportSize()
    if (manifest != null) repository.writeReleaseManifest(manifest)
}

private class Repository(private val group: File, private val version: String) {
    private val notice = File("html-parser/src/commonMain/resources", NOTICE).readBytes()
    private val publications = mutableListOf<File>()
    private val payload = mutableSetOf<File>()

    // Enumerate only artifacts confirmed by the publication model, never arbitrary staging directory contents.
    fun writeReleaseManifest(destination: File) {
        require(!version.endsWith("-SNAPSHOT"))
        val files = buildJsonObject {
            for (file in payload.sortedBy { it.path }) {
                for (entry in listOf(file, File("$file.asc"))) {
                    check(entry.isFile && entry.length() > 0) { "Missing or empty file $entry" }
                    val path = "it/skrape/" + entry.relativeTo(group).invariantSeparatorsPath
                    put(path, MessageDigest.getInstance("SHA-256").digest(entry.readBytes()).toHexString())
                }
            }
        }
        destination.parentFile.mkdirs()
        destination.writeText(files.toString())
    }

    fun reportSize() {
        val files = publications.flatMap { directory ->
            directory.listFiles().orEmpty().filter {
                it.isFile && it.name != "maven-metadata-local.xml" && it.extension != "asc"
            }
        }
        val docs = files.filter { it.name.endsWith("-javadoc.jar") }
        check(docs.size == publications.size) { "Expected one Javadoc archive per publication" }
        println("Staged ${publications.size} publications, ${files.size} files, ${files.sumOf(File::length)} bytes")
        println("Javadoc accounts for ${docs.sumOf(File::length)} bytes before signing")
    }

    fun verify(module: String, target: String = "", targets: Set<String> = emptySet()) {
        val artifact = if (target.isEmpty()) module else "$module-$target"
        val directory = group.resolve("$artifact/$version")
        fun published(suffix: String): File = directory.resolve("$artifact-$version$suffix").also {
            check(it.isFile && it.length() > 0) { "Missing or empty file $it" }
            payload += it
        }
        // The publishing convention shares the root tooling metadata for standard target sets.
        if (targets.isNotEmpty() && (module == "skrapeit" || targets != standard)) {
            payload += directory.resolve("$artifact-$version-kotlin-tooling-metadata.json")
        }
        val binary = published(extension(target))
        if (target == "android") verifyAndroidManifest(binary)
        published("-sources.jar")
        verifyDocumentation(published("-javadoc.jar"), module, target)
        val metadata = Json.parseToJsonElement(published(".module").readText()).jsonObject
        val component = metadata.getValue("component").jsonObject
        check(component.coordinates() == Coordinates(GROUP, module, version)) { "Wrong component for $artifact" }
        val variants = metadata.getValue("variants").jsonArray.map { it.jsonObject }
        verifyVariantFiles(directory, variants)
        val redirects = variants.mapNotNull { it["available-at"]?.jsonObject?.coordinates() }
        val expected = targets.map { Coordinates(GROUP, "$module-$it", version) }
        check(redirects.toSet() == expected.toSet()) { "Unexpected redirects for $artifact: $redirects" }
        val pom = published(".pom").readPom(Coordinates(GROUP, artifact, version))
        Dependencies(module, target, version).verify(pom, variants)
        if (module == PARSER) verifyNotices(directory)
        if (module == BLOOD) verifyBlood(binary)
        if (module == "$BROWSER-dom" && target == "jvm") verifyRenderers(binary)
        publications += directory
    }

    // Include secondary files, in particular the launcher interop KLIB in each desktop DOM variant.
    private fun verifyVariantFiles(directory: File, variants: List<JsonObject>) {
        val files = variants.flatMap { it["files"]?.jsonArray.orEmpty() }
        for (entry in files.distinct()) {
            val file = entry.jsonObject
            val name = file.string("url")
            check(File(name).name == name) { "Invalid artifact name in $directory: $name" }
            val artifact = directory.resolve(name)
            val digest = MessageDigest.getInstance("SHA-256").digest(artifact.readBytes()).toHexString()
            check(digest == file.string("sha256")) { "Incorrect SHA-256 for $artifact" }
            payload += artifact
        }
    }

    private fun verifyDocumentation(artifact: File, module: String, target: String) {
        ZipFile(artifact).use { jar ->
            val index = checkNotNull(jar.getEntry("index.html")) { "Missing API index in $artifact" }
            if (target.isEmpty()) {
                checkNotNull(jar.getEntry("scripts/pages.json")) { "Missing Dokka reference in $artifact" }
            } else {
                check(jar.getEntry("scripts/pages.json") == null) { "Duplicated Dokka reference in $artifact" }
                val readme = checkNotNull(jar.getEntry("README.md")) { "Missing documentation link in $artifact" }
                val coordinate = "$GROUP:$module:$version"
                for (entry in listOf(index, readme)) {
                    val content = jar.getInputStream(entry).bufferedReader().use { it.readText() }
                    check(coordinate in content) { "Expected $coordinate in $artifact!/${entry.name}" }
                    if (!version.endsWith("-SNAPSHOT")) {
                        check("/it/skrape/$module/$version/$module-$version-javadoc.jar" in content) {
                            "Wrong reference link in $artifact!/${entry.name}"
                        }
                    }
                }
            }
        }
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
            check(minimum == "26") { "$artifact expected minSdk 26, found $minimum" }
        }
    }

    private fun verifyBlood(artifact: File) {
        ZipFile(artifact).use { jar ->
            val resource = "META-INF/skrapeit-browser-blood/THIRD-PARTY-NOTICES.txt"
            val entry = checkNotNull(jar.getEntry(resource))
            val notices = jar.getInputStream(entry).bufferedReader().use { it.readText() }
            check("Blood Browser 0.1.12" in notices && "linux-arm64" in notices)
            check(jar.entries().asSequence().none { it.name.contains("blood-browser-linux-") })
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

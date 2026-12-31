import java.io.File
import java.nio.file.Files

private val native get() = File(File(APP, "konan.txt").readText().trim())
internal val notices = listOf("NATIVE-NOTICES.txt", "THIRD-PARTY-NOTICES.txt", "POLYWASM-LICENSE", "QUICKJS-LICENSE")
internal val shopB = listOf("shop-b.html", "shop-b.json", "shop-b-recipe.json")

private fun inventory(cli: CliPackage, worker: String?): ByteArray {
    val modules = File(APP, "components/${cli.target}.txt").readLines()
    val components = mutableListOf<Map<String, Any>>()
    for (line in modules) {
        val (group, name, version) = line.split(':').also { require(it.size == 3) }
        components.add(mapOf("type" to "library", "group" to group, "name" to name, "version" to version))
    }
    val required = mutableListOf("clikt-core", "okio", "kotlinx-serialization-core", "kotlinx-serialization-json")
    val sources = mutableListOf("skrape-cli-engine")
    if (worker != null) {
        required.addAll(listOf("skrapeit-html-parser", "skrapeit-dsl", "skrapeit-browser-dom", "skrapeit-fetcher-async", "ktor-client-curl"))
        components.addAll(staticInventory(cli.target, File(APP, "components/${cli.target}.native").readLines()))
        val polywasm = json.readTree(File("browser/dom/worker/package.json")).required("devDependencies").required("polywasm")
        components.add(mapOf("type" to "library", "name" to "polywasm", "version" to polywasm.asText()))
        val sdk = File("cli/build/dom/payload/${cli.target}/NATIVE-NOTICES.txt").readLines()
            .single { it.startsWith("QuickJS-NG ") }.substringAfter("QuickJS-NG ")
        components.add(mapOf("type" to "library", "name" to "QuickJS-NG", "version" to sdk))
        components.add(mapOf("type" to "application", "name" to "skrape-worker", "version" to cli.source,
            "hashes" to listOf(mapOf("alg" to "SHA-256", "content" to worker))))
    } else {
        sources.addAll(listOf("skrapeit-html-parser", "skrapeit-dsl"))
    }
    for (name in required) {
        require(components.any { it["name"] == "$name-${cli.target.lowercase()}" }) { "Missing resolved component $name" }
    }
    components.add(mapOf("type" to "library", "name" to "Kotlin/Native", "version" to native.name.substringAfterLast('-')))
    sources.forEach { components.add(mapOf("type" to "library", "name" to it, "version" to cli.source)) }
    return encode(mapOf(
        "bomFormat" to "CycloneDX", "specVersion" to "1.6", "version" to 1,
        "metadata" to mapOf("component" to mapOf("type" to "application", "name" to "skrape", "version" to cli.version)),
        "components" to components,
    ))
}

internal fun shopExamples(directory: File): Contents {
    val names = listOf("job.json", "a.html", "a.json", "b-raw.html", "b-rendered.html", "b.json",
        "c.html", "c.json", "d.html", "d-corrected.html", "d.json")
    return names.associate { name ->
        val path = directory.resolve(name)
        require(path.isFile && !Files.isSymbolicLink(path.toPath())) { "Expected regular shop fixture $name" }
        "shops/$name" to path.readBytes()
    }
}

private fun MutableMap<String, ByteArray>.combined(target: String): String {
    val dom = File("cli/dom")
    val worker = File("cli/build/dom/payload/$target")
    for (name in shopB + "two_sessions.py") put(name, dom.resolve(name).readBytes())
    putAll(staticNotices(target))
    putAll(shopExamples(File("cli/examples/four-shops/fixtures")))
    for (name in notices) put("notices/$name", worker.resolve(name).readBytes())
    for (name in listOf("native.sb", "lockdown.c", "THIRD-PARTY-NOTICES.txt")) {
        put(name, File("build/native-contracts/support", name).readBytes())
    }
    put("README.md", dom.resolve("SINGLE.md").readBytes())
    put("CLI-NOTICES.txt", getValue("CLI-NOTICES.txt") + dom.resolve("NOTICES.txt").readBytes())
    put("skrape", File("cli/build/linked/$target/skrape-embedded-public.kexe").readBytes())
    return worker.resolve("skrape-worker").readBytes().digest()
}

internal fun payload(cli: CliPackage): Pair<Contents, String?> {
    val files = mutableMapOf(
        "LICENSE" to File("LICENSE").readBytes(),
        "CLI-NOTICES.txt" to File("cli/CLI-NOTICES.txt").readBytes(),
        "SKILL.md" to File("skills/skrape-cli/SKILL.md").readBytes(),
        "README.md" to File("cli/release/QUICKSTART.md").readBytes(),
        "page.html" to File("cli/contracts/v1/examples/a.html").readBytes(),
    )
    val licenses = native.resolve("licenses")
    for (file in licenses.walk().filter(File::isFile)) {
        files["kotlin-native-licenses/" + file.relativeTo(licenses).invariantSeparatorsPath] = file.readBytes()
    }
    require(files.getValue("kotlin-native-licenses/LICENSE.txt").isNotEmpty())
    val recipes = Regex("(?s)```json\n(.*?)\n```").findAll(files.getValue("SKILL.md").decodeToString()).toList()
    require(recipes.size == 2)
    for ((index, name) in listOf("offer.json", "job.json").withIndex()) files[name] = encode(json.readTree(recipes[index].groupValues[1]))
    val worker = if (cli.combined) {
        files.combined(cli.target)
    } else {
        files["THIRD-PARTY-NOTICES.txt"] = File("html-parser/src/commonMain/resources/META-INF/skrapeit-html-parser/THIRD-PARTY-NOTICES.txt").readBytes()
        files["skrape"] = File(APP, "bin/${cli.target}/releaseExecutable/skrape.kexe").readBytes()
        null
    }
    files["sbom.cdx.json"] = inventory(cli, worker)
    return files to worker
}

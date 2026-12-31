import com.fasterxml.jackson.databind.JsonNode
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import java.util.zip.GZIPInputStream

// Reproduce the sorted shasum list emitted by native-contracts before artifact upload.
// The expected digest must come from the build job, never from the download itself.
internal fun downloadDigest(root: File, tag: String, withDisk: Boolean = false): String {
    val directory = root.resolve(tag)
    require(root.list()?.toList() == listOf(tag) && Files.isDirectory(directory.toPath(), NOFOLLOW_LINKS))
    val names = cliTargets.flatMap { target ->
        val platform = hosts.required(target).required("platform").asText()
        listOf("tar.gz", "json", "cdx.json", "sha256").map { "skrape-$tag-$platform.$it" }
    }
    val expected = if (withDisk) names + listOf("skrape-$tag-macos-arm64.dmg", "skrape-$tag-macos-arm64.dmg.sha256") else names
    require(directory.list()?.toSet() == expected.toSet()) { "Unexpected files in CLI release" }
    val lines = expected.map { name ->
        val file = directory.resolve(name)
        require(Files.isRegularFile(file.toPath(), NOFOLLOW_LINKS) && file.length() in 1..32L * 1024 * 1024)
        "${file.readBytes().digest()}  $tag/$name\n"
    }
    return lines.sorted().joinToString("").toByteArray().digest()
}

// Never extract an arbitrary path from an artifact. Only materialize the one
// executable after verifying all members and the independently supplied build digest.
private fun downloadContents(archive: File, manifest: JsonNode, sbom: ByteArray, keg: String?): Contents {
    val bytes = archive.readBytes()
    require(manifest.required("bytes").asLong() == bytes.size.toLong())
    require(manifest.required("sha256").asText() == bytes.digest())
    require(manifest.required("sbomSha256").asText() == sbom.digest())
    val names = mutableSetOf<String>()
    val files = mutableMapOf<String, ByteArray>()
    var remaining = 64L * 1024 * 1024
    val executable = if (keg == null) "skrape" else "${keg}bin/skrape"
    TarArchiveInputStream(GZIPInputStream(bytes.inputStream())).use { tar ->
        while (true) {
            val entry = tar.nextEntry ?: break
            val name = entry.name
            require(names.size < 512 && names.add(name) && name.split('/').none { it in setOf("", ".", "..") })
            require(entry.isFile && !entry.isLink && !entry.isSymbolicLink && !entry.isSparse && entry.isCheckSumOK)
            val mode = if (name == executable) "755" else "644"
            require(entry.size in 0..remaining && entry.mode == mode.toInt(8))
            remaining -= entry.size
            val data = tar.readNBytes(entry.size.toInt())
            require(data.size.toLong() == entry.size)
            val path = when {
                keg == null -> name
                name == executable -> "skrape"
                name.startsWith("${keg}libexec/") -> name.removePrefix("${keg}libexec/")
                name == "${keg}INSTALL_RECEIPT.json" || name == "${keg}.brew/skrape.rb" -> continue
                else -> error("Unexpected bottle entry $name")
            }
            require(files.put(path, data) == null) { "Duplicate payload entry $path" }
        }
    }
    val required = listOf("sbom.cdx.json", "README.md", "LICENSE", "SKILL.md", "CLI-NOTICES.txt",
        "kotlin-native-licenses/LICENSE.txt", "THIRD-PARTY-NOTICES.txt", "native.sb", "lockdown.c",
        "notices/openssl.txt", "notices/curl.txt", "notices/nghttp2.txt")
    require(files.getValue("sbom.cdx.json").contentEquals(sbom))
    require(files.keys.containsAll(required + notices.map { "notices/$it" })) { "Missing runtime notices or isolation policy" }
    require(requireNotNull(files["skrape"]).digest() == manifest.required("executableSha256").asText())
    return files
}

internal data class ValidatedPackage(val manifest: JsonNode, val files: Contents)

internal fun validatedPackage(root: File, cli: CliPackage): ValidatedPackage {
    val directory = root.resolve(cli.tag)
    fun asset(suffix: String) = directory.resolve("${cli.base}.$suffix")
    val manifest = json.readTree(asset("json"))
    val archive = asset("tar.gz")
    require(asset("sha256").readText() == "${manifest.required("sha256").asText()}  ${archive.name}\n")
    return validatedPayload(cli, manifest, archive, asset("cdx.json").readBytes())
}

internal fun validatedPayload(cli: CliPackage, manifest: JsonNode, archive: File, inventory: ByteArray): ValidatedPackage {
    val platform = hosts.required(cli.target).required("platform").asText()
    val download = "https://github.com/skrapeit/skrape.it/releases/download/${cli.tag}/${archive.name}"
    require(manifest.required("manifestVersion").asInt() == 1)
    require(manifest.required("qualificationHost") == hosts.required(cli.target).required("qualificationHost"))
    require(manifest.required("engines") == json.valueToTree<JsonNode>(listOf("html", "http", "dom")))
    val contracts = mapOf("recipe" to 1, "job" to 1, "result" to 1, "savedRun" to 1)
    require(manifest.required("contracts") == json.valueToTree<JsonNode>(contracts))
    require(manifest.required("parserSha256").asText().matches(Regex("[a-f0-9]{64}")))
    require(manifest.required("platform").asText() == platform && manifest.required("tag").asText() == cli.tag)
    require(manifest.required("source").asText() == cli.source && manifest.required("version").asText() == cli.version)
    require(if (cli.source == "local") manifest.required("download").isNull else manifest.required("download").asText() == download)

    val sbom = json.readTree(inventory)
    require(sbom.path("bomFormat").asText() == "CycloneDX")
    require(sbom.at("/metadata/component/version").asText() == cli.version)
    val components = sbom.required("components")
    for (expected in pinnedInventory(cli.target)) {
        val matches = components.filter { it.path("name").asText() == expected["name"] }
        require(matches.singleOrNull() == json.valueToTree<JsonNode>(expected)) { "Unexpected native component ${expected["name"]}" }
    }
    val worker = components.single { it.path("name").asText() == "skrape-worker" }
    require(worker.at("/hashes/0/alg").asText() == "SHA-256")
    require(worker.at("/hashes/0/content") == manifest.required("workerSha256"))
    val keg = if (archive.name.endsWith(".bottle.tar.gz")) "skrape/${cli.version}/" else null
    return ValidatedPackage(manifest, downloadContents(archive, manifest, inventory, keg))
}

internal fun checkDownload(root: File, cli: CliPackage, executable: File): JsonNode {
    val (manifest, files) = validatedPackage(root, cli)
    val bytes = files.getValue("skrape")
    Files.write(executable.toPath(), bytes, java.nio.file.StandardOpenOption.CREATE_NEW)
    check(executable.setExecutable(true, true))
    return manifest
}

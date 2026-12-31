import java.io.File
import java.nio.file.Files
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.util.zip.GZIPInputStream
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream

private val templates = File("cli/release/pilots")
private val platforms = mapOf("macosArm64" to "darwin-arm64", "linuxX64" to "linux-x64")

internal fun unpackPilot(archive: File, directory: File): String {
    val root = Files.createDirectory(directory.toPath())
    var remaining = 96L * 1024 * 1024
    TarArchiveInputStream(GZIPInputStream(archive.inputStream().buffered())).use { tar ->
        while (true) {
            val entry = tar.nextEntry ?: break
            val path = root.resolve(entry.name).normalize()
            require(path.startsWith(root) && entry.isFile && !entry.isLink && !entry.isSymbolicLink && !entry.isSparse &&
                entry.isCheckSumOK && entry.size in 0..remaining) { "Unexpected archive member ${entry.name}" }
            remaining -= entry.size
            Files.createDirectories(path.parent)
            Files.newOutputStream(path, CREATE_NEW).use { check(tar.copyTo(it) == entry.size) }
            if (entry.name == "skrape") {
                require(entry.mode and 73 != 0)
                check(path.toFile().setExecutable(true, false))
            }
        }
    }
    val binary = directory.resolve("skrape")
    require(binary.isFile && binary.canExecute())
    for (name in shopB + listOf("LICENSE", "CLI-NOTICES.txt", "SKILL.md")) require(directory.resolve(name).isFile)
    return binary.readBytes().digest()
}

private fun mcpBundle(payload: File, output: File, platform: String, version: String) {
    val server = "\${__dirname}/server"
    val config = mapOf("command" to "$server/skrape", "args" to listOf(
        "session", "$server/shop-b.html", "--mcp", "--plan", "$server/shop-b.json", "--param", "region=DE",
        "--recipe", "$server/shop-b-recipe.json",
    ))
    val manifest = mapOf(
        "manifest_version" to "0.3", "name" to "skrape-demo-$platform", "version" to version,
        "description" to "Inspect the bundled demonstration shop over local stdio.",
        "author" to mapOf("name" to "skrape{it}"),
        "compatibility" to mapOf("platforms" to listOf(platform.substringBefore('-'))),
        "server" to mapOf("type" to "binary", "entry_point" to "server/skrape", "mcp_config" to config),
    )
    ZipArchiveOutputStream(output).use { archive ->
        fun add(name: String, data: ByteArray) {
            val entry = ZipArchiveEntry(name)
            entry.unixMode = if (name == "server/skrape") "100755".toInt(8) else "100644".toInt(8)
            archive.putArchiveEntry(entry)
            archive.write(data)
            archive.closeArchiveEntry()
        }
        add("manifest.json", encode(manifest))
        for (file in payload.walk().filter(File::isFile).sorted()) {
            add("server/" + file.relativeTo(payload).invariantSeparatorsPath, file.readBytes())
        }
    }
}

private fun stagePilots(archives: Map<String, File>, output: File) {
    Files.createDirectory(output.toPath())
    val packages = mutableMapOf<String, Map<String, String>>()
    val checksums = mutableMapOf<String, String>()
    var version: String? = null
    var formula = templates.resolve("formula.rb.template").readText()
    for ((target, platform) in platforms) {
        val dir = output.resolve(platform).apply { mkdir() }
        val payload = dir.resolve("payload")
        val archive = archives.getValue(target)
        val digest = unpackPilot(archive, payload)
        val built = json.readTree(payload.resolve("sbom.cdx.json")).at("/metadata/component/version").asText()
        require(built.matches(Regex("""\d+\.\d+\.\d+(?:-dev)?""")) && (version == null || version == built))
        version = built
        val name = "@skrapeit/pilot-$platform"
        packages[platform] = mapOf("name" to name, "sha256" to digest)
        val (os, cpu) = platform.split('-')
        val metadata = mutableMapOf<String, Any>("name" to name, "version" to built, "private" to true, "os" to listOf(os), "cpu" to listOf(cpu))
        if (os == "linux") metadata["libc"] = listOf("glibc")
        dir.resolve("package.json").writeBytes(encode(metadata))
        val bundle = output.resolve("$platform.mcpb")
        mcpBundle(payload, bundle, platform, built)
        checksums[bundle.name] = bundle.readBytes().digest()
        formula = formula.replace("@$target-url@", archive.toURI().toASCIIString().replace("#{", "%23%7B"))
            .replace("@$target-sha@", archive.readBytes().digest())
    }
    val launcher = output.resolve("launcher").apply { mkdir() }
    launcher.resolve("package.json").writeBytes(encode(mapOf(
        "name" to "@skrapeit/pilot", "private" to true, "version" to version, "bin" to mapOf("skrape" to "skrape.cjs"),
        "optionalDependencies" to packages.values.associate { it.getValue("name") to version },
    )))
    launcher.resolve("targets.json").writeBytes(encode(packages))
    check(templates.resolve("skrape.cjs").copyTo(launcher.resolve("skrape.cjs")).setExecutable(true, false))
    output.resolve("skrape-pilot.rb").writeText(formula.replace("@version@", requireNotNull(version)))
    output.resolve("linux-x64").copyFrom(templates.resolve("Dockerfile"))
    output.resolve("checksums.json").writeBytes(encode(checksums))
}

fun main() {
    val key = File(env("REVIEWED_KEY")).canonicalFile
    val digests = mapOf("macosArm64" to env("MAC_DIGEST"), "linuxX64" to env("LINUX_DIGEST"))
    val archives = platforms.keys.associateWith { target ->
        val archive = File("build/tests/$target/dom-cli/skrape-single-$target.tar.gz").canonicalFile
        require(archive.readBytes().digest() == digests[target]) { "Archive differs from reviewed digest" }
        runTool("openssl", "dgst", "-sha256", "-verify", key.path, "-signature", "$archive.sig", archive.path)
        archive
    }
    stagePilots(archives, File(System.getenv("PILOT_DIR") ?: "build/channel-test"))
}

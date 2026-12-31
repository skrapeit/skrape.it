import com.fasterxml.jackson.databind.node.ObjectNode
import java.io.File

internal const val DOWNLOADS = "https://github.com/skrapeit/skrape.it/releases/download"
private val bottleTags = mapOf("macosArm64" to "arm64_tahoe", "linuxX64" to "x86_64_linux")

internal fun bottleName(version: String, target: String) = "skrape-$version.${bottleTags.getValue(target)}.bottle.tar.gz"

internal data class Tap(val id: String, val executable: String) {
    init {
        require(id.matches(Regex("[a-z0-9][a-z0-9-]*/[a-z0-9][a-z0-9-]*")))
        require(executable == "skrape") { "The native package must supply skrape" }
    }

    val directory = id.replace("/", "/homebrew-")
    val formula = "$id/$executable"
}

internal class BrewPackage(val version: String, source: String, private val tap: Tap) {
    init {
        require(version.matches(Regex("""[0-9]+\.[0-9]+\.[0-9]+(-dev)?""")))
        require(source.matches(Regex("[a-f0-9]{40}")))
    }

    private val template = File("cli/release/skrape.rb.template").readText()
        .replace("@version@", version).replace("@source@", source)

    fun formula(root: String, bottles: Map<String, File>): String {
        val checksums = bottles.map { (target, file) ->
            val sha = file.readBytes().digest()
            "    sha256 cellar: :any_skip_relocation, ${bottleTags.getValue(target)}: \"$sha\""
        }
        val block = listOf("  bottle do", "    root_url \"$root\"") + checksums + "  end"
        return template.replace("@bottles@", block.joinToString("\n"))
    }

    // Only the keg wrapper is new. Never relink the executable or drop a notice.
    fun bottle(target: String, directory: File, files: Contents): File {
        val keg = "skrape/$version"
        val receipt = mapOf(
            "source" to mapOf("tap" to tap.id, "spec" to "stable",
                "versions" to mapOf("stable" to version, "version_scheme" to 0)),
            "arch" to if (target == "macosArm64") "arm64" else "x86_64",
            "runtime_dependencies" to emptyList<String>(), "built_as_bottle" to true,
            "changed_files" to emptyList<String>(), "linkage_files" to emptyList<String>(),
        )
        val members = buildMap {
            put("$keg/INSTALL_RECEIPT.json", encode(receipt))
            put("$keg/.brew/skrape.rb", template.replace("@bottles@", "").toByteArray())
            for ((name, data) in files) {
                val path = if (name == "skrape") "bin/skrape" else "libexec/$name"
                put("$keg/$path", data)
            }
        }
        val archive = directory.resolve(bottleName(version, target))
        packTar(archive, members) { if (it == "$keg/bin/skrape") "755" else "644" }
        return archive
    }
}

internal fun distributionChecksums(directory: File): String =
    directory.listFiles()!!.filter { it.name != "SHA256SUMS" }.sortedBy(File::getName)
        .joinToString("") { "${it.readBytes().digest()}  ${it.name}\n" }

internal fun verifyDistribution(release: File, digest: String) {
    val sums = distributionChecksums(release)
    require(sums.toByteArray().digest() == digest && release.resolve("SHA256SUMS").readText() == sums) {
        "Expected the reviewed public CLI distribution"
    }
}

internal fun stageDistribution(tap: Tap, root: File, destination: File, version: String, source: String, expected: String): String {
    val tag = "cli-v$version"
    require(downloadDigest(root, tag) == expected)
    val brew = BrewPackage(version, if (source == "local") "0".repeat(40) else source, tap)
    val packages = cliTargets.associateWith { validatedPackage(root, CliPackage(it, tag, source, true)) }
    require(packages.values.map { it.manifest["parserSha256"] }.distinct().size == 1)
    require(destination.mkdirs()) { "Use a new distribution directory" }
    val base = "$DOWNLOADS/$tag"
    val bottles = packages.mapValues { (target, payload) ->
        val bottle = brew.bottle(target, destination, payload.files)
        val prefix = "skrape-$tag-${hosts.required(target).required("platform").asText()}"
        val assets = root.resolve(tag)
        assets.resolve("$prefix.cdx.json").copyTo(destination.resolve("$prefix.cdx.json"))
        if (target == "linuxX64") {
            for (ext in listOf("tar.gz", "json", "sha256")) {
                assets.resolve("$prefix.$ext").copyTo(destination.resolve("$prefix.$ext"))
            }
        } else {
            // The macOS manifest describes the distributed bottle, never a private tar or DMG.
            val metadata = payload.manifest.deepCopy<ObjectNode>()
            metadata.put("download", "$base/${bottle.name}")
            metadata.put("sha256", bottle.readBytes().digest())
            metadata.put("bytes", bottle.length())
            metadata.put("format", "homebrew-bottle")
            destination.resolve("$prefix.json").writeBytes(encode(metadata))
        }
        bottle
    }
    destination.resolve("skrape.rb").writeText(brew.formula(base, bottles))
    val sums = distributionChecksums(destination)
    destination.resolve("SHA256SUMS").writeText(sums)
    return sums.toByteArray().digest()
}

fun main(args: Array<String>) {
    val tap = Tap(args[0], args[1])
    val candidate = System.getenv("CLI_CANDIDATE").orEmpty()
    val source = if (candidate.isEmpty()) "local" else execute("git", "rev-parse", "HEAD")
    val digest = stageDistribution(tap, File(env("CLI_ASSETS")), File("cli/build/distribution"),
        candidate.ifEmpty { "0.2.0-dev" }, source, env("CLI_PAYLOAD_DIGEST"))
    output("digest", digest)
    summary("Linux and Homebrew · SHA256SUMS digest `$digest`")
}

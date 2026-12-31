import java.io.File
import java.nio.file.Files
import java.nio.file.StandardOpenOption.CREATE_NEW

private const val REPOSITORY = "https://github.com/skrapeit/skrape.it"
internal const val APP = "cli/app/build"
internal val hosts = json.readTree(File("cli/release/hosts.json"))

internal fun encode(value: Any) = (json.writerWithDefaultPrettyPrinter().writeValueAsString(value) + "\n").toByteArray()

internal class CliPackage(val target: String, val tag: String, val source: String, val combined: Boolean) {
    private val host = hosts.required(target)
    private val platform = host["platform"].textValue()
    private val development = combined && source == "local"
    val version = tag.removePrefix("cli-v")
    val base = "skrape-$tag-$platform"

    init {
        val suffix = if (development) "-dev" else ""
        require(tag.length <= 69 && tag.matches(Regex("""cli-v(?:0|[1-9][0-9]*)(?:\.(?:0|[1-9][0-9]*)){2}$suffix""")))
        require(development || source.matches(Regex("[0-9a-f]{40}")))
    }

    private fun manifest(files: Contents, archive: File, parser: String, worker: String?): ByteArray {
        val data = archive.readBytes()
        return encode(mapOf(
            "manifestVersion" to 1, "tag" to tag, "version" to version, "source" to source,
            "repository" to REPOSITORY, "platform" to platform, "qualificationHost" to host["qualificationHost"].textValue(),
            "parserSha256" to parser, "workerSha256" to worker,
            "download" to if (development) null else "$REPOSITORY/releases/download/$tag/${archive.name}",
            "bytes" to data.size, "sha256" to data.digest(), "executableSha256" to files.getValue("skrape").digest(),
            "contracts" to mapOf("recipe" to 1, "job" to 1, "result" to 1, "savedRun" to 1),
            "engines" to if (worker == null) listOf("html") else listOf("html", "http", "dom"),
            "sbomSha256" to files.getValue("sbom.cdx.json").digest(),
        ))
    }

    fun assemble(
        directory: File,
        verifyInto: File? = null,
        identity: File = File(APP, "generated/buildInfo/identity.txt"),
        load: () -> Pair<Contents, String?> = { payload(this) },
    ) {
        val lines = identity.readLines()
        require(lines.size == 2 && lines.first() == version && lines.last().matches(Regex("[0-9a-f]{64}"))) {
            "Unexpected build version or parser identity"
        }
        val (files, worker) = load()
        require(combined == (worker != null))
        val archive = directory.resolve("$base.tar.gz")
        if (verifyInto == null) {
            directory.mkdirs()
            packTar(archive, files)
        }
        val sidecars = mapOf(
            "$base.json" to manifest(files, archive, lines.last(), worker),
            "$base.sha256" to "${archive.readBytes().digest()}  ${archive.name}\n".toByteArray(),
            "$base.cdx.json" to files.getValue("sbom.cdx.json"),
        )
        for ((name, data) in sidecars) {
            val path = directory.resolve(name)
            if (verifyInto == null) Files.write(path.toPath(), data, CREATE_NEW)
            else require(path.readBytes().contentEquals(data)) { "Mismatched $name" }
        }
        if (verifyInto != null) verifyTar(archive, files, verifyInto)
    }
}

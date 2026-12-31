import java.io.File

private const val PACKAGE = "@skrapeit/cli"
private const val MCP_NAME = "io.github.skrapeit/skrape"
private const val REPO = "https://github.com/skrapeit/skrape.it"
private val metadata = mapOf(
    "license" to "MIT", "homepage" to "https://docs.skrape.it/clistart",
    "repository" to mapOf("type" to "git", "url" to "git+$REPO.git"),
    "engines" to mapOf("node" to ">=22.14.0"),
)

internal fun platformPackage(name: String, platform: String, version: String): Map<String, Any> {
    val (os, cpu) = platform.split('-')
    return buildMap {
        putAll(metadata)
        put("name", name)
        put("version", version)
        put("os", listOf(os))
        put("cpu", listOf(cpu))
        if (os == "linux") put("libc", listOf("glibc"))
    }
}

internal fun launcherFiles(
    name: String, version: String, targets: Map<String, Map<String, String>>, pilot: Boolean,
): Contents {
    val manifest = metadata + mapOf(
        "name" to name, "version" to version, "bin" to mapOf("skrape" to "skrape.cjs"),
        "description" to "Extract HTML, run reviewed browser plans and serve local MCP tools with skrape.",
        "optionalDependencies" to targets.values.associate { it.getValue("name") to version },
    ) + if (pilot) mapOf("private" to true) else mapOf("mcpName" to MCP_NAME)
    return mapOf(
        "package.json" to encode(manifest), "targets.json" to encode(targets),
        "skrape.cjs" to File("cli/release/pilots/skrape.cjs").readBytes(),
        "LICENSE" to File("LICENSE").readBytes(),
        "README.md" to File("cli/release/agents/npm.md").readBytes(),
    )
}

internal fun registryEntry(version: String): ByteArray = encode(mapOf(
    "\$schema" to "https://static.modelcontextprotocol.io/schemas/2025-12-11/server.schema.json",
    "name" to MCP_NAME, "version" to version,
    "description" to "Extract and explain rows from one host-approved local skrape job.",
    "repository" to mapOf("url" to REPO, "source" to "github"),
    "packages" to listOf(mapOf(
        "registryType" to "npm", "identifier" to PACKAGE, "version" to version,
        "transport" to mapOf("type" to "stdio"),
        "packageArguments" to listOf(
            mapOf("type" to "positional", "value" to "mcp"),
            mapOf("type" to "named", "name" to "--job", "valueHint" to "job.json",
                "description" to "Absolute path to a reviewed local job manifest", "isRequired" to true, "format" to "filepath"),
        ),
    )),
))

private fun npmTar(directory: File, id: String, files: Contents) {
    packTar(directory.resolve("$id.tgz"), files.mapKeys { "package/${it.key}" }) {
        if (it == "package/skrape.cjs" || it == "package/payload/skrape") "755" else "644"
    }
}

private fun nodePackages(directory: File, version: String, payloads: Map<String, Contents>, pilot: Boolean) {
    check(directory.mkdir())
    val targets = payloads.mapValues { (platform, files) ->
        val name = "$PACKAGE-$platform"
        val manifest = platformPackage(name, platform, version) + if (pilot) mapOf("private" to true) else emptyMap()
        npmTar(directory, platform, files.mapKeys { "payload/${it.key}" } + ("package.json" to encode(manifest)))
        mapOf("name" to name, "sha256" to files.getValue("skrape").digest())
    }
    npmTar(directory, "launcher", launcherFiles(PACKAGE, version, targets, pilot))
}

internal fun stageAgents(release: File, output: File, version: String, source: String, digest: String) {
    val sums = distributionChecksums(release)
    require(sums.toByteArray().digest() == digest && release.resolve("SHA256SUMS").readText() == sums) {
        "Expected the reviewed public CLI distribution"
    }
    val payloads = platforms.map { (target, platform) ->
        val cli = CliPackage(target, "cli-v$version", source, true)
        val manifest = json.readTree(release.resolve("${cli.base}.json"))
        val archive = if (target == "macosArm64") "skrape-$version.arm64_tahoe.bottle.tar.gz" else "${cli.base}.tar.gz"
        val sbom = release.resolve("${cli.base}.cdx.json").readBytes()
        val files = validatedPayload(cli, manifest, release.resolve(archive), sbom).files
        require(files.keys.containsAll(shopB + listOf("page.html", "offer.json", "shops/job.json")))
        platform to files
    }.toMap()
    require(output.mkdirs()) { "Use a fresh agent package directory" }
    nodePackages(output.resolve("npm"), version, payloads, pilot = false)
    // Only the package version changes in this private upgrade fixture. Never publish this directory.
    nodePackages(output.resolve("baseline"), "$version-rehearsal.0", payloads, pilot = true)
    val bundles = output.resolve("bundles").apply { mkdir() }
    for ((platform, files) in payloads) mcpBundle(files, bundles.resolve("$platform.mcpb"), platform, version)
    output.resolve("server.json").writeBytes(registryEntry(version))
    val entries = output.walk().filter(File::isFile).sorted().joinToString("") {
        "${it.readBytes().digest()}  ${it.relativeTo(output).invariantSeparatorsPath}\n"
    }
    output.resolve("SHA256SUMS").writeText(entries)
}

fun main() {
    val pin = json.readTree(File("cli/release/agents/release.json"))
    val destination = File(System.getenv("CLI_AGENT_DIR") ?: "cli/build/agents")
    stageAgents(File(env("CLI_DISTRIBUTION")), destination, pin.required("version").asText(),
        pin.required("source").asText(), pin.required("sha256sums").asText())
    summary("Prepared local Node packages and MCPB bundles in $destination. Nothing published.")
}

import java.io.File

internal enum class Channel { NPM, MCP, AGENTS }

internal data class AgentPublication(
    val executable: String,
    val scope: String,
    val server: String,
    val registryVersion: String? = null,
) {
    init {
        require(executable == "skrape")
        require(scope.matches(Regex("@[a-z0-9][a-z0-9-]*")))
        require(server.matches(Regex("io[.]github[.][a-z0-9-]+/$executable")))
        require(registryVersion == null || registryVersion.matches(Regex("""(0|[1-9]\d*)(\.(0|[1-9]\d*)){2}(-[1-9]\d*)?"""))) {
            "Use an exact registry version such as 0.2.0 or 0.2.0-1"
        }
    }

    val launcher = "$scope/cli"
}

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
    name: String, version: String, targets: Map<String, Map<String, String>>, server: String? = null,
): Contents {
    val manifest = metadata + mapOf(
        "name" to name, "version" to version, "bin" to mapOf("skrape" to "skrape.cjs"),
        "description" to "Extract HTML, run reviewed browser plans and serve local MCP tools with skrape.",
        "optionalDependencies" to targets.values.associate { it.getValue("name") to version },
    ) + if (server == null) mapOf("private" to true) else mapOf("mcpName" to server)
    return mapOf(
        "package.json" to encode(manifest), "targets.json" to encode(targets),
        "skrape.cjs" to File("cli/release/pilots/skrape.cjs").readBytes(),
        "LICENSE" to File("LICENSE").readBytes(),
        "README.md" to File("cli/release/agents/npm.md").readBytes(),
    )
}

internal fun AgentPublication.registryEntry(version: String): ByteArray = encode(mapOf(
    "\$schema" to "https://static.modelcontextprotocol.io/schemas/2025-12-11/server.schema.json",
    "name" to server, "version" to (registryVersion ?: version),
    "title" to "skrape{it}",
    "description" to "Extract data from saved pages, replay browser actions and trace each field to its source.",
    "websiteUrl" to "https://docs.skrape.it/localmcp",
    "icons" to listOf(mapOf(
        "src" to "https://docs.skrape.it/logo.webp", "mimeType" to "image/webp", "sizes" to listOf("180x180"),
    )),
    "repository" to mapOf("url" to REPO, "source" to "github"),
    "packages" to listOf(mapOf(
        "registryType" to "npm", "identifier" to launcher, "version" to version,
        "runtimeHint" to "npx", "transport" to mapOf("type" to "stdio"),
        "packageArguments" to listOf(
            mapOf("type" to "positional", "value" to "mcp"),
            mapOf("type" to "named", "name" to "--job", "valueHint" to "job.json",
                "description" to "Absolute path to the job.json you reviewed. Only its local inputs are available.",
                "isRequired" to true, "format" to "filepath"),
            mapOf("type" to "named", "name" to "--plan", "valueHint" to "plan.json",
                "description" to "Optional absolute path to a reviewed domBrowser plan for a single-source job.",
                "format" to "filepath"),
            mapOf("type" to "named", "name" to "--param", "valueHint" to "region=DE",
                "description" to "Only with a plan. Supply each public input as key=value. Never include secrets.",
                "format" to "string", "isRepeated" to true),
        ),
    )),
))

private fun npmTar(directory: File, id: String, files: Contents) {
    packTar(directory.resolve("$id.tgz"), files.mapKeys { "package/${it.key}" }) {
        if (it == "package/skrape.cjs" || it == "package/payload/skrape") "755" else "644"
    }
}

private fun AgentPublication.nodePackages(directory: File, version: String, payloads: Map<String, Contents>, pilot: Boolean) {
    check(directory.mkdir())
    val targets = payloads.mapValues { (platform, files) ->
        val name = "$launcher-$platform"
        val manifest = platformPackage(name, platform, version) + if (pilot) mapOf("private" to true) else emptyMap()
        npmTar(directory, platform, files.mapKeys { "payload/${it.key}" } + ("package.json" to encode(manifest)))
        mapOf("name" to name, "sha256" to files.getValue("skrape").digest())
    }
    npmTar(directory, "launcher", launcherFiles(launcher, version, targets, server.takeUnless { pilot }))
}

internal fun AgentPublication.stageAgents(
    release: File, output: File, version: String, source: String, digest: String, channel: Channel,
) {
    verifyDistribution(release, digest)
    val payloads = platforms.map { (target, platform) ->
        val cli = CliPackage(target, "cli-v$version", source, true)
        val manifest = json.readTree(release.resolve("${cli.base}.json"))
        val archive = if (target == "macosArm64") bottleName(version, target) else "${cli.base}.tar.gz"
        val sbom = release.resolve("${cli.base}.cdx.json").readBytes()
        val files = validatedPayload(cli, manifest, release.resolve(archive), sbom).files
        require(files.keys.containsAll(shopB + listOf("page.html", "offer.json", "shops/job.json")))
        platform to files
    }.toMap()
    require(output.mkdirs()) { "Use a fresh agent package directory" }
    if (channel != Channel.MCP) {
        nodePackages(output.resolve("npm"), version, payloads, pilot = false)
        // The private upgrade fixture never travels with the public tarballs.
        if (channel == Channel.AGENTS) {
            nodePackages(output.resolve("baseline"), "$version-rehearsal.0", payloads, pilot = true)
        }
    }
    if (channel != Channel.NPM) {
        val bundles = output.resolve("bundles").apply { mkdir() }
        for ((platform, files) in payloads) mcpBundle(files, bundles.resolve("$platform.mcpb"), platform, version)
        output.resolve("server.json").writeBytes(registryEntry(version))
    }
    val entries = output.walk().filter(File::isFile).sorted().joinToString("") {
        "${it.readBytes().digest()}  ${it.relativeTo(output).invariantSeparatorsPath}\n"
    }
    output.resolve("SHA256SUMS").writeText(entries)
}

fun main(args: Array<String>) {
    val channel = Channel.valueOf(args[0].uppercase())
    val pin = json.readTree(File(args[1]))
    val publication = AgentPublication(args[2], args[3], args[4], args.getOrNull(5))
    val destination = File(System.getenv("CLI_AGENT_DIR") ?: "cli/build/${channel.name.lowercase()}")
    publication.stageAgents(File(env("CLI_DISTRIBUTION")), destination, pin.required("version").asText(),
        pin.required("source").asText(), pin.required("sha256sums").asText(), channel)
    summary("Prepared $channel in $destination. Nothing published.")
}

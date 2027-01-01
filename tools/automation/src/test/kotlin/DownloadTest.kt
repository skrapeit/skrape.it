import java.io.File
import java.nio.file.Files
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledOnOs
import org.junit.jupiter.api.condition.OS
import org.junit.jupiter.api.io.TempDir
import strikt.api.expectThat
import strikt.api.expectThrows
import strikt.assertions.*

class DownloadTest {
    @TempDir lateinit var root: File
    private val tag = "cli-v0.2.0"
    private val mac = CliPackage("macosArm64", tag, "a".repeat(40), true)
    private val tap = Tap("skrape-it/tap", "skrape")
    private val worker = "2".repeat(64)
    private fun inventory(target: String) = encode(mapOf(
        "bomFormat" to "CycloneDX",
        "metadata" to mapOf("component" to mapOf("version" to "0.2.0")),
        "components" to pinnedInventory(target) + listOf(mapOf(
            "name" to "skrape-worker", "hashes" to listOf(mapOf("alg" to "SHA-256", "content" to worker)),
        )),
    ))
    private val binary = "candidate".toByteArray()

    private fun assets(change: (Contents) -> Contents = { it }) {
        val identity = root.resolve("identity").apply { writeText("0.2.0\n" + "1".repeat(64)) }
        for (target in cliTargets) {
            val cli = CliPackage(target, tag, mac.source, true)
            val files = listOf("README.md", "LICENSE", "SKILL.md", "CLI-NOTICES.txt",
                "native.sb", "lockdown.c", "kotlin-native-licenses/LICENSE.txt", "THIRD-PARTY-NOTICES.txt",
                "notices/QUICKJS-LICENSE", "notices/POLYWASM-LICENSE", "notices/NATIVE-NOTICES.txt",
                "notices/THIRD-PARTY-NOTICES.txt").associateWith { it.toByteArray() } +
                staticNotices(target) + mapOf("skrape" to binary, "sbom.cdx.json" to inventory(target))
            cli.assemble(root.resolve("assets/$tag"), identity = identity) { change(files) to worker }
        }
    }

    @Test
    suspend fun distributionUsesTheSameBinariesAndPinsBothBottles() {
        assets()
        val inputs = root.resolve("assets")
        val dist = root.resolve("distribution")
        val digest = stageDistribution(tap, inputs, dist, mac.version, mac.source, downloadDigest(inputs, tag))
        val sums = dist.resolve("SHA256SUMS")
        expectThat(sums.readBytes().digest()).isEqualTo(digest)
        expectThat(sums.readLines()).hasSize(9)
        val linux = "skrape-$tag-linux-x64.tar.gz"
        expectThat(dist.resolve(linux).readBytes().digest()).isEqualTo(inputs.resolve("$tag/$linux").readBytes().digest())
        expectThat(dist.resolve("${mac.base}.tar.gz").exists()).isFalse()
        val formula = dist.resolve("skrape.rb").readText()
        expectThat(formula).contains(mac.source).contains("$DOWNLOADS/$tag")
        for (platform in listOf("arm64_tahoe", "x86_64_linux")) {
            val archive = dist.resolve("skrape-0.2.0.$platform.bottle.tar.gz")
            val hash = archive.readBytes().digest()
            expectThat(formula).contains("$platform: \"$hash\"")
            if (platform == "arm64_tahoe") {
                val manifest = json.readTree(dist.resolve("${mac.base}.json"))
                expectThat(manifest["sha256"].asText()).isEqualTo(hash)
                expectThat(manifest["download"].asText()).isEqualTo("$DOWNLOADS/$tag/${archive.name}")
            }
            val files = execute("tar", "-tzf", archive.path).lines()
            expectThat(files).contains("skrape/0.2.0/bin/skrape", "skrape/0.2.0/libexec/native.sb",
                "skrape/0.2.0/libexec/sbom.cdx.json", "skrape/0.2.0/INSTALL_RECEIPT.json")
            expectThat(execute("tar", "-xOzf", archive.path, "skrape/0.2.0/bin/skrape")).isEqualTo("candidate")
        }
        dist.resolve("skrape.rb").appendText("# changed")
        expectThat(distributionChecksums(dist).toByteArray().digest()).isNotEqualTo(digest)
    }

    @Test
    fun registryRevisionsKeepTheSamePinnedPackageAndLocalJobBoundary() {
        val publication = AgentPublication("skrape", "@skrapeit", "io.github.skrapeit/skrape")
        val original = json.readTree(publication.registryEntry("0.2.0"))
        val revision = json.readTree(publication.copy(registryVersion = "0.2.0-2").registryEntry("0.2.0"))
        expectThat(original["version"].asText()).isEqualTo("0.2.0")
        expectThat(revision["version"].asText()).isEqualTo("0.2.0-2")
        expectThat(revision["packages"]).isEqualTo(original["packages"])
        expectThat(revision.at("/packages/0/version").asText()).isEqualTo("0.2.0")
        expectThat(revision.at("/packages/0/runtimeHint").asText()).isEqualTo("npx")
        val arguments = revision.at("/packages/0/packageArguments")
        expectThat(arguments.map { it.path("name").asText() }).isEqualTo(listOf("", "--job", "--plan", "--param"))
        expectThat(arguments.filter { it.path("isRequired").asBoolean() }.map { it["name"].asText() }).isEqualTo(listOf("--job"))
        expectThat(arguments[3]["isRepeated"].asBoolean()).isTrue()
        expectThat(revision.has("remotes")).isFalse()
        for (invalid in listOf("", "latest", "^0.2.0", "0.2.0-01", "0.2.0/other")) {
            expectThrows<IllegalArgumentException> { publication.copy(registryVersion = invalid) }
        }
    }

    @Test
    suspend fun wrapsOnlyVerifiedReleaseBytesAndSeparatesTheRollbackFixture() {
        assets { it + (shopB + listOf("page.html", "offer.json", "shops/job.json")).associateWith(String::toByteArray) }
        val dist = root.resolve("distribution")
        val inputs = root.resolve("assets")
        val digest = stageDistribution(tap, inputs, dist, mac.version, mac.source, downloadDigest(inputs, tag))
        val agents = root.resolve("agents")
        val publication = AgentPublication("skrape", "@skrapeit", "io.github.skrapeit/skrape")
        fun stage(source: String = mac.source) = publication.stageAgents(dist, agents, mac.version, source, digest, Channel.AGENTS)
        expectThrows<IllegalArgumentException> { stage("b".repeat(40)) }
        expectThat(agents.exists()).isFalse()
        stage()
        fun entry(path: String, name: String) = execute("tar", "-xOzf", agents.resolve(path).path, "package/$name")
        val manifest = json.readTree(entry("npm/launcher.tgz", "package.json"))
        val server = json.readTree(agents.resolve("server.json"))
        val launch = server.at("/packages/0")
        expectThat(manifest["mcpName"]).isEqualTo(server["name"])
        expectThat(manifest["name"]).isEqualTo(launch["identifier"])
        expectThat(launch["version"].asText()).isEqualTo(mac.version)
        expectThat(manifest.has("scripts")).isFalse()
        expectThat(json.readTree(entry("baseline/launcher.tgz", "package.json"))["private"].asBoolean()).isTrue()
        for (platform in platforms.values) {
            val archive = "npm/$platform.tgz"
            expectThat(entry(archive, "payload/skrape")).isEqualTo("candidate")
            expectThat(entry(archive, "payload/LICENSE")).isEqualTo("LICENSE")
            val pkg = json.readTree(entry(archive, "package.json"))
            expectThat(manifest["optionalDependencies"][pkg["name"].asText()].asText()).isEqualTo(mac.version)
            expectThat(pkg.has("libc")).isEqualTo(platform == "linux-x64")
        }
        for ((channel, paths) in mapOf(
            Channel.NPM to listOf("npm"),
            Channel.MCP to listOf("bundles", "server.json"),
        )) {
            val directory = root.resolve(channel.name)
            publication.stageAgents(dist, directory, mac.version, mac.source, digest, channel)
            expectThat(directory.list()!!.toSet()).isEqualTo((paths + "SHA256SUMS").toSet())
            for (file in directory.walk().filter { it.isFile && it.name != "SHA256SUMS" }) {
                val combined = agents.resolve(file.relativeTo(directory))
                expectThat(file.readBytes().digest()).isEqualTo(combined.readBytes().digest())
            }
        }
        expectThrows<IllegalArgumentException> { stage() }
        dist.resolve("skrape.rb").appendText("# modified")
        expectThrows<IllegalArgumentException> { publication.stageAgents(dist, root.resolve("changed"), mac.version, mac.source, digest, Channel.AGENTS) }
        expectThat(root.resolve("changed").exists()).isFalse()
    }

    @Test
    fun distributionRejectsAnUnreviewedBuildAndCannotOverwriteAStage() {
        assets()
        val inputs = root.resolve("assets")
        val dest = root.resolve("distribution")
        val expected = downloadDigest(inputs, tag)
        expectThrows<IllegalArgumentException> { stageDistribution(tap, inputs, dest, mac.version, mac.source, "0".repeat(64)) }
        expectThrows<IllegalArgumentException> { stageDistribution(tap, inputs, dest, mac.version, "b".repeat(40), expected) }
        expectThat(dest.exists()).isFalse()
        dest.mkdir()
        expectThrows<IllegalArgumentException> { stageDistribution(tap, inputs, dest, mac.version, mac.source, expected) }
    }

    @Test
    fun acceptsOnlyTheExpectedDownloadAndWritesOneExecutable() {
        assets()
        val directory = root.resolve("assets")
        val digest = downloadDigest(directory, tag)
        val output = root.resolve("skrape")
        val manifest = checkDownload(directory, mac, output)
        expectThat(manifest["version"].asText()).isEqualTo("0.2.0")
        expectThat(output.canExecute()).isTrue()
        expectThat(output.readBytes().contentEquals(binary)).isTrue()
        val file = directory.resolve("$tag/${mac.base}.cdx.json")
        file.appendText(" ")
        expectThat(downloadDigest(directory, tag)).isNotEqualTo(digest)
        expectThrows<IllegalArgumentException> { checkDownload(directory, mac, root.resolve("changed")) }
        expectThat(root.resolve("changed").exists()).isFalse()
        file.delete()
        expectThrows<IllegalArgumentException> { downloadDigest(directory, tag) }
        Files.createSymbolicLink(file.toPath(), output.toPath())
        expectThrows<IllegalArgumentException> { downloadDigest(directory, tag) }
    }

    @Test
    fun rejectsAnArchiveWithoutTheEmbeddedInventoryEvenWhenTheSidecarIsValid() {
        assets()
        val archive = root.resolve("${mac.base}.tar.gz")
        val payload = validatedPackage(root.resolve("assets"), mac)
        packTar(archive, payload.files - "sbom.cdx.json")
        val manifest = payload.manifest as com.fasterxml.jackson.databind.node.ObjectNode
        manifest.put("bytes", archive.length())
        manifest.put("sha256", archive.readBytes().digest())
        expectThrows<IllegalArgumentException> { validatedPayload(mac, manifest, archive, inventory(mac.target)) }
    }

    @Test
    fun rejectsMissingIsolationPolicyEvenWhenAllHashesMatch() {
        assets { it - "native.sb" }
        val output = root.resolve("skrape")
        expectThrows<IllegalArgumentException> { checkDownload(root.resolve("assets"), mac, output) }
        expectThat(output.exists()).isFalse()
    }

    @Test
    fun rejectsAnInventoryForTheOtherPlatformEvenWhenHashesMatch() {
        assets { it + ("sbom.cdx.json" to inventory("linuxX64")) }
        val output = root.resolve("skrape")
        expectThrows<IllegalArgumentException> { checkDownload(root.resolve("assets"), mac, output) }
        expectThat(output.exists()).isFalse()
    }

    @Test
    fun diskAndArchiveMustMatchBeyondTheExecutable() {
        val mount = root.resolve("volume").apply { mkdir() }
        val files = mapOf("skrape" to binary, "SKILL.md" to "reviewed".toByteArray(), "notices/lib.txt" to "license".toByteArray())
        for ((path, bytes) in files) {
            mount.resolve(path).apply { parentFile.mkdirs(); writeBytes(bytes) }
        }
        val archive = root.resolve("package.tar.gz")
        packTar(archive, files)
        verifyDiskPayload(mount, archive)
        val skill = mount.resolve("SKILL.md")
        skill.writeText("modified")
        expectThrows<IllegalArgumentException> { verifyDiskPayload(mount, archive) }
        skill.delete()
        expectThrows<IllegalArgumentException> { verifyDiskPayload(mount, archive) }
        skill.writeBytes(files.getValue("SKILL.md"))
        val extra = mount.resolve("extra")
        extra.writeText("unexpected")
        expectThrows<IllegalArgumentException> { verifyDiskPayload(mount, archive) }
        extra.delete()
        Files.createSymbolicLink(extra.toPath(), skill.toPath())
        expectThrows<IllegalArgumentException> { verifyDiskPayload(mount, archive) }
    }

    @Test
    fun reportExcludesUntrustedMetadataAndRejectsDataInADigest() {
        assets()
        val path = root.resolve("assets/$tag/${mac.base}.json")
        val manifest = json.readTree(path) as com.fasterxml.jackson.databind.node.ObjectNode
        manifest.put("private", "secret")
        val report = downloadReport(mac, manifest, false).decodeToString()
        expectThat("secret" in report || "https://" in report).isFalse()
        expectThat(json.readTree(report).path("publicHttps").asText()).isEqualTo("not run")
        manifest.put("sha256", "secret")
        expectThrows<IllegalArgumentException> { downloadReport(mac, manifest, true) }
    }

    @Test
    fun refusesOtherRevisionsWrongTargetsAndUnexpectedFiles() {
        assets()
        val directory = root.resolve("assets")
        val output = root.resolve("skrape")
        val different = CliPackage(mac.target, tag, "b".repeat(40), true)
        expectThrows<IllegalArgumentException> { checkDownload(directory, different, output) }
        val manifest = directory.resolve("$tag/${mac.base}.json")
        val original = manifest.readText()
        for (invalid in listOf(
            original.replace("macos-arm64", "linux-x64"),
            original.replace("dom", "fixture"),
            original.replace("savedRun", "unknown"),
            original.replace(worker, "b".repeat(64)),
        )) {
            manifest.writeText(invalid)
            expectThrows<IllegalArgumentException> { checkDownload(directory, mac, output) }
        }
        expectThat(output.exists()).isFalse()
        directory.resolve("$tag/.extra").writeText("extra")
        expectThrows<IllegalArgumentException> { downloadDigest(directory, tag) }
    }

    @Test
    fun draftRequiresTheDiskAndBothArchivesAndBindsAllTenFiles() {
        assets()
        val directory = root.resolve("assets")
        expectThrows<IllegalArgumentException> { downloadDigest(directory, tag, withDisk = true) }
        val disk = directory.resolve("$tag/${mac.base}.dmg")
        disk.writeText("disk")
        directory.resolve("$tag/${mac.base}.dmg.sha256").writeText("digest")
        val digest = downloadDigest(directory, tag, withDisk = true)
        disk.appendText("change")
        expectThat(downloadDigest(directory, tag, withDisk = true)).isNotEqualTo(digest)
        expectThrows<IllegalArgumentException> { downloadDigest(directory, tag) }
    }

    @Test
    fun requiresAnExactReviewedCommitAndDeveloperIdForTheSpecifiedTeam() {
        val commit = "d".repeat(40)
        reviewedSource(commit, commit, false)
        expectThrows<IllegalArgumentException> { reviewedSource(commit, commit, true) }
        expectThrows<IllegalArgumentException> { reviewedSource("a".repeat(40), commit, false) }
        expectThrows<IllegalArgumentException> { reviewedSource("HEAD", "HEAD", false) }
        expectThrows<IllegalArgumentException> { DeveloperId("any") }
        val signer = DeveloperId("ABCDE12345")
        val fingerprint = "C".repeat(40)
        val valid = """  1) $fingerprint "Developer ID Application: Example (ABCDE12345)""""
        val installer = valid.replace("Application", "Installer")
        val other = valid.replace("ABCDE12345", "ABCDE54321")
        expectThat(signer.selectIdentity("$installer\n$valid\n$other")).isEqualTo(fingerprint)
        expectThrows<IllegalStateException> { signer.selectIdentity("$installer\n$other") }
        expectThrows<IllegalStateException> { signer.selectIdentity("$valid\n$valid") }
    }

    @Test
    @EnabledOnOs(OS.MAC)
    suspend fun appleParsesTheDeveloperIdRuleWithoutAnInstalledIdentity() {
        val signer = DeveloperId("ABCDE12345")
        val requirement = execute("csreq", "-r", signer.requirement, "-t")
        expectThat(requirement)
            .contains("anchor apple generic")
            .contains("subject.OU")
            .contains("ABCDE12345")
            .contains("1.2.840.113635.100.6.1.13")
    }

    @Test
    fun verifiesAllNativePinsAndRejectsUnreviewedChanges() {
        val pins = json.readTree(File("cli/release/static-libraries.json"))
        for (target in cliTargets) {
            val lines = pins[target].properties().map { (name, entry) -> "$name ${entry["sha256"].asText()}" }
            val components = staticInventory(target, lines)
            expectThat(components.map { it["name"] }.toSet()).isEqualTo(setOf("libcurl", "libnghttp2", "libssl", "libcrypto"))
            expectThat(staticNotices(target).size).isEqualTo(3)
            expectThrows<IllegalArgumentException> { staticInventory(target, lines.drop(1)) }
            expectThrows<IllegalArgumentException> { staticInventory(target, lines + lines.first()) }
            expectThrows<IllegalArgumentException> { staticInventory(target, lines.map { it + "0" }) }
        }
    }
}

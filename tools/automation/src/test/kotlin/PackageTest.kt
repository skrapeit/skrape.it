import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import strikt.api.expectThat
import strikt.assertions.*

class PackageTest {
    @TempDir lateinit var root: File
    private val identity get() = root.resolve("identity.txt")
    private val assets get() = root.resolve("assets")
    private val output get() = root.resolve("verified")
    private val cli = CliPackage("linuxX64", "cli-v0.2.0", "a".repeat(40), true)
    private val files = mapOf("skrape" to "public".toByteArray(), "sbom.cdx.json" to "{}".toByteArray(), "shops/job.json" to "{}".toByteArray())

    private fun assemble(candidate: CliPackage = cli, verify: File? = null, version: String = "0.2.0") {
        identity.writeText("$version\n" + "1".repeat(64) + "\n")
        candidate.assemble(assets, verify, identity) { files to "2".repeat(64) }
    }

    @Test
    fun pinsExecutableWorkerParserAndInventory() {
        assemble()
        assemble(verify = output)
        expectThat(output.resolve("skrape").readText()).isEqualTo("public")
        expectThat(output.resolve("skrape").canExecute()).isTrue()
        val manifest = json.readTree(assets.resolve("${cli.base}.json"))
        expectThat(manifest["parserSha256"].asText()).isEqualTo("1".repeat(64))
        expectThat(manifest["workerSha256"].asText()).isEqualTo("2".repeat(64))
        expectThat(manifest["executableSha256"].asText()).isEqualTo(files.getValue("skrape").digest())
        expectThat(manifest["sbomSha256"].asText()).isEqualTo(files.getValue("sbom.cdx.json").digest())
        expectThat(manifest["download"].asText()).endsWith("/cli-v0.2.0/${cli.base}.tar.gz")
        expectThat(manifest["qualificationHost"].asText()).isEqualTo("Ubuntu 24.04 x86_64 glibc")
        RehearsalKey().sign(manifest.toString().toByteArray())
    }

    @Test
    fun refusesInvalidVersionsAndRequiresDevelopmentTagForLocalBuild() {
        assertThrows<IllegalArgumentException> { assemble(version = "0.3.0") }
        assertThrows<IllegalArgumentException> { CliPackage("linuxX64", "cli-v1.2." + "1".repeat(61), cli.source, false) }
        assertThrows<IllegalArgumentException> { CliPackage("linuxX64", cli.tag, "local", true) }
        expectThat(assets.exists()).isFalse()
        val dev = CliPackage("linuxX64", "cli-v0.3.0-dev", "local", true)
        assemble(dev, version = dev.version)
        expectThat(json.readTree(assets.resolve("${dev.base}.json"))["download"].isNull).isTrue()
    }

    @Test
    fun onlyIncludesKnownRegularShopFixtures() {
        val original = shopExamples(File("cli/examples/four-shops/fixtures"))
        original.forEach { (name, data) -> root.resolve(name.substringAfter('/')).writeBytes(data) }
        val privateFile = root.resolve("private.json").apply { writeText("not for distribution") }
        expectThat(shopExamples(root).keys).isEqualTo(original.keys)
        val link = root.resolve("a.html").also { it.delete() }
        Files.createSymbolicLink(link.toPath(), privateFile.toPath())
        assertThrows<IllegalArgumentException> { shopExamples(root) }
    }

    @Test
    fun rejectsMutatedDownloadsBeforeUnpacking() {
        assemble()
        for (suffix in listOf(".tar.gz", ".cdx.json", ".sha256", ".json")) {
            val file = assets.resolve(cli.base + suffix)
            val bytes = file.readBytes()
            file.appendText("changed")
            assertThrows<IllegalArgumentException> { assemble(verify = output) }
            expectThat(output.exists()).isFalse()
            file.writeBytes(bytes)
        }
    }

    @Test
    fun rejectsMissingExtraOrForgedMembersBeforeExtraction() {
        for ((index, invalid) in listOf(files - "shops/job.json", files + ("extra" to byteArrayOf(1)),
            files + ("skrape" to "forged".toByteArray())).withIndex()) {
            val archive = root.resolve("$index.tar.gz")
            packTar(archive, invalid)
            assertThrows<IllegalArgumentException> { verifyTar(archive, files, output) }
            expectThat(output.exists()).isFalse()
        }
    }

    @Test
    fun loadsOnlyWorkerBytesWithMatchingDigests() {
        val payload = "worker".toByteArray()
        val file = root.resolve("staged.jar")
        ZipOutputStream(file.outputStream()).use { zip ->
            for ((name, data) in mapOf("SHA256SUMS" to "${payload.digest()}  linuxX64\nbad  macosArm64\n".toByteArray(),
                "linuxX64" to payload, "macosArm64" to payload)) {
                zip.putNextEntry(ZipEntry("$RESOURCES/$name"))
                zip.write(data)
                zip.closeEntry()
            }
        }
        ZipFile(file).use { jar ->
            expectThat(jar.worker("linuxX64").contentEquals(payload)).isTrue()
            assertThrows<IllegalArgumentException> { jar.worker("macosArm64") }
        }
    }
}

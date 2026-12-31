import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import strikt.api.expectThat
import strikt.assertions.*

class CentralTest {
    @TempDir lateinit var root: File
    private val version = "2.0.0-rc.3"
    private val name = "it/skrape/skrapeit-iosarm64/$version/skrapeit-iosarm64-$version.klib"
    private val repository get() = root.resolve("repo")
    private val zip get() = root.resolve("central.zip")
    private val manifest = mutableMapOf<String, String>()

    private fun add(path: String, data: String) {
        repository.resolve(path).apply {
            parentFile.mkdirs()
            writeText(data)
            manifest[path] = readBytes().digest()
        }
    }

    @BeforeEach
    fun stage() {
        add(name, "klib")
        add("$name.asc", "detached")
        repository.resolve(name).parentFile.parentFile.resolve("maven-metadata-local.xml").writeText("local")
    }

    private fun pack() = CentralBundle(manifest, version).apply { pack(repository, zip) }

    @Test
    fun countsIdenticalPayloadsAtDistinctCoordinatesAndChecksExtractedBytes() {
        val other = name.replace("iosarm64", "iossimulatorarm64")
        add(other, "klib")
        add("$other.asc", "detached")
        val bundle = pack()
        expectThat(bundle.describe()).contains("8 files (2 payloads, 2 signatures, 4 checksums)")
        val target = root.resolve("verified")
        expectThat(bundle.verify(zip, target)).isEqualTo(listOf(target.resolve(name), target.resolve(other)))
        ZipFile(zip).use { archive ->
            fun text(path: String) = archive.getInputStream(archive.getEntry(path)).bufferedReader().use { it.readText() }
            expectThat(archive.size()).isEqualTo(8)
            for (file in manifest.keys) {
                expectThat(text(file)).isEqualTo(repository.resolve(file).readText())
                expectThat(target.resolve(file).readText()).isEqualTo(text(file))
            }
            expectThat(text("$name.md5")).isEqualTo("klib".toByteArray().digest("MD5"))
            expectThat(text("$name.sha1")).isEqualTo("klib".toByteArray().digest("SHA-1"))
        }
    }

    @Test
    fun rejectsBadManifestEvenWhenSigned() {
        for (extra in listOf("$name.md5", "$name.sha1", "$name.sha256", "$name.sha512", "$name.asc.asc",
            name.replace("/skrapeit-iosarm64-", "/.hidden-"), "../outside", "$name/../file")) {
            val invalid = manifest + mapOf(extra to "abc", "$extra.asc" to "def")
            assertThrows<IllegalArgumentException> { CentralBundle(invalid, version) }
        }
        for (key in manifest.keys) assertThrows<IllegalArgumentException> { CentralBundle(manifest - key, version) }
        for (value in listOf("2.0.0", "2.0.0-SNAPSHOT", "")) {
            assertThrows<IllegalArgumentException> { CentralBundle(manifest, value) }
        }
    }

    @Test
    fun rejectsMissingChangedOrAdditionalFiles() {
        for (path in manifest.keys) {
            val file = repository.resolve(path)
            val original = file.readBytes()
            file.delete()
            assertThrows<IllegalArgumentException> { pack() }
            file.writeText("modified")
            assertThrows<IllegalArgumentException> { pack() }
            file.writeBytes(original)
        }
        for (extra in listOf("extra.jar", "extra.jar.asc", ".hidden", "$name.sha1", "other/older.pom")) {
            val file = repository.resolve(extra)
            file.parentFile.mkdirs()
            file.writeText("unexpected")
            assertThrows<IllegalArgumentException> { pack() }
            file.delete()
        }
        Files.createSymbolicLink(repository.resolve("link").toPath(), repository.resolve(name).toPath())
        assertThrows<IllegalArgumentException> { pack() }
    }

    @Test
    fun rejectsTamperingInsideTheArchive() {
        val bundle = pack()
        val modified = root.resolve("bad.zip")
        for (suffix in listOf("", ".asc", ".sha1", ".md5", ".sha256", ".sha512", ".extra")) {
            ZipOutputStream(modified.outputStream()).use { output ->
                ZipFile(zip).use { input ->
                    for (entry in input.entries()) {
                        if (entry.name == name + suffix) continue
                        output.putNextEntry(ZipEntry(entry.name))
                        input.getInputStream(entry).use { it.copyTo(output) }
                    }
                }
                output.putNextEntry(ZipEntry(name + suffix))
                output.write("modified".toByteArray())
            }
            assertThrows<IllegalArgumentException> { bundle.verify(modified, root.resolve("check")) }
        }
    }

    @Test
    fun acceptsExactlyOneSignatureByTheExpectedPrimary() {
        val status = "[GNUPG:] VALIDSIG SUBKEY ... PRIMARY\n"
        expectThat(validSignature(status, "PRIMARY")).isTrue()
        for (invalid in listOf("", status + status, status.trimEnd() + " OTHER", "VALIDSIG PRIMARY")) {
            expectThat(validSignature(invalid, "PRIMARY")).isFalse()
        }
    }

    private val id = "a1922081-77e2-4111-b2da-fd7ae5ce14ba"
    private fun status(state: String, deployment: String = id) =
        """{"deploymentId":"$deployment","deploymentState":"$state"}"""

    @Test
    fun sendsVerifiedBytesOnceThenWaitsForPublication() {
        pack()
        val bytes = zip.readBytes()
        val states = ArrayDeque(listOf("VALIDATING", "PUBLISHING", "PUBLISHED"))
        var submits = 0
        var waits = 0
        val fake = Portal { path, body, type ->
            if (path == "upload?publishingType=AUTOMATIC") {
                submits++
                val boundary = type.removePrefix("multipart/form-data; boundary=")
                val header = "--$boundary\r\nContent-Disposition: form-data; name=\"bundle\"; filename=\"central.zip\"\r\n" +
                    "Content-Type: application/zip\r\n\r\n"
                val expected = header.toByteArray() + bytes + "\r\n--$boundary--\r\n".toByteArray()
                expectThat(body.contentEquals(expected)).isTrue()
                id
            } else {
                expectThat(path).isEqualTo("status?id=$id")
                status(states.removeFirst())
            }
        }
        assertThrows<IllegalArgumentException> { publish(bytes, "modified", fake) }
        expectThat(submits).isEqualTo(0)
        publish(bytes, bytes.digest(), fake) { waits++ }
        expectThat(submits).isEqualTo(1)
        expectThat(waits).isEqualTo(2)
        expectThat(states).isEmpty()
    }

    @Test
    fun stopsOnFailureTimeoutOrUnrelatedDeployment() {
        val bytes = "zip".toByteArray()
        for (response in listOf(status("FAILED"), status("PUBLISHED", "other"), status("PENDING"))) {
            var submits = 0
            val fake = Portal { path, _, _ -> if (path.startsWith("upload")) id.also { submits++ } else response }
            assertThrows<IllegalStateException> { publish(bytes, bytes.digest(), fake) {} }
            expectThat(submits).isEqualTo(1)
        }
    }
}

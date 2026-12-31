import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

private val algorithms = mapOf("md5" to "MD5", "sha1" to "SHA-1")
private val metadata = Regex("""it/skrape/skrapeit[\w.-]*/maven-metadata-local\.xml""")

internal class CentralBundle(private val manifest: Map<String, String>, version: String) {
    private val payloads = manifest.keys.filterNot { it.endsWith(".asc") }
    private val entries = manifest.keys + payloads.flatMap { name -> algorithms.keys.map { "$name.$it" } }

    init {
        require(version.isRelease() && payloads.isNotEmpty())
        val path = Regex("""it/skrape/skrapeit[\w.-]*/${Regex.escape(version)}/[\w-][\w.-]*""")
        require(manifest.keys.all(path::matches)) { "Invalid release path or version" }
        require(payloads.all { it.substringAfterLast('.') !in setOf("md5", "sha1", "sha256", "sha512") }) {
            "Supplied checksums are not allowed"
        }
        require(manifest.keys == payloads.toSet() + payloads.map { "$it.asc" }) { "Missing or orphan signature" }
    }

    private fun checked(name: String, data: ByteArray): ByteArray {
        require(data.isNotEmpty() && data.digest() == manifest[name]) { "Changed release file $name" }
        return data
    }

    fun pack(repository: File, archive: File) {
        val found = Files.walk(repository.toPath()).use { paths ->
            paths.peek { require(!Files.isSymbolicLink(it)) { "Symlink $it" } }
                .filter { !Files.isDirectory(it) }
                .map {
                    require(Files.isRegularFile(it))
                    it.toFile().relativeTo(repository).invariantSeparatorsPath
                }
                .filter { !metadata.matches(it) }.toList().toSet()
        }
        require(found == manifest.keys) { "Staging differs from verified publication" }
        ZipOutputStream(archive.outputStream().buffered()).use { zip ->
            fun write(name: String, content: ByteArray) {
                zip.putNextEntry(ZipEntry(name).apply { time = 0 })
                zip.write(content)
                zip.closeEntry()
            }
            for (name in manifest.keys.sorted()) {
                val data = checked(name, repository.resolve(name).readBytes())
                write(name, data)
                if (name in payloads) {
                    // Central requires these legacy digests for compatibility. Signatures protect the payload.
                    algorithms.forEach { (suffix, algorithm) -> write("$name.$suffix", data.digest(algorithm).toByteArray()) }
                }
            }
        }
    }

    fun verify(archive: File, directory: File): List<File> {
        ZipFile(archive).use { zip ->
            fun read(name: String) = zip.getInputStream(zip.getEntry(name)).use { it.readBytes() }
            val names = zip.entries().asSequence().map { it.name }.toList()
            require(names.size == entries.size && names.toSet() == entries) { "Unexpected or duplicate ZIP entry" }
            for (name in manifest.keys) {
                val data = checked(name, read(name))
                if (name in payloads) {
                    algorithms.forEach { (suffix, algorithm) ->
                        require(read("$name.$suffix").decodeToString() == data.digest(algorithm)) { "Invalid $suffix for $name" }
                    }
                }
                val target = directory.resolve(name)
                target.parentFile.mkdirs()
                target.writeBytes(data)
            }
        }
        return payloads.map(directory::resolve)
    }

    fun describe() = "Central ZIP contains ${entries.size} files (${payloads.size} payloads, " +
        "${payloads.size} signatures, ${entries.size - manifest.size} checksums)."
}

internal fun archiveFile() = File(env("RUNNER_TEMP"), "central.zip")

fun main() = temporary("central") { directory ->
    val manifest = json.readTree(File("build/verified-release.json")).properties().associate { it.key to it.value.asText() }
    val bundle = CentralBundle(manifest, env("RELEASE_VERSION"))
    val archive = directory.resolve("central.zip")
    bundle.pack(File(env("RUNNER_TEMP"), "skrapeit-release-repository"), archive)
    verifySignatures(bundle.verify(archive, directory.resolve("verified")))
    val digest = archive.readBytes().digest()
    Files.copy(archive.toPath(), archiveFile().toPath())
    summary(bundle.describe())
    summary("Verified Central bundle SHA-256 $digest")
    output("sha256", digest)
}

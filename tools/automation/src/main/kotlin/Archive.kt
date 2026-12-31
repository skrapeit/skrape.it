import java.io.File
import java.nio.file.Files
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.nio.file.attribute.PosixFilePermissions
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream

private fun mode(name: String) = when (name) {
    "skrape" -> "755"
    "skrape-worker" -> "555"
    else -> "644"
}

internal typealias Contents = Map<String, ByteArray>

internal fun packTar(archive: File, files: Contents, permissions: (String) -> String = ::mode) {
    TarArchiveOutputStream(GZIPOutputStream(Files.newOutputStream(archive.toPath(), CREATE_NEW).buffered())).use { tar ->
        tar.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX)
        for ((path, bytes) in files.toSortedMap()) {
            val entry = TarArchiveEntry(path).apply {
                size = bytes.size.toLong()
                mode = permissions(path).toInt(8)
                setModTime(0L)
            }
            tar.putArchiveEntry(entry)
            tar.write(bytes)
            tar.closeArchiveEntry()
        }
    }
}

internal fun verifyTarContents(archive: File, files: Contents) {
    val pending = files.keys.toMutableSet()
    TarArchiveInputStream(GZIPInputStream(archive.inputStream().buffered())).use { tar ->
        while (true) {
            val entry = tar.nextEntry ?: break
            val name = entry.name
            require(entry.isFile && !entry.isLink && !entry.isSymbolicLink && !entry.isSparse && entry.isCheckSumOK &&
                pending.remove(name) && entry.mode == mode(name).toInt(8)) { "Unexpected archive member $name" }
            val expected = files.getValue(name)
            require(entry.size == expected.size.toLong() && tar.readNBytes(expected.size).contentEquals(expected)) {
                "Archive differs from built payload at $name"
            }
        }
        require(pending.isEmpty()) { "Missing entries $pending" }
    }
}

internal fun verifyTar(archive: File, files: Contents, destination: File) {
    verifyTarContents(archive, files)
    // Write only known, byte-identical build inputs after verifying every archive member.
    val root = Files.createDirectory(destination.toPath(), PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")))
    for ((name, data) in files) {
        val path = root.resolve(name).normalize()
        require(path.startsWith(root))
        Files.createDirectories(path.parent)
        Files.write(path, data, CREATE_NEW)
        if (name == "skrape") check(path.toFile().setExecutable(true, false))
    }
}

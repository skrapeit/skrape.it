import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import java.util.concurrent.TimeUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import strikt.api.expectThat
import strikt.assertions.*

class SelfHostTest {
    @TempDir lateinit var root: File
    private val directory get() = root.resolve("skrape single file")
    private val binary get() = directory.resolve("renamed skrape")

    @BeforeEach
    fun copySingleFile() {
        File(env("SELF_HOST_BINARY")).copyTo(binary)
        Files.setPosixFilePermissions(binary.toPath(), PosixFilePermissions.fromString("r-xr-xr-x"))
    }

    private fun invoke(vararg args: String, status: Int = 0, via: File = binary): String {
        val out = root.resolve("stdout")
        val err = root.resolve("stderr")
        val builder = ProcessBuilder(via.absolutePath, *args)
            .directory(File("/"))
            .redirectInput(File("/dev/null"))
            .redirectOutput(out)
            .redirectError(err)
        builder.environment().apply {
            clear()
            putAll(mapOf("LANG" to "C", "TZ" to "UTC", "PATH" to "/nonexistent", "TMPDIR" to directory.absolutePath))
        }
        val process = builder.start()
        try {
            expectThat(process.waitFor(10, TimeUnit.SECONDS)).isTrue()
            expectThat(process.exitValue()).isEqualTo(status)
        } finally {
            if (process.isAlive) {
                process.descendants().forEach { it.destroyForcibly() }
                process.destroyForcibly().waitFor()
            }
        }
        if (status != 0) {
            expectThat(out.length()).isEqualTo(0L)
            return err.readText()
        }
        expectThat(err.length()).isEqualTo(0L)
        val result = json.readTree(out)
        val worker = result.required("worker").longValue()
        expectThat(worker).isGreaterThan(0L)
        expectThat(worker).isNotEqualTo(process.pid())
        expectThat(ProcessHandle.of(worker).isPresent).isFalse()
        val zip = args.getOrElse(1) { "10115" }
        val expected = """{"host":${process.pid()},"worker":$worker,"zip":"$zip","clicks":2,"requests":2,"totalMinor":50190}"""
        expectThat(result).isEqualTo(json.readTree(expected))
        return ""
    }

    @Test
    suspend fun freshStateWithOnlyTheRenamedExecutable() {
        invoke("demo")
        invoke("demo", "01067")
        expectThat(directory.listFiles()?.toList()).isEqualTo(listOf(binary))
    }

    @Test
    suspend fun symlinkFromAnUnrelatedWorkingDirectory() {
        val shortcut = directory.resolve("shortcut")
        Files.createSymbolicLink(shortcut.toPath(), binary.toPath().fileName)
        invoke("demo", "20095", via = shortcut)
    }

    @Test
    suspend fun missingPostconditionRejectsStalePrice() {
        expectThat(invoke("missing", status = 1)).contains("worker rejected action")
    }

    @Test
    suspend fun invalidInputIsRejected() {
        for (args in listOf(emptyArray(), arrayOf("demo", "12'34"), arrayOf("demo", "01067", "extra"))) {
            expectThat(invoke(*args, status = 2)).contains("usage:")
        }
    }

    @Test
    suspend fun directWorkerInvocationIsRefused() {
        invoke("--dom-worker", status = 71)
    }
}

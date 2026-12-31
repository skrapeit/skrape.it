import com.fasterxml.jackson.databind.DeserializationFeature
import com.fasterxml.jackson.databind.ObjectMapper
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest

internal val json = ObjectMapper().enable(
    DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY,
    DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS,
    DeserializationFeature.FAIL_ON_TRAILING_TOKENS,
)

internal fun env(key: String) = requireNotNull(System.getenv(key)?.takeIf(String::isNotBlank)) { "Missing $key" }

internal fun summary(message: String) {
    println(message)
    System.getenv("GITHUB_STEP_SUMMARY")?.let { File(it).appendText("$message\n") }
}

internal fun output(key: String, value: String) {
    val line = "$key=$value\n"
    System.getenv("GITHUB_OUTPUT")?.let { File(it).appendText(line) } ?: print(line)
}

internal fun ByteArray.digest(algorithm: String = "SHA-256"): String =
    MessageDigest.getInstance(algorithm).digest(this).toHexString()

internal fun <T> temporary(prefix: String, action: (File) -> T): T {
    val directory = Files.createTempDirectory(prefix).toFile()
    return try {
        action(directory)
    } finally {
        check(directory.deleteRecursively()) { "Could not clean $directory" }
    }
}

internal fun execute(vararg arguments: String, directory: File = File(".")): String {
    val process = ProcessBuilder(*arguments).directory(directory).redirectError(ProcessBuilder.Redirect.INHERIT).start()
    val result = process.inputStream.bufferedReader().use { it.readText() }
    check(process.waitFor() == 0) { "${arguments.first()} failed" }
    return result.trimEnd('\n', '\r')
}

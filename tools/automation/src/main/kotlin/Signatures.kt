import java.io.File
import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

private fun publicKey(home: File, signer: String): File {
    System.getenv("PUBLIC_KEY")?.let { return File(it) }
    val client = HttpClient.newHttpClient()
    val key = home.resolve("public.asc")
    val sources = listOf(
        "https://keyserver.ubuntu.com/pks/lookup?op=get&search=0x$signer",
        "https://keys.openpgp.org/vks/v1/by-fingerprint/$signer",
    )
    for (url in sources) {
        val request = HttpRequest.newBuilder(URI(url)).timeout(Duration.ofSeconds(30)).build()
        try {
            val response = client.send(request, HttpResponse.BodyHandlers.ofByteArray())
            if (response.statusCode() == 200) {
                key.writeBytes(response.body())
                return key
            }
        } catch (_: IOException) {
            println("Public key lookup failed on ${request.uri().host}")
        }
    }
    error("Could not retrieve public key $signer")
}

internal fun validSignature(status: String, signer: String): Boolean {
    val lines = status.lines().filter { it.startsWith("[GNUPG:] VALIDSIG ") }
    // For a signing subkey the final field still identifies the primary.
    return lines.singleOrNull()?.substringAfterLast(' ') == signer
}

internal fun verifySignatures(files: List<File>) = temporary("gnupg") { home ->
    val signer = env("SIGNER").uppercase()
    require(signer.matches(Regex("[0-9A-F]{40}")) && files.isNotEmpty())
    fun gpg(vararg args: String): String {
        val process = ProcessBuilder(
            "gpg", "--homedir", home.path, "--no-options", "--batch", "--quiet", "--no-auto-key-retrieve", *args,
        ).redirectError(home.resolve("diagnostics")).start()
        val status = process.inputStream.bufferedReader().use { it.readText() }
        check(process.waitFor() == 0) { "GnuPG failed for ${args.last()}. Check the public key and signing capability." }
        return status
    }
    gpg("--import", publicKey(home, signer).absolutePath)
    for (payload in files) {
        val result = gpg("--status-fd", "1", "--verify", "$payload.asc", payload.path)
        check(validSignature(result, signer)) { "Unexpected signer for $payload" }
    }
    summary("GnuPG verified ${files.size} signatures against $signer.")
}

fun main() = verifySignatures(listOf(File("tools/signing-check/build/challenge.txt")))

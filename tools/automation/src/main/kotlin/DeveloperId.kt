import java.io.File

// Refer only to a keychain identity. No credentials enter the checkout or Gradle properties.
internal class DeveloperId(private val team: String) {
    init { require(team.matches(Regex("[A-Z0-9]{10}"))) }

    fun notarize(file: File) {
        val response = execute("xcrun", "notarytool", "submit", file.path, "--keychain-profile", "skrape-cli",
            "--output-format", "json", "--wait", "--timeout", "45m")
        val result = json.readTree(response)
        check(result.required("status").asText() == "Accepted") { "Check notarytool log for ${result.path("id")}" }
    }

    private val identity by lazy { selectIdentity(execute("security", "find-identity", "-v", "-p", "codesigning")) }

    internal fun selectIdentity(listing: String): String =
        listing.lines()
            .mapNotNull { Regex("""\b([A-F0-9]{40}) "Developer ID Application: .+ \($team\)"""").find(it)?.groupValues?.get(1) }
            .singleOrNull() ?: error("Expected one valid Developer ID Application identity for $team")

    fun sign(file: File) {
        runTool("codesign", "--force", "--options", "runtime", "--timestamp", "--sign", identity, file.path)
        verify(file)
    }

    fun signDisk(file: File) {
        runTool("codesign", "--timestamp", "--sign", identity, file.path)
        verify(file)
    }

    // Without the leading '=' both codesign and csreq treat the expression as a file name.
    internal val requirement = "=anchor apple generic and certificate leaf[subject.OU] = \"$team\" " +
        "and certificate leaf[field.1.2.840.113635.100.6.1.13] exists"

    fun verify(file: File) {
        runTool("codesign", "--verify", "--strict", "-R", requirement, file.path)
    }
}

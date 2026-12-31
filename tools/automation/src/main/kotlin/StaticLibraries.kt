import java.io.File

private val staticLibraries = json.readTree(File("cli/release/static-libraries.json"))

internal fun staticInventory(target: String, archives: List<String>): List<Map<String, Any>> {
    val pins = staticLibraries.required(target)
    val expected = pins.properties().map { (name, entry) -> "$name ${entry.required("sha256").asText()}" }
    require(archives.sorted() == expected.sorted()) {
        "Unreviewed native HTTP libraries for $target. Check static versions, licenses and SHA-256."
    }
    return pinnedInventory(target)
}

internal fun pinnedInventory(target: String): List<Map<String, Any>> =
    staticLibraries.required(target).properties().map { (name, item) ->
        val license = when (item.required("license").asText()) {
            "curl" -> "curl"
            "nghttp2" -> "MIT"
            "openssl" -> "Apache-2.0"
            else -> error("Missing license for $name")
        }
        mapOf(
            "type" to "library", "name" to name.removeSuffix(".a"), "version" to item.required("version").asText(),
            "hashes" to listOf(mapOf("alg" to "SHA-256", "content" to item.required("sha256").asText())),
            "licenses" to listOf(mapOf("license" to mapOf("id" to license))),
        )
    }

internal fun staticNotices(target: String): Contents {
    val files = mutableMapOf<String, ByteArray>()
    for (entry in staticLibraries.required(target)) {
        val name = entry.required("license").asText()
        val path = "licenses/$name.txt"
        files["notices/$name.txt"] = File("cli/release", path).readBytes().also { require(it.isNotEmpty()) }
    }
    return files
}

import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.Base64
import java.util.UUID

internal fun interface Portal {
    fun post(endpoint: String, body: ByteArray, type: String): String
}

private class Central : Portal {
    private val client = HttpClient.newHttpClient()
    private val token = Base64.getEncoder().encodeToString((env("CENTRAL_USERNAME") + ":" + env("CENTRAL_PASSWORD")).toByteArray())

    override fun post(endpoint: String, body: ByteArray, type: String): String {
        val request = HttpRequest.newBuilder(URI("https://central.sonatype.com/api/v1/publisher/$endpoint"))
            .timeout(Duration.ofMinutes(5))
            .header("Authorization", "Bearer $token")
            .header("Content-Type", type)
            .POST(HttpRequest.BodyPublishers.ofByteArray(body))
            .build()
        val response = client.send(request, HttpResponse.BodyHandlers.ofString())
        check(response.statusCode() in 200..299) { "Central returned HTTP ${response.statusCode()}" }
        return response.body()
    }
}

internal fun publish(bundle: ByteArray, digest: String, portal: Portal, pause: () -> Unit = { Thread.sleep(10_000) }) {
    require(bundle.digest() == digest) { "Central bundle changed after verification" }
    val boundary = UUID.randomUUID().toString()
    val prefix = "--$boundary\r\nContent-Disposition: form-data; name=\"bundle\"; filename=\"central.zip\"\r\n" +
        "Content-Type: application/zip\r\n\r\n"
    val body = prefix.toByteArray() + bundle + "\r\n--$boundary--\r\n".toByteArray()
    // Never retry a submission. A timeout may already have created a deployment.
    val id = portal.post("upload?publishingType=AUTOMATIC", body, "multipart/form-data; boundary=$boundary").trim()
    require(UUID.fromString(id).toString() == id) { "Unexpected deployment ID" }
    println("Central deployment $id")
    repeat(120) {
        val response = portal.post("status?id=$id", byteArrayOf(), "application/json")
        val status = json.readTree(response)
        check(status.path("deploymentId").asText() == id) { "Unexpected deployment ID" }
        when (val state = status.path("deploymentState").asText()) {
            "PUBLISHED" -> return summary("Published $id")
            "PENDING", "VALIDATING", "VALIDATED", "PUBLISHING" -> pause()
            else -> error("Check Central deployment $id ($state)")
        }
    }
    error("Check Central deployment $id before retrying")
}

fun main() = publish(archiveFile().readBytes(), env("VERIFIED_SHA256"), Central())

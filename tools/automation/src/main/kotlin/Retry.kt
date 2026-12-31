import com.fasterxml.jackson.databind.JsonNode
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

private const val REPO = "skrapeit/skrape.it"
internal const val NOT_ACQUIRED = "The job was not acquired by Runner of type hosted even after multiple attempts"

// Reruns include dependent jobs, which may need an artifact from the first attempt.
private val prerequisites = mapOf(
    ".github/workflows/build.yml" to mapOf("staged_publications" to null, "published_consumer (ios)" to "staged-maven-repository"),
    ".github/workflows/native-contracts.yml" to mapOf("contracts" to null),
    ".github/workflows/cli-native.yml" to mapOf(
        "build (macos-26, macosArm64, MacosArm64)" to "probe-ubuntu-24.04",
        "offline (macos-26)" to "probe-macos-26",
    ),
    ".github/workflows/cli-preview.yml" to mapOf("package (macos-26, macosArm64, MacosArm64)" to null),
)

private fun JsonNode.text(name: String) = path(name).textValue()

internal class Retry(private val get: (String) -> JsonNode) {
    fun eligibleJob(id: Long): Long? {
        val run = get("actions/runs/$id")
        val allowed = prerequisites[run.text("path")] ?: return null
        val number = run.path("pull_requests").singleOrNull()?.path("number")?.longValue() ?: return null
        if (run.text("event") != "pull_request" || run.text("conclusion") != "failure" ||
            run.path("head_repository").text("full_name") != REPO || !firstAttempt(run, id)) return null

        val page = get("actions/runs/$id/jobs?per_page=100")
        val jobs = page.path("jobs")
        if (page.path("total_count").intValue() != jobs.size()) return null
        val job = jobs.singleOrNull { it.text("conclusion") !in setOf("success", "skipped") } ?: return null
        val name = job.text("name")
        if (name !in allowed || !unassigned(job)) return null
        allowed[name]?.let { if (!available(run, it)) return null }
        if (!current(run, number)) return null
        return job.path("id").longValue()
    }

    private fun firstAttempt(run: JsonNode, id: Long) =
        run.path("id").longValue() == id && run.path("run_attempt").intValue() == 1 && run.text("status") == "completed"

    private fun unassigned(job: JsonNode): Boolean {
        if (job.path("labels").singleOrNull()?.textValue() != "macos-26" ||
            job.text("status") != "completed" || job.text("conclusion") != "cancelled" ||
            job.path("runner_id").asLong() != 0L || !job.text("runner_name").isNullOrEmpty() ||
            !job.path("steps").isArray || !job.path("steps").isEmpty) return false
        val annotations = get("check-runs/${job.path("id").longValue()}/annotations?per_page=100")
        return annotations.size() < 100 &&
            annotations.singleOrNull { it.text("annotation_level") == "failure" }?.text("message") == NOT_ACQUIRED
    }

    private fun available(run: JsonNode, name: String): Boolean {
        val page = get("actions/runs/${run["id"]}/artifacts?name=$name")
        val artifact = page.path("artifacts").singleOrNull() ?: return false
        val source = artifact.path("workflow_run")
        return page.path("total_count").intValue() == 1 && artifact.text("name") == name &&
            !artifact.path("expired").asBoolean(true) && artifact.path("size_in_bytes").longValue() > 0 &&
            source.path("id") == run.path("id") && source.text("head_sha") == run.text("head_sha")
    }

    private fun current(run: JsonNode, number: Long): Boolean {
        val pr = get("pulls/$number")
        val head = pr.path("head")
        if (pr.text("state") != "open" || pr.path("base").text("ref") != "master" ||
            head.path("repo").text("full_name") != REPO || head.text("sha") != run.text("head_sha") ||
            head.text("ref") != run.text("head_branch")) return false
        val branch = URLEncoder.encode(run.text("head_branch"), StandardCharsets.UTF_8)
        val page = get("actions/workflows/${run["workflow_id"]}/runs?event=pull_request&branch=$branch&per_page=1")
        return firstAttempt(page.path("workflow_runs").path(0), run.path("id").longValue())
    }
}

fun main() {
    val run = env("RUN_ID").toLong()
    val retry = Retry { json.readTree(execute("gh", "api", "repos/$REPO/$it")) }
    val job = retry.eligibleJob(run) ?: return println("Run $run does not qualify for an automatic retry.")
    println("Retrying unassigned macOS job $job in run $run and its dependants.")
    execute("gh", "api", "--method", "POST", "repos/$REPO/actions/jobs/$job/rerun")
}

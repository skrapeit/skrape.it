import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.assertions.*

class RetryTest {
    private val run = """{"id":1,"workflow_id":7,"event":"pull_request","run_attempt":1,"status":"completed",
        "conclusion":"failure","path":".github/workflows/native-contracts.yml","head_repository":{"full_name":"skrapeit/skrape.it"},
        "head_branch":"feat/467","head_sha":"abc","pull_requests":[{"number":515}]}"""
    private val jobs = """{"total_count":3,"jobs":[{"id":12,"name":"contracts","status":"completed","conclusion":"cancelled",
        "runner_id":0,"runner_name":"","steps":[],"labels":["macos-26"]},{"conclusion":"skipped"},{"conclusion":"success"}]}"""
    private val annotations = """[{"annotation_level":"failure","message":"$NOT_ACQUIRED"},{"annotation_level":"notice"}]"""
    private val pr = """{"state":"open","base":{"ref":"master"},"head":{"repo":{"full_name":"skrapeit/skrape.it"},
        "ref":"feat/467","sha":"abc"}}"""
    private val latest = """{"workflow_runs":[{"id":1,"run_attempt":1,"status":"completed"}]}"""
    private val responses = mutableMapOf(
        "actions/runs/1" to run, "actions/runs/1/jobs?per_page=100" to jobs,
        "check-runs/12/annotations?per_page=100" to annotations, "pulls/515" to pr,
        "actions/workflows/7/runs?event=pull_request&branch=feat%2F467&per_page=1" to latest,
    )

    private fun eligible(from: String = "", to: String = "") = Retry {
        json.readTree(responses.getValue(it).replace(from, to))
    }.eligibleJob(1)

    @Test
    fun onlyRetriesUnassignedHostedMacsOnTheLatestPr() {
        expectThat(eligible()).isEqualTo(12L)
        for ((key, value) in listOf(
            "pull_request" to "push", "native-contracts" to "release", "skrapeit/skrape.it" to "other/repo",
            "\"run_attempt\":1" to "\"run_attempt\":2", "open" to "closed", "master" to "other",
            "\"sha\":\"abc\"" to "\"sha\":\"newer\"", "\"ref\":\"feat" to "\"ref\":\"new",
            latest to latest.replace("\"id\":1", "\"id\":2"), latest to latest.replace("completed", "queued"),
            "contracts\"" to "other\"", "macos-26" to "ubuntu", "\"runner_id\":0" to "\"runner_id\":42",
            "\"runner_name\":\"\"" to "\"runner_name\":\"host\"", "[]" to "[{}]", "cancelled" to "timed_out",
            "skipped" to "failure", "\"total_count\":3" to "\"total_count\":101", NOT_ACQUIRED to "cancelled",
            "notice" to "failure", "failure" to "notice",
        )) expectThat(eligible(key, value)).isNull()
    }

    @Test
    fun requiresTheExactArtifactForDependants() {
        for ((workflow, job, name) in listOf(
            Triple("build", "published_consumer (ios)", "staged-maven-repository"),
            Triple("cli-native", "offline (macos-26)", "probe-macos-26"),
            Triple("cli-native", "build (macos-26, macosArm64, MacosArm64)", "probe-ubuntu-24.04"),
        )) {
            responses["actions/runs/1"] = run.replace("native-contracts", workflow)
            responses["actions/runs/1/jobs?per_page=100"] = jobs.replace("contracts", job)
            responses["actions/runs/1/artifacts?name=$name"] = """{"total_count":1,"artifacts":[{"name":"$name",
                "expired":false,"size_in_bytes":8,"workflow_run":{"id":1,"head_sha":"abc"}}]}"""
            expectThat(eligible()).isEqualTo(12L)
            for ((key, value) in listOf("false" to "true", ":8" to ":0", name to "other", "\"total_count\":1" to "\"total_count\":0",
                "\"id\":1,\"head_sha\"" to "\"id\":2,\"head_sha\"")) expectThat(eligible(key, value)).isNull()
        }
    }
}

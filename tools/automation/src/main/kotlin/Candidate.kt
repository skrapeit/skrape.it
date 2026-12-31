private val release = Regex("""\d+\.\d+\.\d+(?:-[0-9A-Za-z]+(?:[.-][0-9A-Za-z]+)*)?""")
internal fun String.isRelease() = matches(release) && !endsWith("-SNAPSHOT", ignoreCase = true)

internal fun checkCandidate(ref: String, sha: String, commit: String, version: String, head: String) {
    require(ref == "refs/heads/master" && sha == head && commit == sha && version.isRelease()) {
        "Expected an exact release version and the full SHA of the checked-out master commit."
    }
}

fun main() {
    val version = env("CANDIDATE_VERSION")
    val sha = env("GITHUB_SHA")
    checkCandidate(env("GITHUB_REF"), sha, env("CANDIDATE_COMMIT"), version, execute("git", "rev-parse", "HEAD"))
    summary("Verified it.skrape:skrapeit:$version at $sha")
}

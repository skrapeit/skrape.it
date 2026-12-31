import java.io.File
import org.junit.jupiter.api.Test
import strikt.api.expectThrows
import org.junit.jupiter.api.io.TempDir
import strikt.api.expectThat
import strikt.assertions.*

class HistoryTest {
    @TempDir lateinit var root: File

    private val author by lazy { execute("git", "log", "-1", "--format=%an") }
    private val email by lazy { execute("git", "log", "-1", "--format=%ae") }

    private fun git(vararg args: String) = execute(
        "git", "-c", "user.name=$author", "-c", "user.email=$email",
        "-c", "commit.gpgsign=false", *args, directory = root,
    )

    private fun commit(subject: String, vararg files: String) {
        for (path in files) root.resolve(path).apply {
            parentFile.mkdirs()
            appendText(subject)
        }
        git("add", ".")
        git("commit", "-qm", subject)
    }

    @Test
    suspend fun separatesCliTagsAndSubjectsFromLibraryHistory() {
        val history = History(root)
        git("init", "-q")
        commit("Initial library", "lib")
        expectThrows<IllegalStateException> { history.previous() }
        git("tag", "2.0.0-rc.2")
        commit("feat(cli): preview", "cli/app", "skills/skrape-cli/SKILL.md")
        git("tag", "-a", "cli-v0.1.0", "-m", "Local preview")
        expectThat(history.previous()).isEqualTo("2.0.0-rc.2")
        expectThat(history.changed(history.previous())).isFalse()
        commit("fix: library", "lib")
        git("tag", "cli-v0.1.1")
        expectThat(history.changed(history.previous())).isTrue()
        expectThat(history.subjects(history.previous())).isEqualTo(listOf("fix: library"))
        git("tag", "v2.0.0")
        commit("check CLI", "tools/verification/check-cli-dom.sh", "tools/cli-evaluation/study.py",
            ".github/workflows/native-contracts.yml", "docs/2.0/architecture.md", "README.md")
        expectThat(history.previous()).isEqualTo("v2.0.0")
        expectThat(history.changed(history.previous())).isFalse()
        commit("fix: library\n\nBREAKING CHANGE: remove an old format", "lib")
        git("tag", "cli-v0.2.0")
        expectThat(history.subjects(history.previous())).isEqualTo(listOf("feat!: breaking library change"))
        commit("ci: tooling", "build-logic/publishing/build.gradle.kts", "tools/automation/build.gradle.kts", ".github/workflows/build.yml",
            ".github/scripts/library-base.sh", "CONTRIBUTE.md", ".github/workflows/check-signing.yml")
        expectThat(history.changed(history.previous(), "HEAD^")).isFalse()
        expectThat(history.changed(history.previous())).isTrue()
        commit("fix: library with CLI changes", "lib", "cli/app")
        expectThat(history.changed(history.previous(), "HEAD^")).isTrue()
        expectThat(history.subjects(history.previous()).first()).isEqualTo("fix: library with CLI changes")
        git("mv", "lib", "cli/renamed")
        git("commit", "-qm", "move library")
        expectThat(history.changed(history.previous(), "HEAD^")).isTrue()
    }

    @Test
    fun usesTheSameSelectorForReleasesAndSnapshots() {
        val release = File(".github/workflows/release.yml").readText()
        val snapshot = File(".github/workflows/build.yml").readText()
        for (workflow in listOf(release, snapshot)) {
            expectThat(workflow).contains("tools/automation libraryBase")
            expectThat(workflow).contains("current-version: $" + "{{ steps.previous_tag.outputs.tag }}")
        }
        for (key in listOf("fromTag", "branch")) expectThat(release).contains("$key: $" + "{{ steps.previous_tag.outputs.tag }}")
        expectThat(release).contains("additionalCommits: $" + "{{ steps.previous_tag.outputs.subjects }}")
        expectThat(release.lines().count { "if: steps.previous_tag.outputs.changed == 'true'" in it }).isEqualTo(3)
    }

    @Test
    fun validatesTheExactRehearsedCommitAndVersion() {
        fun candidate(ref: String = "refs/heads/master", commit: String = "abc", version: String = "2.0.0-rc.3") =
            checkCandidate(ref, "abc", commit, version, "abc")
        candidate()
        expectThrows<IllegalArgumentException> { candidate(commit = "ab") }
        expectThrows<IllegalArgumentException> { candidate(ref = "refs/tags/test") }
        for (bad in listOf("v2.0.0", "2.0.0-SNAPSHOT", "", "2.0.0-rc..2")) {
            expectThrows<IllegalArgumentException> { candidate(version = bad) }
        }
    }

    @Test
    fun onlyKnownDocsAndReportsCanSkipFullCi() {
        val docs = listOf("docs/2.0/browser-support.md", ".github/ISSUE_TEMPLATE/bug_report.md", "browser/dom/README.md",
            "examples/browser-poc/browser-comparison.csv", "examples/browser-poc/browser-comparison-runs.csv")
        expectThat(reportsOnly(docs)).isTrue()
        expectThat(reportsOnly(emptyList())).isFalse()
        for (name in listOf("gradle/target-docs/README.md", "cli/release/QUICKSTART.md", "skills/skrape-cli/SKILL.md",
            "docs/2.0/build.gradle.kts", ".github/workflows/build.yml", "examples/browser-poc/other.csv",
            "browser/dom/worker/WPT-LICENSE.md", "examples/browser-poc/src/test/resources/README.md")) {
            expectThat(reportsOnly(docs + name)).isFalse()
        }
        expectThat(changedFiles("unknown") { "base" }).isEmpty()
        val paths = changedFiles("base") {
            if (it.first() == "rev-parse") "base" else {
                expectThat("--no-renames" in it).isTrue()
                "src/code.kt\u0000docs/new\nname.md\u0000"
            }
        }
        expectThat(paths).isEqualTo(listOf("src/code.kt", "docs/new\nname.md"))
        expectThat(reportsOnly(paths)).isFalse()
    }

    @Test
    fun portableYarnLockKeepsPatchedMinimatch() {
        val lock = File("browser/dom/portable/kotlin-js-store/yarn.lock").readText()
        val versions = Regex("^\"?minimatch@.*:\n  version \"([^\"]+)\"", RegexOption.MULTILINE)
            .findAll(lock).map { it.groupValues[1] }.toList()
        expectThat(versions).isNotEmpty()
        for (version in versions) {
            val (major, minor, patch) = version.split('.').map(String::toInt)
            expectThat(major > 11 || major == 11 && (minor > 0 || patch >= 25)).isTrue()
        }
    }
}

import java.io.File
import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.assertions.contains
import strikt.assertions.isEmpty

class WorkflowCheckoutTest {
    @Test
    suspend fun retryCanCompileTheTrustedAutomationBuild() {
        verifyCheckout("retry-macos")
    }

    @Test
    suspend fun signingCanCompileTheVerifierAndRunTheIsolatedChallenge() {
        verifyCheckout("check-signing", "tools/signing-check")
    }

    private fun verifyCheckout(workflow: String, vararg extra: String) {
        val source = File(".github/workflows/$workflow.yml").readText()
        expectThat(source).contains("persist-credentials: false")
        expectThat(source).contains("sparse-checkout-cone-mode: false")

        // Non-cone sparse checkout includes the paths matched by Git's ignore patterns.
        val patterns = source.substringAfter("sparse-checkout: |").lineSequence().drop(1)
            .map(String::trim).takeWhile { it.startsWith('/') || it.startsWith('!') }
            .map { "--exclude=$it" }.toList()
        val included = execute("git", "ls-files", "--cached", "--ignored", *patterns.toTypedArray()).lines().toSet()
        val required = execute(
            "git", "ls-files", "--", "gradlew", "gradle/wrapper", "gradle/libs.versions.toml",
            "build-logic/settings.gradle.kts", "build-logic/conventions/build.gradle.kts",
            "build-logic/publishing/build.gradle.kts", "build-logic/publishing/src/main",
            "cli/release/build.gradle.kts", "cli/release/agents/release.json",
            "tools/automation/settings.gradle.kts", "tools/automation/build.gradle.kts",
            "tools/automation/src/main", *extra,
        ).lines()
        expectThat(required - included).isEmpty()
    }
}

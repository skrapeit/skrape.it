import java.io.File
import java.util.UUID

private val exclusions = listOf(
    "cli/**", "skills/skrape-cli/**", "tools/verification/check-cli-*.sh", "tools/verification/check-native-contracts.sh",
    ".github/workflows/native-contracts.yml", ".github/workflows/cli-*.yml", "README.md", "docs/2.0/*.md",
    "build-logic/publishing/**", "docs/cli/**", "tools/cli-evaluation/**", "tools/automation/**", "tools/signing-check/**",
)

// Keep CI-only changes out of snapshots. A mixed push still includes every changed library path.
private val automation = listOf(
    ".github/scripts/**", ".github/workflows/*.yml", "CONTRIBUTE.md", "examples/browser-poc/**",
    "tools/verification/check-native-*.sh", "docs/decisions/*.md", "browser/dom/worker/self-host/**",
)

internal class History(private val directory: File) {
    private fun git(vararg args: String) = execute("git", *args, directory = directory)
    private fun paths(excluded: List<String>) = (listOf("--", ".") + excluded.map { ":(exclude)$it" }).toTypedArray()

    fun previous(): String {
        val tags = git("tag", "--merged", "HEAD", "--list").lines().filter { it.removePrefix("v").isRelease() }
        check(tags.isNotEmpty()) { "Missing library tag. A complete repository history is required." }
        val matches = tags.flatMap { listOf("--match", it) }
        return git("describe", "--tags", "--first-parent", "--abbrev=0", *matches.toTypedArray(), "HEAD")
    }

    fun changed(tag: String, before: String? = null): Boolean {
        val paths = if (before == null) exclusions else exclusions + automation
        return git("diff", "--no-renames", "--name-only", "-z", before ?: tag, "HEAD", *paths(paths)).isNotEmpty()
    }

    fun subjects(tag: String): List<String> {
        val messages = git("log", "--no-merges", "-z", "--format=%B", "$tag..HEAD", *paths(exclusions))
        val breaking = Regex("^BREAKING[ -]CHANGE: ", RegexOption.MULTILINE)
        return messages.split('\u0000').filter(String::isNotBlank).map { message ->
            if (breaking.containsMatchIn(message.substringAfter('\n', ""))) {
                "feat!: breaking library change"
            } else {
                message.lineSequence().first()
            }
        }
    }
}

fun main() {
    val history = History(File("."))
    val tag = history.previous()
    output("tag", tag)
    val pushBefore = System.getenv("PUSH_BEFORE")?.takeIf(String::isNotEmpty)
    output("changed", history.changed(tag, pushBefore).toString())
    if (pushBefore == null) {
        val delimiter = UUID.randomUUID().toString()
        val subjects = history.subjects(tag).joinToString("\n")
        File(env("GITHUB_OUTPUT")).appendText("subjects<<$delimiter\n$subjects\n$delimiter\n")
    }
}

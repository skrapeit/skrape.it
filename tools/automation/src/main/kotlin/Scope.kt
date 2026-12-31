private val reports = setOf(
    "README.md", "CONTRIBUTE.md", "AGENTS.md", ".agents/skills/skrapeit-kotlin/SKILL.md",
    "browser/dom/reference.md", "browser/dom/portable/README.md",
    "cli/README.md", "cli/dom/session.md", "cli/http/listings.md",
    "cli/contracts/studio/README.md", "cli/examples/four-shops/README.md",
    "examples/README.md", "examples/browser-poc/benchmark.md", "examples/browser-poc/browser-comparison.md",
    "examples/browser-poc/browser-comparison.csv", "examples/browser-poc/browser-comparison-runs.csv",
    "html-parser/README.md", "html-parser/measurements/README.md", "skills/skrapeit/SKILL.md",
    "tools/cli-evaluation/README.md", "tools/parser-conformance/README.md",
)

internal fun reportsOnly(paths: List<String>) = paths.isNotEmpty() && paths.all { path ->
    path in reports ||
        ((path.startsWith("docs/") || path.startsWith(".github/ISSUE_TEMPLATE/")) && path.endsWith(".md")) ||
        path.matches(Regex("""(browser|cli|examples|extension)/[^/]+/README\.md"""))
}

internal fun changedFiles(base: String, git: (List<String>) -> String): List<String> {
    val parent = runCatching { git(listOf("rev-parse", "--verify", "HEAD^1")) }.getOrNull()
    if (parent != base) return emptyList()
    return git(listOf("diff", "--no-renames", "--name-only", "-z", "HEAD^1", "HEAD"))
        .split('\u0000').filter(String::isNotEmpty)
}

fun main() {
    val paths = changedFiles(env("BASE_SHA")) { execute("git", *it.toTypedArray()) }
    output("reports_only", reportsOnly(paths).toString())
}

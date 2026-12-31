import java.io.File
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

private val fence = Regex("(?ms)^ *```[^\n]*\n.*?^ *``` *$")
private val link = Regex("""(?m)\]\(([^\s)]+)|^ *\[[^\]\n]+]:\s+(\S+)""")
private val heading = Regex("""(?m)^#+ (.*)$""")
private fun decode(text: String) = URLDecoder.decode(text.replace("+", "%2B"), StandardCharsets.UTF_8)

internal class Links(root: File) {
    private val checkout = root.canonicalFile.toPath()
    private val headings = mutableMapOf<File, Set<String>>()

    private fun local(file: File): File {
        val path = file.canonicalFile
        require(path.toPath().startsWith(checkout)) { "Link escapes checkout at $file" }
        return path
    }

    private fun anchors(page: File) = headings.getOrPut(page) {
        heading.findAll(page.readText().replace(fence, "")).map {
            it.groupValues[1].replace(Regex("""(?U)[^\w -]"""), "").trim().lowercase().replace(" ", "-")
        }.toSet()
    }

    fun check(page: File) {
        val markdown = local(page).readText().replace(fence, "").replace(Regex("`[^`\n]*`"), "")
        for (match in link.findAll(markdown)) {
            val href = (match.groups[1] ?: match.groups[2]!!).value.trim('<', '>')
            if (href == "\${documentation}" || Regex("""^[\w+.-]+:|^//""").containsMatchIn(href)) continue
            val name = decode(href.substringBefore('#').substringBefore('?'))
            val target = local(if (name.isEmpty()) page else page.resolveSibling(name))
            require(target.exists()) { "$page missing target $href" }
            val fragment = decode(href.substringAfter('#', ""))
            if (fragment.isNotEmpty() && target.extension == "md") {
                require(fragment in anchors(target)) { "$page missing heading $href" }
            }
        }
    }
}

fun main() {
    val pages = execute("git", "ls-files", "-z", "--", "*.md").split('\u0000').filter(String::isNotEmpty)
    val links = Links(File("."))
    pages.map(::File).filter(File::isFile).forEach(links::check)
    ComparisonTables().check()
    println("Checked links in ${pages.size} Markdown files and browser comparison tables.")
}

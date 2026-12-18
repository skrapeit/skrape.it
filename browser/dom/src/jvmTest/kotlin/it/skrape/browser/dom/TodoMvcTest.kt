package it.skrape.browser.dom

import it.skrape.browser.BrowserRequest
import it.skrape.browser.Key
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.DynamicTest.dynamicTest
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.TestFactory
import org.junit.jupiter.api.condition.EnabledOnOs
import org.junit.jupiter.api.condition.OS
import strikt.api.expectThat
import strikt.assertions.contains
import strikt.assertions.isEmpty
import strikt.assertions.isNull
import java.util.zip.ZipFile
import kotlin.time.Duration.Companion.seconds

private const val ORIGIN = "https://todomvc.invalid"
private const val INPUT = """input.new-todo, input#new-todo, input[placeholder*="needs to be done"]"""
private const val TOGGLE = "input.toggle, .todo-list li input[type=checkbox], li input[type=checkbox]"
private const val TASK = "Read skrape{it} docs"

private val classic = listOf(
    "backbone", "emberjs", "javascript-es5", "javascript-es6", "jquery", "preact", "react", "react-redux",
)
private val modules = listOf("angular", "lit", "svelte", "vue", "web-components")

@Tag("dom-runtime")
internal class TodoMvcTest {
    @TestFactory
    fun quickJs() = scenarios(ScriptEngine.QUICK_JS, classic + modules)

    @TestFactory
    @EnabledOnOs(OS.MAC)
    fun javaScriptCore() = scenarios(ScriptEngine.JAVA_SCRIPT_CORE, classic)

    private fun scenarios(engine: ScriptEngine, apps: List<String>) = apps.map { app ->
        dynamicTest("$app creates, completes and reopens a todo") {
            val path = when (app) {
                "angular" -> "angular/dist/browser"
                "emberjs" -> "emberjs/todomvc/dist"
                else -> "$app/dist"
            }
            val request = BrowserRequest("$ORIGIN/examples/$path/").apply {
                actions {
                    fill(INPUT, TASK)
                    press(Key.Enter)
                    javascript(checkTodo(completed = false))
                    click(TOGGLE)
                    javascript(checkTodo(completed = true))
                    click(TOGGLE)
                    javascript(checkTodo(completed = false))
                    javascript("document.title = 'Reopened'")
                }
            }
            ZipFile(System.getProperty("todoMvc.archive")).use { archive ->
                val files = TodoMvcFiles(archive)
                val page = files.read(request.url + "index.html")
                val result = runBlocking {
                    withTimeout(5.seconds) {
                        BundledRenderer(engine).render(request.url, page, request.steps, files)
                    }
                }
                expectThat(result.scriptErrors).isEmpty()
                expectThat(result.navigation).isNull()
                expectThat(result.html).contains("<title>Reopened</title>")
            }
        }
    }

    // Read the app's own count as well as the checkbox. Native activation alone flips checked.
    private fun checkTodo(completed: Boolean) = """
        const roots = [document]
        for (const root of roots) {
            for (const node of root.querySelectorAll('*')) if (node.shadowRoot) roots.push(node.shadowRoot)
        }
        const all = selector => roots.flatMap(root => Array.from(root.querySelectorAll(selector)))
        const items = all('$TOGGLE')
        const labels = all('label,.todo-item-text').filter(node => node.textContent.trim() === '$TASK')
        const count = all('.todo-count,.todo-status')[0]?.textContent.trim()
        if (items.length !== 1 || labels.length !== 1) throw Error('Expected one named todo')
        if (items[0].checked !== $completed) throw Error('Expected checked=$completed')
        if (parseInt(count, 10) !== ${if (completed) 0 else 1}) throw Error('Unexpected remaining count ' + count)
    """.trimIndent()
}

/** Resolve only entries of the pinned distribution. No network fallback, extraction or source rewriting. */
private class TodoMvcFiles(private val archive: ZipFile) : DocumentServices {
    private val root = archive.entries().nextElement().name.substringBefore('/')

    fun read(url: String): String = checkNotNull(lookup(url)) { "Missing TodoMVC fixture $url" }

    private fun lookup(url: String): String? {
        if (!url.startsWith("$ORIGIN/")) return null
        return archive.getEntry("$root${url.removePrefix(ORIGIN)}")?.let { entry ->
            archive.getInputStream(entry).bufferedReader().use { it.readText() }
        }
    }

    override suspend fun resource(url: String): String? = lookup(url)
    override fun cookies(): String = ""
    override fun setCookie(value: String) = Unit
}

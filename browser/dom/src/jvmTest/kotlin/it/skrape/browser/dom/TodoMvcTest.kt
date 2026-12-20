package it.skrape.browser.dom

import it.skrape.browser.BrowserRequest
import it.skrape.browser.Key
import it.skrape.core.htmlDocument
import it.skrape.fixtures.TodoMvc
import it.skrape.matchers.toBe
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.AutoClose
import org.junit.jupiter.api.DynamicTest.dynamicTest
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.TestFactory
import strikt.api.expectThat
import strikt.assertions.isEmpty
import strikt.assertions.isNull
import java.io.File
import kotlin.time.Duration.Companion.seconds

private const val ORIGIN = "https://todomvc.invalid"
private const val INPUT = """input.new-todo, input#new-todo, input[placeholder*="needs to be done"]"""
private const val TOGGLE = "input.toggle, .todo-list li input[type=checkbox], li input[type=checkbox]"
private const val TASK = "Read skrape{it} docs"

@Tag("dom-runtime")
internal class TodoMvcTest {
    @AutoClose
    private val archive = TodoMvc(File(System.getProperty("todoMvc.archive")))

    @TestFactory
    fun scenarios() = TodoMvc.apps.map { (app, path) ->
        dynamicTest("$app creates, completes and reopens a todo") {
            val request = BrowserRequest(ORIGIN + path).apply {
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
            val page = checkNotNull(archive.read(path)).decodeToString()
            val result = runBlocking {
                withTimeout(5.seconds) {
                    BundledRenderer().render(request.url, page, request.steps, TodoMvcFiles(archive))
                }
            }
            expectThat(result.scriptErrors).isEmpty()
            expectThat(result.navigation).isNull()
            htmlDocument(result.html).titleText toBe "Reopened"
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
private class TodoMvcFiles(private val archive: TodoMvc) : DocumentServices {
    override suspend fun resource(url: String): String? =
        if (url.startsWith("$ORIGIN/")) archive.read(url.removePrefix(ORIGIN))?.decodeToString() else null

    override fun cookies(): String = ""
    override fun setCookie(value: String) = Unit
}

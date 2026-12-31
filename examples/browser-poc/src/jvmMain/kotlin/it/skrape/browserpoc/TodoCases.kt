package it.skrape.browserpoc

import it.skrape.browser.BrowserActions
import it.skrape.browser.BrowserRequest
import it.skrape.browser.Key
import it.skrape.browser.htmlDocument
import it.skrape.fixtures.TodoMvc

private const val INPUT = """input.new-todo, input#new-todo, input[placeholder*="needs to be done"]"""
private const val TOGGLE = "input.toggle, .todo-list li input[type=checkbox], li input[type=checkbox]"
private const val TASK = "Read skrape{it} docs"

internal fun todoCases(baseUrl: String): List<ComparisonCase> = TodoMvc.apps.map { (app, path) ->
    val request = BrowserRequest(baseUrl + path).apply {
        actions {
            // jQuery ships a static input and binds its Enter handler in a later ready callback.
            if (app == "jquery") waitFor("#appIsReady")
            fill(INPUT, TASK)
            press(Key.Enter)
            awaitTodo("created", completed = false)
            click(TOGGLE)
            awaitTodo("completed", completed = true)
            click(TOGGLE)
            awaitTodo("reopened", completed = false)
        }
    }
    ComparisonCase("todo-$app", request) { snapshot ->
        // Shadow trees are absent from serialized HTML. Each marker records a live observation.
        snapshot.htmlDocument {
            findSingle("html[data-todo-created='1'][data-todo-completed='0'][data-todo-reopened='1']")
        }
    }
}

// Native activation flips checked before some apps update their own remaining count.
private fun BrowserActions.awaitTodo(phase: String, completed: Boolean) {
    val marker = "data-todo-$phase"
    val expected = if (completed) 0 else 1
    javascript("""
        let attempts = 100;
        const sample = () => {
            const roots = [document];
            for (const root of roots) {
                for (const node of root.querySelectorAll('*')) {
                    if (node.shadowRoot) roots.push(node.shadowRoot);
                }
            }
            const all = selector => roots.flatMap(root => Array.from(root.querySelectorAll(selector)));
            const items = all('$TOGGLE');
            const labels = all('label,.todo-item-text').filter(node => node.textContent.trim() === '$TASK');
            const remaining = parseInt(all('.todo-count,.todo-status')[0]?.textContent.trim(), 10);
            if (items.length === 1 && labels.length === 1 && items[0].checked === $completed && remaining === $expected) {
                document.documentElement.setAttribute('$marker', String(remaining));
            } else if (--attempts > 0) {
                setTimeout(sample, 10);
            } else {
                document.documentElement.setAttribute('$marker', 'mismatch');
            }
        };
        sample();
    """.trimIndent())
    waitFor("html[$marker]")
    javascript("""
        if (document.documentElement.getAttribute('$marker') !== '$expected') {
            throw Error('Expected one named todo after $phase with checked=$completed and $expected remaining');
        }
    """.trimIndent())
}

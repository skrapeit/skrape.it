package it.skrape.script.host

import it.skrape.internal.parser.Parser
import it.skrape.internal.parser.nodes.select
import it.skrape.script.port.Resource
import it.skrape.script.runtime.QuickJs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WorkerModeTest {
    @Test
    fun acceptsOnlyTheTwoExplicitProfileFormsAlongsideTheOriginalModes() {
        assertEquals(WorkerMode.STANDARD, workerMode(emptyArray()))
        assertEquals(WorkerMode.EXTENDED, workerMode(arrayOf("--extended")))
        assertEquals(WorkerMode.SESSION, workerMode(arrayOf("--session")))
        assertEquals(WorkerMode.PROFILED, workerMode(arrayOf("--profile")))
        assertEquals(WorkerMode.EXTENDED_PROFILED, workerMode(arrayOf("--extended", "--profile")))
        assertNull(workerMode(arrayOf("--profile", "--extended")))
        assertNull(workerMode(arrayOf("--profile", "--profile")))
        assertNull(workerMode(arrayOf("--session", "--profile")))
        assertNull(workerMode(arrayOf("--unknown")))
    }

    @Test
    fun profilingBothQuickJsLimitsKeepsTheRenderedResultAndOneResourceRequest() {
        val url = "https://example.test/"
        val html = """<output>old</output><script>window.orderSize = 'large'</script><script src="sku.js"></script>"""
        for (extended in listOf(false, true)) {
            fun render(profile: WorkerProfile?): List<String> {
                val requests = mutableListOf<String>()
                val result = renderPage(
                    url, html, emptyList(), QuickJs(extended),
                    resources = ResourceLoader { address, _ ->
                        requests += address
                        Resource.Text("document.querySelector('output').textContent = window.orderSize")
                    },
                    exchange = { _, _ -> "" },
                    profile = profile,
                )
                assertEquals(listOf("${url}sku.js"), requests)
                return result
            }
            val profile = WorkerProfile()
            val result = render(profile)
            assertEquals(render(null), result)
            assertEquals("", result[5])
            assertEquals("large", Parser.parse(result[4], url).select("output").single().text)
            val durations = profile.encode().split(' ').drop(1).map { it.toLong() }
            assertTrue(durations.all { it >= 0 })
            assertEquals(0L, durations.last())
        }
    }
}

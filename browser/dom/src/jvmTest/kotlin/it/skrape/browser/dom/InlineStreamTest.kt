package it.skrape.browser.dom

import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.assertions.contains

@Tag("dom-runtime")
internal class InlineStreamTest {
    private val site = LocalPage()

    @Test
    fun streamsInlineRouteDataAcrossScriptAndUtf8Boundaries() = runBlocking<Unit> {
        val page = site.visit(
            """
            <h2></h2>
            <script>
              let writer
              const data = new ReadableStream({ start(c) { writer = c } })
              const reader = data.pipeThrough(new TextEncoderStream()).pipeThrough(new TransformStream({
                async transform(bytes, out) {
                  for (const byte of bytes) out.enqueue(Uint8Array.of(byte))
                },
                flush(out) { out.enqueue(Uint8Array.of(33)) }
              })).getReader()
              async function read() {
                const decoder = new TextDecoder()
                let result = ''
                while (true) {
                  const { value, done } = await reader.read()
                  if (done) break
                  result += decoder.decode(value, {stream: true})
                }
                document.querySelector('h2').textContent = result + decoder.decode()
              }
              read()
              writer.enqueue('\uFEFFCity \ud83c')
            </script>
            <script>
              writer.enqueue('\udf0d Köln')
              writer.close()
            </script>
            """.trimIndent(),
        )
        expectThat(page.html).contains("<h2>City 🌍 Köln!</h2>")
    }

    @Test
    fun releasesReadersAndCancelsWithoutFlushing() = runBlocking<Unit> {
        val page = site.visit(
            """
            <script>
              const events = []
              const input = new ReadableStream({ cancel(reason) { events.push(reason) } })
              const reader = input.getReader()
              reader.closed.catch(error => events.push(error.name))
              reader.releaseLock()
              const output = input.pipeThrough(new TransformStream({ flush() { events.push('flush') } }))
              output.getReader().cancel('stop')
              setTimeout(() => { document.title = [...events, input.locked].join('/') }, 0)
            </script>
            """.trimIndent(),
        )
        expectThat(page.html).contains("<title>stop/TypeError/false</title>")
    }

    @Test
    fun boundsQueuedChunksAndPropagatesTransformFailuresUpstream() = runBlocking<Unit> {
        val page = site.visit(
            """
            <script>
              const results = []
              let controller
              const input = new ReadableStream({
                start(c) { controller = c },
                cancel(reason) { results.push(reason.message) }
              })
              for (let i = 0; i < 512; i++) controller.enqueue(i)
              try { controller.enqueue(512) } catch (e) { results.push(e.name) }
              const reader = input.pipeThrough(new TransformStream({
                transform() { throw Error('broken') }
              })).getReader()
              try { input.getReader() } catch (e) { results.push(e.name) }
              reader.read().catch(e => { document.title = [...results, e.message].join('/') })
            </script>
            """.trimIndent(),
        )
        expectThat(page.html).contains("<title>RangeError/TypeError/broken/broken</title>")
    }
}

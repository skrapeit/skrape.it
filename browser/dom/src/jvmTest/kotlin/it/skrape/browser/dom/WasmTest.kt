package it.skrape.browser.dom

import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.assertions.contains
import strikt.assertions.isEqualTo

@Tag("dom-runtime")
internal class WasmTest {
    private val site = LocalPage()

    @Test
    fun xxHashWasmHashesAsciiAndUnicodeInModuleMemory() = runBlocking<Unit> {
        val page = site.visit(
            """
            <script src="/hash.js"></script>
            <script>
              xxhash().then(h => document.title = [h.h32ToString('skrape{it}'), h.h64ToString('🦊')].join('/'))
            </script>
            """.trimIndent(),
            "/hash.js" to fixtureScript("xxHash.script"),
        )
        expectThat(page.html).contains("<title>1c7c8ee8/5f713c7f79c3ecf6</title>")
    }

    @Test
    fun callsAnEmbeddedWasmExportSynchronouslyAndAsynchronously() = runBlocking<Unit> {
        val page = site.visit(
            """
            <script>
              // (module (func (export "add") (param i32 i32) (result i32) local.get 0 local.get 1 i32.add))
              const encoded = 'AGFzbQEAAAABBwFgAn9/AX8DAgEABwcBA2FkZAAACgkBBwAgACABags='
              const binary = atob(encoded.slice(0, -1))
              const bytes = Uint8Array.from(binary, c => c.charCodeAt(0))
              const padded = new Uint8Array(bytes.length + 2)
              padded.set(bytes, 1)
              const view = new Int8Array(padded.buffer, 1, bytes.length)
              const module = new WebAssembly.Module(view)
              const add = new WebAssembly.Instance(module).exports.add
              const values = [btoa(binary) === encoded, WebAssembly.validate(view), add(17, 25), add(-5, 2)]
              WebAssembly.instantiate(bytes.buffer).then(async ({ instance }) => {
                const compiled = await WebAssembly.compile(view)
                const again = await WebAssembly.instantiate(compiled)
                document.title = [...values, instance.exports.add(100, 23), again.exports.add(3, 5)].join('/')
              })
            </script>
            """.trimIndent(),
        )
        expectThat(page.html).contains("<title>true/true/42/-3/123/8</title>")
        expectThat(site.requests.toList()).isEqualTo(listOf("/"))
    }

    @Test
    fun readsCanvasPixelsWrittenFromWasmMemory() = runBlocking<Unit> {
        val page = site.visit(
            """
            <canvas width="2" height="1"></canvas>
            <script>
              // A one-page memory and put(offset, rgba) using i32.store.
              const encoded = 'AGFzbQEAAAABBgFgAn9/AAMCAQAFAwEAAQcQAgZtZW1vcnkCAANwdXQAAAoLAQkAIAAgATYCAAs='
              const bytes = Uint8Array.from(atob(encoded), c => c.charCodeAt(0))
              const { memory, put } = new WebAssembly.Instance(new WebAssembly.Module(bytes)).exports
              const image = new ImageData(new Uint8ClampedArray(memory.buffer, 0, 8), 2)
              put(4, 0xff336699)
              const ctx = document.querySelector('canvas').getContext('2d')
              ctx.putImageData(image, 0, 0)
              put(4, 0)
              document.title = ctx.getImageData(1, 0, 1, 1).data.join(',')
            </script>
            """.trimIndent(),
        )
        expectThat(page.html).contains("<title>153,102,51,255</title>")
    }

    @Test
    fun rejectsInvalidHeadersAndNonBinaryStrings() = runBlocking<Unit> {
        val page = site.visit(
            """
            <script>
              const bytes = new Uint8Array([0, 1, 2, 3])
              const values = [WebAssembly.validate(bytes), btoa(atob(' /w '))]
              try { new WebAssembly.Module(bytes) } catch (error) { values.push(error.name) }
              try { atob('A=') } catch (error) { values.push(error.name) }
              try { btoa('🦊') } catch (error) { values.push(error.name) }
              document.title = values.join('/')
            </script>
            """.trimIndent(),
        )
        expectThat(page.html)
            .contains("<title>false//w==/CompileError/InvalidCharacterError/InvalidCharacterError</title>")
    }
}

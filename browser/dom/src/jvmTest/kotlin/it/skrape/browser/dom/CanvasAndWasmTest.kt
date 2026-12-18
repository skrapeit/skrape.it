package it.skrape.browser.dom

import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.assertions.contains
import strikt.assertions.isEqualTo

@Tag("dom-runtime")
internal class CanvasAndWasmTest {
    private val site = LocalPage()

    @Test
    fun blendsOverlappingRectanglesOncePerPathAndHonorsWinding() = runBlocking<Unit> {
        val page = site.visit(
            """
            <canvas width="3" height="1"></canvas>
            <script>
              const ctx = document.querySelector('canvas').getContext('2d')
              ctx.globalAlpha = 0.5
              ctx.rect(0, 0, 2, 1)
              ctx.rect(1, 0, 2, 1)
              function sample(rule) {
                ctx.clearRect(0, 0, 3, 1)
                ctx.fill(rule)
                return ctx.getImageData(0, 0, 3, 1).data.filter((_, i) => i % 4 === 3).join(',')
              }
              const first = sample('nonzero')
              const second = sample('evenodd')
              ctx.beginPath()
              ctx.rect(0, 0, 2, 1)
              ctx.rect(3, 0, -2, 1)
              document.title = [first, second, sample('nonzero')].join('/')
            </script>
            """.trimIndent(),
        )
        expectThat(page.html).contains("<title>128,128,128/128,0,128/128,0,128</title>")
    }

    @Test
    fun keepsOneContextPerCanvasAndResetsItEvenWhenTheSizeStaysTheSame() = runBlocking<Unit> {
        val page = site.visit(
            """
            <canvas id="chart"></canvas>
            <script>
              const canvas = document.getElementById('chart')
              const ctx = canvas.getContext('2d')
              const values = [canvas instanceof HTMLCanvasElement, ctx instanceof CanvasRenderingContext2D,
                ctx.canvas === canvas, ctx === document.querySelector('canvas').getContext('2d'),
                canvas.width, canvas.height, canvas.offsetWidth, canvas.offsetHeight]
              ctx.fillStyle = 'red'
              ctx.fillRect(0, 0, 2, 1)
              const copy = canvas.cloneNode(true)
              values.push(copy.getContext('2d').getImageData(0, 0, 1, 1).data[3])
              canvas.width = canvas.width
              values.push(ctx === canvas.getContext('2d'), ctx.fillStyle, ctx.getImageData(0, 0, 1, 1).data[3])
              canvas.setAttribute('height', '20')
              values.push(canvas.height, canvas.offsetHeight)
              canvas.removeAttribute('height')
              values.push(canvas.height)
              document.title = values.join('/')
            </script>
            """.trimIndent(),
        )
        expectThat(page.html).contains("<title>true/true/true/true/300/150/300/150/0/true/#000000/0/20/20/150</title>")
    }

    @Test
    fun clipsFillsBlendsAlphaAndCopiesPixelsIndependently() = runBlocking<Unit> {
        val page = site.visit(
            """
            <script>
              const surface = document.createElement('canvas')
              surface.width = 3
              surface.height = 1
              const ctx = surface.getContext('2d')
              ctx.fillStyle = '#00f'
              ctx.fillRect(4, 1, -6, -2)
              ctx.save()
              ctx.fillStyle = 'rgba(255,0,0,0.5)'
              ctx.fillRect(0, 0, 1, 1)
              ctx.restore()
              ctx.clearRect(1, 0, 1, 1)
              const pixels = ctx.getImageData(-1, 0, 4, 1)
              ctx.fillRect(1, 0, 1, 1)
              document.title = [pixels instanceof ImageData, ctx.fillStyle, ...pixels.data].join(',')
            </script>
            """.trimIndent(),
        )
        expectThat(page.html).contains("<title>true,#0000ff,0,0,0,0,128,0,127,255,0,0,0,0,0,0,255,255</title>")
    }

    @Test
    fun writesOnlyTheRequestedRegionAndRejectsAnEmptyRead() = runBlocking<Unit> {
        val page = site.visit(
            """
            <canvas width="2" height="1"></canvas>
            <script>
              const ctx = document.querySelector('canvas').getContext('2d')
              const image = ctx.createImageData(3, 1)
              image.data.set([0,0,0,0,10,20,30,255,40,50,60,255])
              ctx.globalAlpha = 0
              ctx.putImageData(image, -1, 0, 1, 0, 1, 1)
              image.data.fill(255)
              const result = ctx.getImageData(2, 1, -2, -1)
              try { ctx.getImageData(0, 0, 0, 1) } catch (error) {
                document.title = [error.name, ...result.data].join(',')
              }
            </script>
            """.trimIndent(),
        )
        expectThat(page.html).contains("<title>IndexSizeError,10,20,30,255,0,0,0,0</title>")
    }

    @Test
    fun limitsAllocationsAndLeavesUnsupportedContextsUnavailable() = runBlocking<Unit> {
        val page = site.visit(
            """
            <canvas width="65536" height="65536"></canvas>
            <script>
              const canvas = document.querySelector('canvas')
              const ctx = canvas.getContext('2d')
              const values = [canvas.getContext('webgl') === null, typeof document.body.getContext]
              const pixel = ctx.createImageData(1, 1)
              ctx.putImageData(pixel, -1, 0)
              ctx.putImageData(pixel, 0, 0, 0, 0, 0, 1)
              ctx.fillRect(Infinity, 0, 1, 1)
              try { new ImageData(new Uint8ClampedArray(4 * 4194305), 4194305) }
              catch (error) { values.push(error.name) }
              try { ctx.fillRect(0, 0, 1, 1) } catch (error) { values.push(error.name) }
              try { ctx.getImageData(0, 0, 65536, 65536) } catch (error) { values.push(error.name) }
              canvas.width = canvas.height = 1
              ctx.fillRect(0, 0, 1, 1)
              document.title = [...values, ctx.getImageData(0, 0, 1, 1).data[3]].join('/')
            </script>
            """.trimIndent(),
        )
        expectThat(page.html).contains("<title>true/undefined/RangeError/RangeError/RangeError/255</title>")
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

package it.skrape.browser.dom

import it.skrape.browser.htmlDocument
import it.skrape.matchers.toBe
import strikt.assertions.isEqualTo
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import strikt.api.expectThat

@Tag("dom-runtime")
internal class CanvasTest {
    private val site = LocalPage()

    @Test
    suspend fun mirrorsAndScalesRoundedCornersAndRejectsInvalidRadii() {
        val page = site.visit(
            """
            <canvas width="16" height="8"></canvas>
            <script>
              const ctx = document.querySelector('canvas').getContext('2d')
              const alpha = (x, y) => ctx.getImageData(x, y, 1, 1).data[3]
              ctx.roundRect(0, 0, 8, 8, 20)
              ctx.roundRect(16, 0, -8, 8, [4, 0, 0, 0])
              ctx.fill()
              const values = [alpha(0, 0), alpha(3, 0), alpha(8, 0), alpha(15, 0), alpha(15, 7)]
              for (const radii of [-1, [], [1, 2, 3, 4, 5]]) {
                try { ctx.roundRect(0, 0, 1, 1, radii) } catch (e) { values.push(e.name) }
              }
              document.title = values.join('/')
            </script>
            """.trimIndent(),
        )
        page.htmlDocument { titleText } toBe "0/255/255/0/255/RangeError/RangeError/RangeError"
    }

    @Test
    suspend fun fitsAHalftoneGridInOneBoundedCanvasPath() {
        val page = site.visit(
            """
            <canvas width="168" height="84"></canvas>
            <script>
              const ctx = document.querySelector('canvas').getContext('2d')
              for (let y = 2; y < 84; y += 4) {
                for (let x = 2; x < 168; x += 4) {
                  ctx.moveTo(x + 1.4, y)
                  ctx.arc(x, y, 1.4, 0, 2 * Math.PI)
                }
              }
              ctx.fill()
              const alpha = (x, y) => ctx.getImageData(x, y, 1, 1).data[3]
              document.title = [alpha(2, 2), alpha(4, 4), alpha(166, 82)].join('/')
            </script>
            """.trimIndent(),
        )
        page.htmlDocument { titleText } toBe "255/0/255"
    }

    @Test
    suspend fun samplesTheSamePixelCentersForDirectAndCompositeFillsAndRotatedClips() {
        val page = site.visit(
            """
            <canvas width="4" height="1"></canvas>
            <script>
              const ctx = document.querySelector('canvas').getContext('2d')
              const samples = []
              function sample() {
                samples.push(ctx.getImageData(0, 0, 4, 1).data.filter((_, i) => i % 4 === 3).join(','))
                ctx.clearRect(0, 0, 4, 1)
              }
              ctx.fillRect(.5, 0, 1, 1)
              sample()
              ctx.rect(.5, 0, 1, 1)
              ctx.fill()
              sample()
              ctx.rect(20, 0, 1, 1)
              ctx.fill()
              sample()
              ctx.beginPath()
              ctx.translate(4, 0)
              ctx.rotate(Math.PI / 2)
              ctx.rect(0, 3, 1, 1)
              ctx.clip()
              ctx.resetTransform()
              ctx.fillRect(0, 0, 4, 1)
              sample()
              document.title = samples.join('/')
            </script>
            """.trimIndent(),
        )
        page.htmlDocument { titleText } toBe "255,0,0,0/255,0,0,0/255,0,0,0/255,0,0,0"
    }

    @Test
    suspend fun fractionalDashesAdvanceAcrossSegmentsWithoutExhaustingTheBudget() {
        val page = site.visit(
            """
            <canvas width="10" height="3"></canvas>
            <script>
              const ctx = document.querySelector('canvas').getContext('2d')
              ctx.setLineDash([1, 1.2])
              ctx.moveTo(0, .5)
              ctx.lineTo(10, .5)
              ctx.stroke()
              ctx.beginPath()
              ctx.setLineDash([2, 2])
              ctx.moveTo(0, 1)
              ctx.lineTo(1, 2)
              ctx.lineTo(10, 1)
              ctx.stroke()
              const data = ctx.getImageData(0, 0, 10, 3).data
              const alpha = data.filter((_, i) => i % 4 === 3)
              document.title = [alpha[0], alpha[1], alpha[9], alpha.slice(10).some(Boolean)].join('/')
            </script>
            """.trimIndent(),
        )
        page.htmlDocument { titleText } toBe "255/0/255/true"
    }

    @Test
    suspend fun blendsOverlappingRectanglesOncePerPathAndHonorsWinding() {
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
        page.htmlDocument { titleText } toBe "128,128,128/128,0,128/128,0,128"
    }

    @Test
    suspend fun keepsOneContextPerCanvasAndResetsItEvenWhenTheSizeStaysTheSame() {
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
        page.htmlDocument { titleText } toBe "true/true/true/true/300/150/300/150/0/true/#000000/0/20/20/150"
    }

    @Test
    suspend fun clipsFillsBlendsAlphaAndCopiesPixelsIndependently() {
        val page = site.visitScript(
            """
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
            const output = document.documentElement.dataset
            output.image = pixels instanceof ImageData
            output.fill = ctx.fillStyle
            output.rgba = pixels.data
            """,
        )
        val output = page.htmlDocument { findSingle("html").dataAttributes }
        output["data-image"] toBe "true"
        output["data-fill"] toBe "#0000ff"
        val pixels = output.getValue("data-rgba").split(',').map(String::toInt).chunked(4)
        val clear = listOf(0, 0, 0, 0)
        expectThat(pixels).isEqualTo(listOf(clear, listOf(128, 0, 127, 255), clear, listOf(0, 0, 255, 255)))
    }

    @Test
    suspend fun writesOnlyTheRequestedRegionAndRejectsAnEmptyRead() {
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
        page.htmlDocument { titleText } toBe "IndexSizeError,10,20,30,255,0,0,0,0"
    }

    @Test
    suspend fun limitsAllocationsAndLeavesUnsupportedContextsUnavailable() {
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
        page.htmlDocument { titleText } toBe "true/undefined/RangeError/RangeError/RangeError/255"
    }

    @Test
    suspend fun transformsRectanglesAndRestoresThePreviousClip() {
        val page = site.visit(
            """
            <canvas width="5" height="1"></canvas>
            <script>
              const ctx = document.querySelector('canvas').getContext('2d')
              ctx.save()
              ctx.setTransform(2, 0, 0, 1, 1, 0)
              ctx.beginPath()
              ctx.rect(0, 0, 1, 1)
              ctx.clip()
              ctx.resetTransform()
              ctx.fillRect(0, 0, 5, 1)
              ctx.restore()
              ctx.fillRect(4, 0, 1, 1)
              const data = ctx.getImageData(0, 0, 5, 1).data
              document.title = data.filter((_, i) => i % 4 === 3).join(',')
            </script>
            """.trimIndent(),
        )
        page.htmlDocument { titleText } toBe "0,255,255,0,255"
    }

    @Test
    suspend fun strokesClippedDashedPathsAndBlendsCrossingsOnce() {
        val page = site.visit(
            """
            <canvas width="10" height="10"></canvas>
            <script>
              const ctx = document.querySelector('canvas').getContext('2d')
              const alpha = (x, y) => ctx.getImageData(x, y, 1, 1).data[3]
              ctx.save()
              ctx.beginPath()
              ctx.rect(1, 1, 8, 8)
              ctx.clip()
              ctx.beginPath()
              ctx.strokeStyle = '#0080ff'
              ctx.lineWidth = 2
              ctx.globalAlpha = 0.5
              ctx.moveTo(-1000, 5)
              ctx.lineTo(1000, 5)
              ctx.moveTo(5, 0)
              ctx.lineTo(5, 10)
              ctx.stroke()
              ctx.restore()
              const color = ctx.getImageData(5, 5, 1, 1).data
              ctx.beginPath()
              ctx.setLineDash([2])
              ctx.moveTo(0, 0.5)
              ctx.lineTo(10, 0.5)
              ctx.stroke()
              document.title = [ctx.strokeStyle, ctx.lineWidth, color.join(','), alpha(0, 5),
                alpha(1, 5), alpha(1, 0), alpha(2, 0), alpha(4, 0), ctx.getLineDash()].join('/')
            </script>
            """.trimIndent(),
        )
        page.htmlDocument { titleText } toBe "#000000/1/0,128,255,128/0/128/255/0/255/2,2"
    }

    @Test
    suspend fun fillsTrianglesAndArcsAndKeepsTheCurrentPathAcrossTextDrawing() {
        val page = site.visit(
            """
            <canvas width="40" height="40"></canvas>
            <script>
              const ctx = document.querySelector('canvas').getContext('2d')
              const alpha = (x, y) => ctx.getImageData(x, y, 1, 1).data[3]
              ctx.moveTo(2, 2)
              ctx.lineTo(18, 2)
              ctx.lineTo(2, 18)
              ctx.closePath()
              ctx.save()
              ctx.translate(30, 30)
              ctx.rotate(Math.PI / 2)
              ctx.font = 'bold 16px sans-serif'
              ctx.textAlign = 'center'
              ctx.textBaseline = 'middle'
              const large = ctx.measureText('42').width
              ctx.fillText('42', 0, 0, 12)
              ctx.restore()
              ctx.fill()
              ctx.beginPath()
              ctx.arc(30, 10, 6, 0, 2 * Math.PI)
              ctx.fill()
              const text = ctx.getImageData(20, 20, 20, 20).data
              document.title = [large > ctx.measureText('42').width, ctx.textAlign, ctx.textBaseline,
                text.some(n => n > 0), alpha(4, 4), alpha(16, 16), alpha(30, 10), alpha(22, 10)].join('/')
            </script>
            """.trimIndent(),
        )
        page.htmlDocument { titleText } toBe "true/start/alphabetic/true/255/0/255/0"
    }

    @Test
    suspend fun boundsPathAndDashWorkEvenForTinyCanvases() {
        val page = site.visit(
            """
            <canvas width="1" height="1"></canvas>
            <script>
              const ctx = document.querySelector('canvas').getContext('2d')
              function failure(action) {
                try { action() } catch (error) { return error.name }
              }
              ctx.moveTo(0, 0)
              ctx.lineTo(1e12, 0)
              ctx.setLineDash([1, 1])
              const dash = failure(() => ctx.stroke())
              const path = failure(() => { for (let i = 0; i < 9000; i++) ctx.lineTo(i, i) })
              ctx.beginPath()
              const arc = failure(() => ctx.arc(0, 0, -1, 0, Math.PI))
              const label = failure(() => ctx.fillText('x'.repeat(4097), 0, 0))
              ctx.canvas.height = 4096
              for (let i = 0; i < 1100; i++) ctx.lineTo(0, i % 2 ? 4096 : 0)
              const edges = failure(() => ctx.fill())
              ctx.fillRect(0, 0, 1, 1)
              document.title = [dash, path, arc, label, edges, ctx.getImageData(0, 0, 1, 1).data[3]].join('/')
            </script>
            """.trimIndent(),
        )
        page.htmlDocument { titleText } toBe "RangeError/RangeError/IndexSizeError/RangeError/RangeError/255"
    }
}

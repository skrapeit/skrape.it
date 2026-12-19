package it.skrape.browser.dom

import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.assertions.contains

@Tag("dom-runtime")
internal class CanvasLayersTest {
    private val site = LocalPage()

    private fun samples(expected: String, commands: String) = runBlocking<Unit> {
        val page = site.visit(
            """
            <canvas width="8" height="6"></canvas>
            <script>
              const canvas = document.querySelector("canvas")
              const ctx = canvas.getContext("2d")
              const pixels = []
              function read(x, y) {
                pixels.push(ctx.getImageData(x, y, 1, 1).data.join(","))
              }
              $commands
              document.title = pixels.join("|")
            </script>
            """.trimIndent(),
        )
        expectThat(page.html).contains("<title>$expected</title>")
    }

    @Test
    fun clipsAnOffscreenLayerBeforeUpdatingTheDocument() = samples(
        "0,0,0,0|255,0,0,255|0,0,0,0|0,0,255,255",
        """
        const layer = document.createElement('canvas')
        layer.width = 6
        layer.height = 5
        const panel = layer.getContext('2d')
        panel.fillStyle = 'red'
        panel.fill(new Path2D('M0 0h6v5H0Z'))
        ctx.save()
        ctx.moveTo(1, 4)
        ctx.quadraticCurveTo(1, 0, 5, 0)
        ctx.lineTo(7, 0)
        ctx.lineTo(7, 5)
        ctx.lineTo(1, 5)
        ctx.closePath()
        ctx.clip()
        ctx.clip(new Path2D('M0 0h8v6H0ZM4 1h2v2H4Z'), 'evenodd')
        ctx.drawImage(layer, 1, 0)
        read(1, 0)
        read(3, 3)
        read(5, 1)
        ctx.restore()
        ctx.fillStyle = 'blue'
        ctx.fillRect(1, 0, 1, 1)
        read(1, 0)
        """,
    )

    @Test
    fun reusesSvgPathsWithThePaintTransformAndKeepsTheCurrentPath() = samples(
        "0,0,0,255|0,0,0,0|0,0,255,255|255,0,0,255",
        """
        ctx.rect(0, 5, 1, 1)
        const disk = new Path2D('M0 2a2 2 0 0 1 4 0 2 2 0 0 1-4 0z')
        ctx.fill(disk)
        read(2, 1)
        read(0, 0)
        ctx.save()
        ctx.translate(4, 0)
        ctx.fillStyle = 'blue'
        ctx.fill(new Path2D(disk))
        read(5, 2)
        ctx.restore()
        ctx.fillStyle = 'red'
        ctx.fill()
        read(0, 5)
        """,
    )

    @Test
    fun usesColorStopsAtTransformedPixelCentersAndCompositesAlpha() = samples(
        "255,0,0,255|128,0,128,255|0,0,255,255|255,0,0,128",
        """
        const ink = ctx.createLinearGradient(0.5, 0, 2.5, 0)
        ink.addColorStop(1, '#0000ff')
        ink.addColorStop(0, 'red')
        ctx.translate(2, 0)
        ctx.fillStyle = ink
        ctx.fillRect(0, 0, 3, 1)
        read(2, 0)
        read(3, 0)
        read(4, 0)
        ctx.globalAlpha = 0.5
        ctx.drawImage(canvas, 0, 1)
        read(4, 1)
        """,
    )

    @Test
    fun keepsTheBackgroundBehindClearedAndReplacedSourcePixels() = samples(
        "255,0,0,255|0,0,255,255|0,0,255,255|255,0,0,255|0,0,255,255|0,0,255,255",
        """
        const layer = document.createElement('canvas')
        layer.width = 8
        layer.height = 2
        const ink = layer.getContext('2d')
        ctx.fillStyle = 'blue'
        ctx.fillRect(0, 0, 8, 6)
        ink.fillStyle = 'red'
        ink.fillRect(0, 0, 7, 1)
        ink.fillRect(0, 1, 7, 1)
        ctx.drawImage(layer, 0, 0)
        read(3, 0)
        read(7, 1)
        ink.clearRect(3, 0, 1, 1)
        ctx.drawImage(layer, 0, 2)
        read(3, 2)
        read(4, 2)
        ink.fillRect(0, 0, 8, 2)
        ink.putImageData(ink.createImageData(1, 1), 3, 0)
        ctx.drawImage(layer, 0, 4)
        read(3, 4)
        ctx.drawImage(layer, 4294967296, 0, 1, 1, 3, 4, 1, 1)
        read(3, 4)
        """,
    )

    @Test
    fun reflectsOnlyThePrecedingBezierControlOfTheSameKind() = samples(
        "true|true|true",
        """
        function raster(data) {
          ctx.clearRect(0, 0, canvas.width, canvas.height)
          ctx.fill(new Path2D(data))
          return ctx.getImageData(0, 0, canvas.width, canvas.height).data.join(',')
        }
        const path = new Path2D()
        path.moveTo(0, 3)
        path.bezierCurveTo(0, 0, 2, 0, 4, 3)
        path.quadraticCurveTo(6, 6, 8, 3)
        pixels.push(raster(path) === raster('M0 3C0 0 2 0 4 3Q6 6 8 3'))
        pixels.push(raster('m0 3q2 -4 4 0t4 0v3H0z') === raster('M0 3Q2 -1 4 3Q6 7 8 3V6H0Z'))
        pixels.push(raster('M0 3C0 0 2 0 4 3s4 3 4 0V6H0Z') === raster('M0 3C0 0 2 0 4 3C6 6 8 6 8 3V6H0Z'))
        """,
    )

    @Test
    fun rejectsInvalidAndUnboundedLayerInputs() = samples(
        "TypeError|RangeError|RangeError|TypeError",
        """
        function check(action) {
          try { action() } catch (error) { pixels.push(error.name) }
        }
        check(() => new Path2D('M0 0a2 2 0 2 1 4 0'))
        check(() => new Path2D('M0 0' + 'h1'.repeat(8192)))
        check(() => new Path2D(' '.repeat(65537)))
        check(() => ctx.drawImage(canvas, 0, 0, 4, 3))
        """,
    )

    @Test
    fun snapshotsOverlappingCopiesAndHonorsRectangularAndPathClips() = samples(
        "255,0,0,255|0,0,255,255|0,0,0,0|0,0,0,0",
        """
        ctx.fillStyle = 'red'
        ctx.fillRect(0, 0, 1, 1)
        ctx.fillStyle = 'blue'
        ctx.fillRect(1, 0, 1, 1)
        ctx.drawImage(canvas, 0, 0, 2, 1, 1, 0, 2, 1)
        read(1, 0)
        read(2, 0)
        ctx.rect(0, 0, 4, 3)
        ctx.clip()
        ctx.clip(new Path2D('M0,0L4,0L0,4Z'))
        ctx.fillRect(0, 0, 8, 6)
        read(3, 2)
        read(0, 3)
        """,
    )
}

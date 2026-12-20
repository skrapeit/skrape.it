package it.skrape.browser.dom

import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.assertions.contains

@Tag("dom-runtime")
internal class ChartJsTest {
    private val site = LocalPage()
    private val chartJs = fixtureScript("chartJs.script")

    @Test
    fun chartJsDrawsAndUpdatesThreeBars() = runBlocking<Unit> {
        val page = site.visit(
            """
            <div><canvas width="300" height="150"></canvas></div>
            <script src="/chart.js"></script>
            <script>
              const canvas = document.querySelector('canvas')
              const ticks = { display: false, autoSkip: false }
              const chart = new Chart(canvas, {
                type: 'bar',
                data: {
                  labels: ['a', 'b', 'c'],
                  datasets: [{ data: [2, 4, 8], backgroundColor: '#3467ab' }]
                },
                options: {
                  responsive: false, animation: false, plugins: { legend: { display: false } },
                  scales: {
                    x: { display: false, ticks },
                    y: { display: false, min: 0, max: 10, ticks: { ...ticks, callback: String } }
                  }
                }
              })
              const sample = () => canvas.getContext('2d').getImageData(150, 110, 1, 1).data
              const before = sample().join(',')
              chart.data.datasets[0].data[1] = 1
              chart.update('none')
              document.title = [Chart.version, chart.getDatasetMeta(0).data.length, before, sample()[3]].join('/')
              chart.destroy()
            </script>
            """.trimIndent(),
            "/chart.js" to chartJs,
        )
        expectThat(page.html).contains("<title>4.5.1/3/52,103,171,255/0</title>")
    }

    @Test
    fun chartJsDrawsTitlesAxesBarsAndStraightAndCurvedLines() = runBlocking<Unit> {
        val page = site.visit(
            """
            <div><canvas width="440" height="260"></canvas></div>
            <script src="/chart.js"></script>
            <script>
              const canvas = document.querySelector('canvas')
              function draw(type, tension = 0) {
                const chart = new Chart(canvas, {
                  type,
                  data: {
                    labels: ['Jan', 'Feb', 'Mar'],
                    datasets: [{
                      label: 'Visits', tension, data: [2, 8, 4], borderColor: '#3467ab', backgroundColor: '#3467ab'
                    }]
                  },
                  options: {
                    responsive: false, animation: false,
                    plugins: { title: { display: true, text: 'Monthly visits' } }
                  }
                })
                const ctx = canvas.getContext('2d')
                const { x, y } = chart.scales
                const [a, b] = chart.getDatasetMeta(0).data
                function ink(x, y, w, h) {
                  return ctx.getImageData(x, y, w, h).data.some((n, i) => i % 4 === 3 && n > 0)
                }
                function blue(x, y, h = 5) {
                  const data = ctx.getImageData(x - 2, y - 2, 5, h).data
                  return data.some((n, i) => i % 4 === 2 && n > data[i - 2] + 50 && data[i + 1] > 128)
                }
                const middle = (a.x + b.x) / 2
                const labels = x.ticks.map(t => t.label).join(',')
                const legend = chart.legend.legendItems[0].text
                const labelled = y.ticks.length > 2 && ink(140, 0, 160, 30) && ink(0, 240, 440, 20)
                const straight = blue(middle, (a.y + b.y) / 2)
                const curved = blue(middle, b.y, a.y - b.y + 5)
                const shape = straight ? 'line' : curved ? 'curve' : 'bar'
                const result = labelled && blue(b.x, b.y) ? [labels, legend, shape].join('/') : 'missing'
                chart.destroy()
                return result
              }
              // Each chart gets its own script deadline on a loaded CI runner.
              document.title = draw('bar')
            </script>
            <script>document.title += '|' + draw('line')</script>
            <script>
              document.title += '|' + draw('line', 0.3)
            </script>
            """.trimIndent(),
            "/chart.js" to chartJs,
        )
        expectThat(page.html).contains(
            "<title>Jan,Feb,Mar/Visits/bar|Jan,Feb,Mar/Visits/line|Jan,Feb,Mar/Visits/curve</title>",
        )
    }
}

package it.skrape.browser.dom

import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.assertions.contains
import strikt.assertions.isEqualTo

@Tag("dom-runtime")
internal class FormDataTest {
    private val site = LocalPage()

    @Test
    fun cancelledSubmitCanReadTheEditedValueAndActiveButton() = runBlocking<Unit> {
        val page = site.visit(
            """
            <form action="/never">
              <input name="name" value="old">
              <button name="mode" value="save">Save</button>
              <button name="mode" value="skip">Skip</button>
            </form>
            <script>
              const form = document.querySelector('form')
              form.addEventListener('submit', event => {
                event.preventDefault()
                const data = new FormData(form)
                const clicked = new FormData(form, event.submitter)
                form.reset()
                document.title = [data.get('name'), data.has('mode'), clicked.getAll('mode')].join('/')
              })
            </script>
            """.trimIndent(),
        ) {
            actions {
                fill("input", "Ada Lovelace")
                click("button[value=save]")
            }
        }
        expectThat(page.html).contains("<title>Ada Lovelace/false/save</title>")
        expectThat(site.requests.single()).isEqualTo("/")
    }

    @Test
    fun successfulControlsMatchGetInTreeOrderWithLineBreaksEncodedOnlyOnSubmission() = runBlocking<Unit> {
        val form = """
            <input name="q" form="search" value="first">
            <form id="search" action="/find">
              <input name="q" value="second">
              <fieldset disabled>
                <legend><input name="a" value="ok"></legend>
                <legend><input name="skip"></legend>
                <input name="skip">
              </fieldset>
              <select name="one"><option disabled>None</option><option>A</option></select>
              <select name="many" multiple>
                <option selected>B</option><optgroup disabled><option selected>C</option></optgroup>
                <option selected value="D">Four</option>
              </select>
              <input name="skip" form="">
              <input type="checkbox" checked name="ok"><input type="radio" name="skip">
              <textarea name="note"></textarea><button>Search</button>
            </form>
            <script>
              document.querySelector('textarea').value = 'a\nb'
              const params = new URLSearchParams(new FormData(document.querySelector('form')))
              document.title = params.toString().replaceAll('&', '/')
            </script>
        """.trimIndent()
        val query = "q=first&q=second&a=ok&one=A&many=B&many=D&ok=on&note=a%0D%0Ab"
        val page = site.visit(form)
        expectThat(page.html).contains("<title>q=first/q=second/a=ok/one=A/many=B/many=D/ok=on/note=a%0Ab</title>")
        val result = site.visit(form, "/find?$query" to "done") { actions { click("button") } }
        expectThat(result.url).isEqualTo("${site.origin}/find?$query")
    }

    @Test
    fun snapshotsDetachedFormsAndRetainsFirstPositionWhenReplacingDuplicates() = runBlocking<Unit> {
        val page = site.visit(
            """
            <script>
              const form = document.createElement('form')
              form.innerHTML = '<input name=x value=1><input name=y value=2><input name=x value=3>'
              const data = new FormData(form)
              const original = data.getAll('x')
              data.set('x', 4)
              const replaced = [...data]
              data.append('x', true)
              data.delete('y')
              const seen = []
              data.forEach(function (value, key, self) { if (self === data) this.push(key + value) }, seen)
              document.title = [original, replaced, data.get('x'), data.get('y') === null, [...data.keys()],
                [...data.values()], [...data], seen].join('/')
            </script>
            """.trimIndent(),
        )
        expectThat(page.html).contains("<title>1,3/x,4,y,2/4/true/x,x/4,true/x,4,x,true/x4,xtrue</title>")
    }

    @Test
    fun validatesTheSubmitterAndRejectsBinaryValuesAndExcessEntries() = runBlocking<Unit> {
        val page = site.visit(
            """
            <form><input><input type=image name=map><input type=file name=skip></form><form><button>Other</button></form>
            <script>
              const find = css => document.querySelector(css)
              const form = find('form')
              const data = new FormData()
              const results = [...new FormData(form, find('input[type=image]')).keys()]
              for (let i = 0; i < 4096; i++) data.append('x', i)
              for (const invalid of [
                () => new FormData(find('input')),
                () => new FormData(form, find('input')),
                () => new FormData(form, find('button')),
                () => data.append('x', new Blob(['text'])),
                () => data.set('x', 'text', 'file.txt'),
                () => data.append('x', 'overflow'),
                () => data.set('y', 'overflow')
              ]) {
                try { invalid() } catch (error) {
                  results.push(error instanceof DOMException ? error.name + error.code : error.name)
                }
              }
              data.set('x', 'ok')
              document.title = [...results, data.getAll('x')].join('/')
            </script>
            """.trimIndent(),
        )
        expectThat(page.html).contains(
            "<title>map.x/map.y/TypeError/TypeError/NotFoundError8/" +
                "TypeError/TypeError/RangeError/RangeError/ok</title>",
        )
    }
}

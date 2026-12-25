import it.skrape.browser.dom.portable.domBrowser
import kotlin.test.Test
import kotlin.test.assertContains

class WebPlatformTest {
    private val browser = domBrowser()

    @Test
    fun attributeNodesRemainLiveUntilRemovedOrReplaced() {
        val html = browser.renderHtml(
            """
            <main id="first" title="old"></main>
            <script>
              const element = document.querySelector('main')
              const attributes = element.attributes
              const id = attributes[0]
              if (id !== element.getAttributeNode('ID') || id !== attributes.id) throw Error('identity')
              element.id = 'updated'
              const replacement = document.createAttribute('TITLE')
              replacement.value = 'new'
              const old = element.setAttributeNode(replacement)
              if (old.ownerElement || old.value !== 'old' || attributes[1] !== replacement) throw Error('replace')
              replacement.value = 'latest'
              if (element.getAttribute('title') !== 'latest') throw Error('write')
              element.setAttribute('hidden', '')
              const values = []
              while (attributes.length) {
                const removed = element.removeAttributeNode(attributes[0])
                if (removed.ownerElement) throw Error('owner')
                values.push(removed.name + '=' + removed.value)
              }
              if (attributes.item(0) !== null || element.hasAttributes()) throw Error('remove')
              document.title = values.join('/')
            </script>
            """.trimIndent(),
        )
        assertContains(html, "<title>id=updated/title=latest/hidden=</title>")
    }

    @Test
    fun attributesCanOnlyMoveBetweenElementsAfterDetaching() {
        val html = browser.renderHtml(
            """
            <main id="first"></main>
            <script>
              const element = document.querySelector('main')
              const id = element.attributes.item(0)
              const errors = []
              try { document.body.removeAttributeNode(id) } catch (e) { errors.push(e.name) }
              try { document.body.setAttributeNode(id) } catch (e) { errors.push(e.name) }
              element.removeAttribute('id')
              document.body.attributes.setNamedItem(id)
              if (id.ownerElement !== document.body || document.body.id !== 'first') throw Error('transfer')
              document.title = errors.join('/')
            </script>
            """.trimIndent(),
        )
        assertContains(html, "<title>NotFoundError/InUseAttributeError</title>")
    }

    @Test
    fun assigningInlineStyleUpdatesTheSameLiveDeclaration() {
        val html = browser.renderHtml(
            """
            <main style="width: 2px"></main>
            <script>
              'use strict'
              const menu = document.querySelector('main')
              const style = menu.style
              menu.style = ''
              if (menu.style !== style || style.width || menu.getAttribute('style')) throw Error('reset')
              menu.style = 'width: 12px'
              style.width = '-1px'
              style.marginTop = '-2px'
              document.title = style.width + '/' + style.marginTop
            </script>
            """.trimIndent(),
        )
        assertContains(html, "<title>12px/-2px</title>")
    }

    @Test
    fun sharesUrlResolutionAndDefaultPortsAcrossPlatforms() {
        val html = browser.renderHtml(
            """
            <script>
              const url = new URL('../item?q=1#id', 'https://Shop.Test:443/a/b')
              const blob = new URL('blob:' + url.origin + '/file')
              if (url.port || url.hostname !== 'shop.test' || url.origin !== blob.origin) throw Error('origin')
              document.title = url.href
            </script>
            """.trimIndent(),
        )
        assertContains(html, "<title>https://shop.test/item?q=1#id</title>")
    }

    @Test
    fun reusesXPathExpressionsAndInvalidatesOnlyIteratorsAfterMutation() {
        val html = browser.renderHtml(
            """
            <aside data-on-load></aside><main><i on-click></i><b data-on-click></b></main>
            <script>
              const root = document.querySelector('main')
              const expr = new XPathEvaluator().createExpression(
                ".//*[@*[starts-with(name(), 'on-') or starts-with(name(), 'data-on-')]]")
              const iter = expr.evaluate(root)
              const copy = expr.evaluate(root, XPathResult.ORDERED_NODE_SNAPSHOT_TYPE)
              if (iter.iterateNext() !== root.firstChild || copy.snapshotLength !== 2) throw Error('scope')
              const first = document.evaluate('//aside', root, null, XPathResult.FIRST_ORDERED_NODE_TYPE)
              if (first.singleNodeValue !== document.querySelector('aside')) throw Error('absolute')
              root.lastChild.removeAttribute('data-on-click')
              try { iter.iterateNext() } catch (e) {
                if (e.name !== 'InvalidStateError' || copy.invalidIteratorState) throw e
                const fresh = expr.evaluate(root, XPathResult.ORDERED_NODE_SNAPSHOT_TYPE)
                document.title = copy.snapshotItem(1).tagName + '/' + fresh.snapshotLength
              }
            </script>
            """.trimIndent(),
        )
        assertContains(html, "<title>B/1</title>")
    }

    @Test
    fun reflectsLiveSvgAttributesWithoutChangingHtmlLinks() {
        val html = browser.renderHtml(
            """
            <a href="/news">HTML</a><svg><a class="icon" xlink:href="#one"/></svg>
            <script>
              const [link, icon] = document.querySelectorAll('a')
              const ref = icon.href
              if (typeof link.href !== 'string' || !(ref instanceof SVGAnimatedString)) throw Error('link')
              if (ref.baseVal !== '#one' || ref !== icon.href) throw Error('identity')
              icon.setAttribute('href', '#two')
              icon.className.baseVal = 'active'
              const copy = icon.cloneNode(true)
              copy.href.baseVal = '#three'
              document.title = [ref.animVal, icon.getAttribute('class'), copy.href.animVal].join('/')
            </script>
            """.trimIndent(),
        )
        assertContains(html, "<title>#two/active/#three</title>")
    }

    @Test
    fun replacingSiblingsAndFragmentsPreservesOrderAndRejectsCyclesBeforeMutation() {
        val html = browser.renderHtml(
            """
            <main><i>A</i><b>B</b><i>C</i><b>D</b></main>
            <script>
              const root = document.querySelector('main')
              const [a, b, c, d] = root.children
              root.replaceChild(a, c)
              if (root.firstChild !== b || b.nextSibling !== a || a.nextSibling !== d) throw Error('order')
              root.replaceChild(a, a)
              const fragment = document.createDocumentFragment()
              for (let i = 0; i < 10; i++) fragment.append(String(i))
              root.replaceChild(fragment, a)
              root.replaceChild(fragment, b)
              try { root.replaceChild(document.body, d) } catch (e) {
                if (e.name !== 'HierarchyRequestError' || d.parentNode !== root) throw e
                document.title = root.textContent
              }
            </script>
            """.trimIndent(),
        )
        assertContains(html, "<title>0123456789D</title>")
    }

    @Test
    fun replacesAChildWithOneObservedFragmentAndPreservesBreaksOnlyInInnerText() {
        val html = browser.renderHtml(
            """
            <main><i>old</i></main>
            <script>
              const root = document.querySelector('main'), old = root.firstChild
              const fragment = document.createDocumentFragment()
              fragment.append('a', document.createElement('br'), 'b')
              const observer = new MutationObserver(() => {})
              observer.observe(root, {childList:true})
              if (root.replaceChild(fragment, old) !== old || old.parentNode || fragment.firstChild) throw Error('move')
              const records = observer.takeRecords()
              if (records.length !== 1 || records[0].removedNodes[0] !== old ||
                  records[0].addedNodes.length !== 3) throw Error('records')
              try { root.replaceChild(old, old) } catch (e) {
                if (e.name !== 'NotFoundError') throw e
                document.title = root.textContent + '/' + root.innerText.replace('\n', '-')
              }
            </script>
            """.trimIndent(),
        )
        assertContains(html, "<title>ab/a-b</title>")
    }

    @Test
    fun dispatchesInitializedEventsAndInsertsSelectOptionsInOrder() {
        val html = browser.renderHtml(
            """
            <select><optgroup><option value="c">C</option></optgroup></select><input type="file">
            <script>
              const select = document.querySelector('select'), input = document.querySelector('input')
              if (!(input.files instanceof FileList) || input.files.length || input.files.item(0)) throw Error('files')
              for (const name of ['a','b','d']) {
                const option = document.createElement('option')
                option.value = name
                select.add(option, name === 'a' ? 0 : name === 'b' ? select.options[1] : null)
              }
              const event = document.createEvent('CustomEvent')
              document.addEventListener('done', e => {
                e.initEvent('ignored')
                if (e.type === 'done') document.title = e.detail
              })
              event.initCustomEvent('done', true, true, Array.from(select.options, o => o.value).join(''))
              select.dispatchEvent(event)
            </script>
            """.trimIndent(),
        )
        assertContains(html, "<title>abcd</title>")
    }

    @Test
    fun queuesClonedMessagesUntilTheReceiverStartsAndDropsClosedPortTasks() {
        val html = browser.renderHtml(
            """
            <p></p><script>
              const {port1, port2} = new MessageChannel()
              const payload = {label: 'before'}
              port1.postMessage(payload)
              payload.label = 'after'
              port2.onmessage = event => {
                const out = document.querySelector('p')
                out.textContent += event.data.label
                port2.close()
              }
              port1.postMessage(payload)
              if (document.querySelector('p').textContent) throw Error('synchronous delivery')
            </script>
            """.trimIndent(),
        )
        assertContains(html, "<p>before</p>")
    }

    @Test
    fun keepsBlobUrlsInMemoryAndRejectsReadsAfterRevocation() {
        val html = browser.renderHtml(
            """
            <p></p><script>
              const file = new File(['hello'], 'message', {type: 'text/plain', lastModified: 1})
              const url = URL.createObjectURL(file)
              const read = () => {
                const xhr = new XMLHttpRequest()
                xhr.open('GET', url, false)
                xhr.send()
                return xhr.responseText
              }
              const text = read()
              URL.revokeObjectURL(url)
              document.querySelector('p').textContent = [file.name, text, read()].join('/')
            </script>
            """.trimIndent(),
        )
        assertContains(html, "<p>message/hello/</p>")
    }

    @Test
    fun tracksViewportOverflowAndTheCurrentScrollOffset() {
        val html = browser.renderHtml(
            """
            <style>body { margin: 0 } main {height: 1200px}</style>
            <main></main>
            <script>
              const root = document.scrollingElement
              const before = root.scrollHeight
              root.scrollTop = 90
              const top = window.scrollY
              window.scrollTo(0, 0)
              document.querySelector('main').remove()
              document.title = [before, top, root.scrollTop, root.scrollHeight].join('/')
            </script>
            """.trimIndent(),
        )
        assertContains(html, "<title>1200/90/0/720</title>")
    }

    @Test
    fun mutatesInlineRulesWithoutEditingMarkupOrLeakingPseudoStyles() {
        val html = browser.renderHtml(
            """
            <style>@media (min-width: 60em) { p:after { content: "wide" } }</style>
            <p></p><script>
              const style = document.querySelector('style'), sheet = style.sheet
              const p = document.querySelector('p'), css = getComputedStyle(p), text = style.textContent
              const after = getComputedStyle(p, '::after')
              sheet.insertRule('p {opacity:0.5}', 1)
              const values = [sheet.cssRules.length, after.content, css.opacity]
              if (style.textContent !== text || css.content === after.content) throw Error('isolation')
              sheet.deleteRule(1)
              values.push(css.opacity)
              style.textContent = 'p::after { content: "narrow" }'
              values.push(after.content, sheet.cssRules.length)
              document.title = values.join('/')
            </script>
            """.trimIndent(),
        )
        assertContains(html, """<title>2/"wide"/0.5/1/"narrow"/1</title>""")
    }
}

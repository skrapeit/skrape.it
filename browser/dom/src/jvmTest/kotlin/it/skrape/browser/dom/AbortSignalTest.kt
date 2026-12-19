package it.skrape.browser.dom

import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.assertions.contains
import strikt.assertions.isEqualTo

@Tag("dom-runtime")
internal class AbortSignalTest {
    private val site = LocalPage()

    @Test
    fun abortsOnceWithTheOriginalReasonAndSignalsDependentsBeforeCallbacks() =
        runBlocking<Unit> {
            val page =
                site.visit(
                    """
                    <script>
                      const first = new AbortController()
                      const second = new AbortController()
                      const signal = first.signal
                      const combined = AbortSignal.any([signal, AbortSignal.any([signal, second.signal])])
                      const reason = { closed: true }
                      const log = [signal instanceof EventTarget, signal instanceof AbortSignal, signal === first.signal]
                      signal.throwIfAborted()
                      signal.onabort = event => {
                        log.push(event.target === signal, combined.aborted)
                        second.abort('later')
                      }
                      combined.addEventListener('abort', () => log.push('combined'))
                      first.abort(reason)
                      first.abort()
                      try { combined.throwIfAborted() } catch (error) { log.push(error === reason) }
                      const early = AbortSignal.any([AbortSignal.abort(null), signal])
                      log.push(early.aborted, early.reason === null)
                      document.title = log.join('/')
                    </script>
                    """.trimIndent(),
                )
            expectThat(page.html).contains("<title>true/true/true/true/true/combined/true/true/true</title>")
        }

    @Test
    fun removesOnlyActiveRegistrationsBeforeDispatchingAbort() =
        runBlocking<Unit> {
            val page =
                site.visit(
                    """
                    <button></button>
                    <script>
                      const target = document.querySelector('button')
                      const owner = new AbortController()
                      const signal = owner.signal
                      const log = []
                      const fire = () => target.dispatchEvent(new Event('tick'))
                      const saved = () => log.push('saved')
                      const once = () => log.push('once')
                      target.addEventListener('tick', saved, { signal })
                      target.removeEventListener('tick', saved)
                      target.addEventListener('tick', saved)
                      target.addEventListener('tick', saved, { signal })
                      target.addEventListener('tick', once, { signal, once: true })
                      target.addEventListener('tick', () => log.push('capture'), { signal, capture: true })
                      signal.dispatchEvent(new Event('abort'))
                      fire()
                      target.addEventListener('tick', once)
                      signal.addEventListener('abort', event => { fire(); event.stopImmediatePropagation() })
                      owner.abort()
                      target.addEventListener('tick', () => log.push('late'), { signal })
                      fire()
                      log.push(signal.reason instanceof DOMException, signal.reason.name, signal.reason.code)
                      document.title = log.join('/')
                    </script>
                    """.trimIndent(),
                )
            expectThat(page.html).contains("<title>capture/saved/once/saved/once/saved/once/true/AbortError/20</title>")
        }

    @Test
    fun cancellationSkipsNetworkAndRejectsUnreadResponseBodies() =
        runBlocking<Unit> {
            val page =
                site.visit(
                    """
                    <script>
                      (async () => {
                        const owner = new AbortController()
                        const reason = { cancelled: true }
                        const reject = promise => promise.then(() => false, error => error === reason)
                        const pending = reject(fetch('/pending', { signal: owner.signal }))
                        owner.abort(reason)
                        const early = reject(fetch('/early', { signal: owner.signal }))
                        const active = new AbortController()
                        const response = await fetch('/live', { signal: active.signal })
                        const copy = response.clone()
                        active.abort(reason)
                        const invalid = fetch('/invalid', { signal: {} }).catch(error => error.name)
                        document.title = [await pending, await early, await reject(response.text()),
                          await reject(copy.json()), await invalid, await (await fetch('/ok')).text()].join('/')
                      })()
                    </script>
                    """.trimIndent(),
                    "/live" to "{}",
                    "/ok" to "ok",
                )
            expectThat(page.html).contains("<title>true/true/true/true/TypeError/ok</title>")
            expectThat(site.requests.toList()).isEqualTo(listOf("/", "/live", "/ok"))
        }

    @Test
    fun timeoutUsesTheBoundedVirtualClock() =
        runBlocking<Unit> {
            val page =
                site.visit(
                    """
                    <script>
                      const signal = AbortSignal.timeout(10)
                      document.title = String(signal.aborted)
                      setTimeout(() => document.title += '/' + signal.aborted, 5)
                      signal.onabort = () => document.title += '/' + signal.reason.name
                    </script>
                    """.trimIndent(),
                )
            expectThat(page.html).contains("<title>false/false/TimeoutError</title>")
        }
}

package it.skrape.browser.dom

import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.assertions.contains

@Tag("dom-runtime")
internal class StructuredCloneTest {
    private val site = LocalPage()

    @Test
    fun copiesSharedAndCyclicStateWithoutFillingSparseSlots() = runBlocking<Unit> {
        val page = site.visit(
            """
            <script>
              const item = { label: 'original' }
              const state = { item, slots: [, item, undefined, -0, NaN, 42n] }
              state.slots.length = 9
              state.slots.owner = state
              const clone = structuredClone(state, { transfer: [] })
              clone.item.label = 'copy'
              const slots = clone.slots
              document.title = [item.label, slots[1].label, slots.owner === clone, slots.length,
                0 in slots, 2 in slots, slots[2], Object.is(slots[3], -0), Number.isNaN(slots[4]),
                typeof slots[5], structuredClone(undefined) === undefined].join('/')
            </script>
            """.trimIndent(),
        )
        expectThat(page.html).contains("<title>original/copy/true/9/false/true//true/true/bigint/true</title>")
    }

    @Test
    fun copiesOnlyEnumerableStringKeysAsDataAndKeepsTheDefaultPrototype() = runBlocking<Unit> {
        val page = site.visit(
            """
            <script>
              let reads = 0
              const record = Object.create(null)
              record.__proto__ = { tag: 'own' }
              Object.defineProperty(record, 'answer', { enumerable: true, get() {
                reads++
                delete record.later
                return 42
              } })
              record.later = function () {}
              Object.defineProperty(record, 'hidden', { value: Symbol() })
              record[Symbol()] = function () {}
              const clone = structuredClone(record)
              const initial = clone.answer
              clone.answer++
              document.title = [Object.keys(clone), Object.getPrototypeOf(clone) === Object.prototype,
                clone.__proto__.tag, clone.tag, initial, clone.answer, reads].join('/')
            </script>
            """.trimIndent(),
        )
        expectThat(page.html).contains("<title>__proto__,answer/true/own//42/43/1</title>")
    }

    @Test
    fun failsExplicitlyForUnsupportedTypesAndLimitsAndPropagatesGetterErrors() = runBlocking<Unit> {
        val page = site.visit(
            """
            <script>
              function check(value, options) {
                try { structuredClone(value, options) }
                catch (error) {
                  if (error instanceof DOMException && error.name === 'DataCloneError' && error.code === 25) return
                  throw error
                }
                throw Error('Expected DataCloneError')
              }
              const buffer = new ArrayBuffer(8)
              check({ item: Symbol() })
              check([() => {}])
              check(document.createElement('span'))
              check(new Map())
              check(Object.setPrototypeOf(new Map([['a', 1]]), null))
              check(Object.setPrototypeOf(new Uint8Array([42]), Object.prototype))
              check(new Proxy({}, { getPrototypeOf() { throw Error('unexpected trap') } }))
              check(new Proxy([], {}))
              check(window)
              check({}, { transfer: [buffer] })
              check(Array(10001))
              check([Array(6000), Array(6000)])
              let deep = {}
              for (let i = 0; i < 32; ++i) deep = { deep }
              check(deep)
              const results = []
              try { structuredClone({ get key() { throw buffer } }) } catch (e) { results.push(e === buffer) }
              try { structuredClone() } catch (e) { results.push(e instanceof TypeError) }
              try { structuredClone({}, 42) } catch (e) { results.push(e instanceof TypeError) }
              document.title = [...results, buffer.byteLength, typeof isCloneContainer].join('/')
            </script>
            """.trimIndent(),
        )
        expectThat(page.html).contains("<title>true/true/true/8/undefined</title>")
    }
}

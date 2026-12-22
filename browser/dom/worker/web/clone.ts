import { DOMException, Event, EventTarget } from './events'

const isCloneContainer: (value: object, record: object) => boolean = Reflect.get(globalThis, 'isCloneContainer')
Reflect.deleteProperty(globalThis, 'isCloneContainer')
const record = {}
const { prototype, getPrototypeOf, keys, hasOwn, defineProperty } = Object
const { isArray } = Array
const { max } = Math

function unsupported(): never {
  throw new DOMException('Value cannot be cloned by this renderer.', 'DataCloneError')
}

// Page settings and state: primitives, plain records and arrays only. Never
// silently discard the contents of a platform object or detach a buffer.
function structuredClone(input: unknown, options: { transfer?: unknown[] } = {}) {
  if (!arguments.length) throw TypeError('Expected a value to clone')
  if (options != null && typeof options !== 'object' && typeof options !== 'function') throw TypeError('Expected options')
  const transfer = options?.transfer
  if (transfer !== undefined && (!isArray(transfer) || transfer.length)) unsupported()

  const seen = new Map<object, object>()
  let remaining = 10_000
  function copy(value: unknown, depth: number): unknown {
    if (typeof value === 'symbol' || typeof value === 'function') unsupported()
    if (value === null || typeof value !== 'object') return value
    const known = seen.get(value)
    if (known) return known
    if (depth >= 32 || value === globalThis || !isCloneContainer(value, record)) unsupported()

    const array = isArray(value)
    const proto = getPrototypeOf(value)
    if (!array && proto !== prototype && proto !== null) unsupported()
    const names = keys(value)
    // Count sparse slots too, before allocating the destination.
    remaining -= array ? max(value.length, names.length) : names.length
    if (remaining < 0) unsupported()
    const result = array ? new Array(value.length) : {}
    seen.set(value, result)
    for (const key of names) {
      // A previous getter may have deleted this key. Define data properties
      // directly so even an own "__proto__" cannot change the prototype.
      if (!hasOwn(value, key)) continue
      defineProperty(result, key, {
        value: copy(Reflect.get(value, key), depth + 1),
        enumerable: true, writable: true, configurable: true,
      })
    }
    return result
  }
  return copy(input, 0)
}

class MessageEvent extends Event {
  readonly data: unknown
  constructor(type: string, options: { data?: unknown } = {}) {
    super(type)
    this.data = options.data
  }
}

// Message delivery uses the page's bounded task queue and clone implementation.
class MessagePort extends EventTarget {
  #pending: unknown[] = []
  #started = false
  #listener: ((event: MessageEvent) => void) | null = null
  #peer?: MessagePort
  constructor(peer?: MessagePort) {
    super()
    if (peer) {
      this.#peer = peer
      peer.#peer = this
    }
  }
  get onmessage() { return this.#listener }
  set onmessage(listener) {
    this.#listener = listener
    if (listener) this.start()
  }
  postMessage(value: unknown, transfer: unknown[] = []) {
    const peer = this.#peer
    if (!peer) return
    if (peer.#pending.length >= 512) throw RangeError('Port message limit')
    peer.#pending.push(structuredClone(value, { transfer }))
    if (peer.#started) peer.#deliver()
  }
  #deliver() {
    const data = this.#pending.shift()
    setTimeout(() => {
      if (this.#peer) this.dispatchEvent(new MessageEvent('message', { data }))
    }, 0)
  }
  start() {
    this.#started = true
    while (this.#pending.length) this.#deliver()
  }
  close() {
    if (this.#peer) this.#peer.#peer = undefined
    this.#peer = undefined
    this.#pending.length = 0
  }
}
class MessageChannel {
  readonly port1 = new MessagePort()
  readonly port2 = new MessagePort(this.port1)
}

Object.assign(globalThis, { structuredClone, MessageChannel, MessageEvent, MessagePort })

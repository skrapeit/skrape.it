import { document } from './dom'
import { TextDecoder, TextEncoder, utf8Width } from './encoding'
import { type AbortSignal, Event, EventTarget, signalState } from './events'
import { location, URL } from './url'

type BlobPart = string | Blob | ArrayBuffer | ArrayBufferView

// Keep the text path lazy. A binary response never passes through a UTF-8 decoder
// until a script explicitly reads it as text.
class Blob {
  #data: string | Uint8Array
  readonly type: string
  constructor(parts: BlobPart[] = [], options: { type?: string } = {}) {
    this.type = (options.type ?? '').toLowerCase()
    if (parts.every(part => typeof part === 'string')) {
      this.#data = parts.join('')
      return
    }
    const chunks = parts.map(part => {
      if (part instanceof Blob) return part.#bytes()
      if (ArrayBuffer.isView(part)) return new Uint8Array(part.buffer, part.byteOffset, part.byteLength)
      if (part instanceof ArrayBuffer) return new Uint8Array(part)
      return new TextEncoder().encode(String(part))
    })
    const data = new Uint8Array(chunks.reduce((size, chunk) => size + chunk.length, 0))
    let offset = 0
    for (const chunk of chunks) {
      data.set(chunk, offset)
      offset += chunk.length
    }
    this.#data = data
  }
  static fromResource(raw: string | Uint8Array, offset: number) {
    if (typeof raw === 'string') return new Blob([raw.slice(offset)])
    const type = String.fromCharCode(raw[0]) === 'W' ? 'application/wasm' : 'application/octet-stream'
    const blob = new Blob([], { type })
    blob.#data = raw.subarray(offset)
    return blob
  }
  #bytes() {
    return typeof this.#data === 'string' ? new TextEncoder().encode(this.#data) : this.#data
  }
  get size() {
    if (typeof this.#data !== 'string') return this.#data.byteLength
    let bytes = 0
    for (const char of this.#data) bytes += utf8Width(char)
    return bytes
  }
  get [Symbol.toStringTag]() { return 'Blob' }
  get content() { return typeof this.#data === 'string' ? this.#data : new TextDecoder().decode(this.#data) }
  buffer() {
    return typeof this.#data === 'string' ? new TextEncoder().encode(this.#data).buffer : this.#data.slice().buffer
  }
  async text() { return this.content }
  async arrayBuffer() { return this.buffer() }
}

class Response {
  get ok() { return this.status >= 200 && this.status < 300 }
  get type() { return !this.status ? 'opaque' : new URL(this.url).origin === location.origin ? 'basic' : 'cors' }
  #signal?: AbortSignal
  constructor(
    readonly url: string,
    readonly payload: Blob,
    readonly status: number,
    readonly redirected: boolean,
    signal?: AbortSignal,
  ) {
    this.#signal = signal
  }
  get headers() {
    return { get: (name: string) => name.toLowerCase() === 'content-type' ? this.payload.type || null : null }
  }
  #body() {
    this.#signal?.throwIfAborted()
    return this.payload
  }
  async text() { return this.#body().content }
  async blob() { return this.#body() }
  async arrayBuffer() { return this.#body().buffer() }
  async json() { return JSON.parse(this.#body().content) }
  clone() { return new Response(this.url, this.payload, this.status, this.redirected, this.#signal) }
}
type RequestOptions = {
  method?: string
  signal?: AbortSignal | null
  mode?: string
  credentials?: string
  headers?: unknown
}
function request(url: string, method: string, signal?: AbortSignal, options: RequestOptions = {}) {
  if (method.toUpperCase() !== 'GET') throw TypeError('Only GET is supported')
  const target = new URL(String(url), document.baseURI)
  if (target.origin === 'null') throw TypeError('unsupported resource')
  const u = target.href
  const mode = options.mode ?? 'cors'
  const credentials = options.credentials ?? 'same-origin'
  if (!['cors', 'no-cors', 'same-origin'].includes(mode)) throw TypeError('Invalid request mode')
  if (!['omit', 'same-origin', 'include'].includes(credentials)) throw TypeError('Invalid credentials mode')
  if (options.headers && Object.keys(options.headers).length) throw TypeError('Request headers unsupported')
  const flags = (mode + ':' + credentials).replace(/-/g, '_').toUpperCase()
  const raw = bridge('net', 0, u, flags)
  if (!raw) throw TypeError('Resource unavailable')
  // WorkerWire.FETCH. Decode only the header, even for a multi-megabyte binary body.
  const end = typeof raw === 'string' ? raw.indexOf('\n') : raw.indexOf(10)
  if (end < 5) throw TypeError('Invalid response header')
  const header = typeof raw === 'string' ? raw.slice(1, end) : new TextDecoder().decode(raw.subarray(1, end))
  const status = Number(header.slice(0, 3))
  const redirected = header[3] === '1'
  return new Response(status ? header.slice(4) || u : '', Blob.fromResource(raw, end + 1), status, redirected, signal)
}
interface XMLHttpRequest extends EventTarget {}
class XMLHttpRequest extends EventTarget {
  static readonly DONE = 4
  readonly DONE = 4
  declare url: string
  declare method: string
  declare async: boolean
  declare job: number
  declare readyState: number
  declare status: number
  declare statusText: string
  declare responseURL: string
  declare response: unknown
  withCredentials = false
  declare responseText: string
  declare responseType: string
  constructor() {
    super()
    this.status = 0
    this.readyState = 0
    this.responseType = ''
    this.responseText = ''
  }
  advance(s: number) {
    this.readyState = s
    this.dispatchEvent(new Event('readystatechange'))
  }
  open(method: string, url: string, async = true) {
    this.method = method
    this.url = url
    this.async = async
    this.advance(1)
  }
  setRequestHeader(k: string, v: string) {
    throw Error('Request headers unsupported')
  }
  abort() {
    clearTimeout(this.job)
    this.readyState = 0
    this.dispatchEvent(new Event('abort'))
  }
  send() {
    const run = () => {
      let result
      try {
        result = request(this.url, this.method, undefined, { credentials: this.withCredentials ? 'include' : 'same-origin' })
      } catch (e) {
        this.advance(4)
        this.dispatchEvent(new Event('error'))
        this.dispatchEvent(new Event('loadend'))
        return
      }
      this.status = result.status
      this.responseURL = result.url
      this.statusText = result.status === 200 ? 'OK' : ''
      this.advance(2)
      switch (this.responseType) {
        case 'arraybuffer':
          this.response = result.payload.buffer()
          break
        case 'blob':
          this.response = result.payload
          break
        case 'json':
          try {
            this.response = JSON.parse(result.payload.content)
          } catch {
            this.response = null
          }
          break
        default:
          this.response = this.responseText = result.payload.content
      }
      this.advance(3)
      this.advance(4)
      this.dispatchEvent(new Event('load'))
      this.dispatchEvent(new Event('loadend'))
    }
    if (this.async) this.job = setTimeout(run, 0)
    else run()
  }
}
Object.assign(globalThis, {
  Blob,
  Response,
  XMLHttpRequest,
  async fetch(url: string, options: RequestOptions = {}) {
    const method = options.method || 'GET'
    const signal = options.signal
    if (signal == null) return request(url, method, undefined, options)
    const state = signalState(signal)
    const target = String(url)
    // Let same-turn cancellation win before crossing the synchronous host bridge.
    if (state.reason === undefined) await Promise.resolve()
    if (state.reason !== undefined) throw state.reason
    return request(target, method, signal, options)
  },
})

export { Response }

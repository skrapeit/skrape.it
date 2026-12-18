import { document } from './dom'
import { TextDecoder, TextEncoder, utf8Width } from './encoding'
import { Event, EventTarget } from './events'
import { URL } from './url'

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
  static fromResource(raw: string | Uint8Array) {
    if (typeof raw === 'string') return new Blob([raw.slice(1)])
    const type = String.fromCharCode(raw[0]) === 'W' ? 'application/wasm' : 'application/octet-stream'
    const blob = new Blob([], { type })
    blob.#data = raw.subarray(1)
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
  readonly status = 200
  readonly ok = true
  readonly url: string
  readonly payload: Blob
  constructor(url: string, payload: Blob) {
    this.url = url
    this.payload = payload
  }
  get headers() {
    return { get: (name: string) => name.toLowerCase() === 'content-type' ? this.payload.type || null : null }
  }
  async text() { return this.payload.content }
  async blob() { return this.payload }
  async arrayBuffer() { return this.payload.buffer() }
  async json() { return JSON.parse(this.payload.content) }
  clone() { return new Response(this.url, this.payload) }
}
function request(url: string, method: string) {
  if (method.toUpperCase() !== 'GET') throw TypeError('Only GET is supported')
  const target = new URL(String(url), document.baseURI)
  if (target.origin === 'null') throw TypeError('unsupported resource')
  const u = target.href
  const raw = bridge('net', 0, u, '')
  if (!raw) throw TypeError('Resource unavailable')
  return new Response(u, Blob.fromResource(raw))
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
        result = request(this.url, this.method)
      } catch (e) {
        this.advance(4)
        this.dispatchEvent(new Event('error'))
        this.dispatchEvent(new Event('loadend'))
        return
      }
      this.status = result.status
      this.responseURL = result.url
      this.statusText = 'OK'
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
  fetch: async (url: string, options: { method?: string } = {}) => request(url, options.method || 'GET'),
})

export { Response }

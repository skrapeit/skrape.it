import { call } from './bridge'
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

class File extends Blob {
  readonly name: string
  readonly lastModified: number
  constructor(parts: BlobPart[], name: string, options: { type?: string; lastModified?: number } = {}) {
    super(parts, options)
    this.name = String(name)
    this.lastModified = options.lastModified ?? Date.now()
  }
  override get [Symbol.toStringTag]() { return 'File' }
}

// Page-local handles. Never pass a blob URL through the host's network loader.
const objectURLs = new Map<string, Blob>()
Object.assign(URL, {
  createObjectURL(blob: Blob) {
    if (!(blob instanceof Blob)) throw TypeError('Expected Blob')
    if (objectURLs.size >= 256) throw RangeError('Object URL limit')
    const address = 'blob:' + location.origin + '/' + call('blobId')
    objectURLs.set(address, blob)
    return address
  },
  revokeObjectURL(url: string) { objectURLs.delete(String(url)) },
})

class Response {
  get ok() { return this.status >= 200 && this.status < 300 }
  get type() { return !this.status ? 'opaque' : this.kind || (new URL(this.url).origin === location.origin ? 'basic' : 'cors') }
  #signal?: AbortSignal
  constructor(
    readonly url: string,
    readonly payload: Blob,
    readonly status: number,
    readonly redirected: boolean,
    signal?: AbortSignal,
    readonly headers = new Headers(),
    readonly kind?: string,
  ) {
    this.#signal = signal
    if (payload.type && !headers.has('content-type')) headers.set('content-type', payload.type)
  }
  #body() {
    this.#signal?.throwIfAborted()
    return this.payload
  }
  async text() { return this.#body().content }
  async blob() { return this.#body() }
  async arrayBuffer() { return this.#body().buffer() }
  async json() { return JSON.parse(this.#body().content) }
  clone() { return new Response(this.url, this.payload, this.status, this.redirected, this.#signal, new Headers(this.headers), this.kind) }
}
type HeaderInit = Record<string, string> | Iterable<[string, string]>
class Headers {
  #values = new Map<string, string>()
  constructor(init?: HeaderInit) {
    if (!init) return
    const entries = Symbol.iterator in Object(init) ? init as Iterable<[string, string]> : Object.entries(init)
    for (const pair of entries) {
      if (pair.length !== 2) throw TypeError('Invalid header pair')
      this.append(pair[0], pair[1])
    }
  }
  #name(name: string) {
    const key = String(name).toLowerCase()
    if (!/^[a-z0-9!#$%&'*+.^_\x60|~-]+$/.test(key)) throw TypeError('Invalid header name')
    return key
  }
  set(name: string, value: string) {
    const text = String(value).replace(/^[ \t]+|[ \t]+$/g, '')
    if (/[^\t\x20-\x7e]/.test(text)) throw TypeError('Invalid header value')
    this.#values.set(this.#name(name), text)
  }
  append(name: string, value: string) {
    const previous = this.get(name)
    this.set(name, previous === null ? value : previous + ', ' + value)
  }
  get(name: string) { return this.#values.get(this.#name(name)) ?? null }
  has(name: string) { return this.#values.has(this.#name(name)) }
  delete(name: string) { this.#values.delete(this.#name(name)) }
  entries() { return this.#values.entries() }
  [Symbol.iterator]() { return this.entries() }
}

type RequestOptions = {
  method?: string
  signal?: AbortSignal | null
  mode?: string
  credentials?: string
  headers?: HeaderInit
  body?: string | null
}
function request(url: string, method: string, signal?: AbortSignal, options: RequestOptions = {}) {
  method = String(method).toUpperCase()
  if (!['GET', 'HEAD', 'POST', 'PUT', 'DELETE', 'PATCH', 'OPTIONS'].includes(method))
    throw TypeError('Unsupported HTTP method')
  const target = new URL(String(url), document.baseURI)
  if (target.protocol === 'blob:') {
    const address = target.href.split('#', 1)[0]
    const blob = objectURLs.get(address)
    if (!blob || method !== 'GET' || options.body != null) throw TypeError('Resource unavailable')
    const headers = new Headers({ 'content-type': blob.type, 'content-length': String(blob.size) })
    return new Response(address, blob, 200, false, signal, headers)
  }
  if (target.origin === 'null') throw TypeError('unsupported resource')
  const u = target.href
  const mode = options.mode ?? 'cors'
  const credentials = options.credentials ?? 'same-origin'
  if (!['cors', 'no-cors', 'same-origin'].includes(mode)) throw TypeError('Invalid request mode')
  if (!['omit', 'same-origin', 'include'].includes(credentials)) throw TypeError('Invalid credentials mode')
  const headers = new Headers(options.headers)
  const body = options.body
  if (body != null) {
    if (typeof body !== 'string' || method === 'GET' || method === 'HEAD') throw TypeError('Invalid request body')
    if (!headers.has('content-type')) headers.set('content-type', 'text/plain;charset=UTF-8')
  }
  const flags = (mode + ':' + credentials).replace(/-/g, '_').toUpperCase()
  const fields = [flags, method]
  for (const [name, value] of headers) fields.push(name + ':' + value)
  const raw = bridge('net', 0, u, fields.join('\n') + '\n\n' + (body == null ? '' : '+' + body))
  if (!raw) throw TypeError('Resource unavailable')
  // WorkerWire.FETCH. Decode only the header, even for a multi-megabyte binary body.
  const end = typeof raw === 'string' ? raw.indexOf('\n') : raw.indexOf(10)
  if (end < 5) throw TypeError('Invalid response header')
  const header = typeof raw === 'string' ? raw.slice(1, end) : new TextDecoder().decode(raw.subarray(1, end))
  const status = Number(header.slice(0, 3))
  const redirected = header[3] === '1'
  const [address, kind, ...values] = header.slice(4).split('\t')
  const metadata = new Headers()
  for (const field of values) {
    const colon = field.indexOf(':')
    metadata.append(field.slice(0, colon), field.slice(colon + 1))
  }
  return new Response(status ? address || u : '', Blob.fromResource(raw, end + 1), status, redirected, signal, metadata, kind)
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
  #headers = new Headers()
  #received = new Headers()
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
    this.#headers = new Headers()
    this.#received = new Headers()
    this.status = 0
    this.responseText = this.responseURL = ''
    this.response = null
    this.method = method
    this.url = url
    this.async = async
    this.advance(1)
  }
  setRequestHeader(k: string, v: string) {
    if (this.readyState !== 1) throw Error('Invalid state')
    this.#headers.append(k, v)
  }
  getResponseHeader(name: string) { return this.#received.get(name) }
  getAllResponseHeaders() {
    return [...this.#received].sort().map(([name, value]) => name + ': ' + value + '\r\n').join('')
  }
  abort() {
    clearTimeout(this.job)
    this.readyState = 0
    this.dispatchEvent(new Event('abort'))
  }
  send(body?: string | null) {
    const headers = new Headers(this.#headers)
    const run = () => {
      let result
      try {
        result = request(this.url, this.method, undefined, {
          credentials: this.withCredentials ? 'include' : 'same-origin',
          headers,
          body: ['GET', 'HEAD'].includes(this.method.toUpperCase()) ? null : body,
        })
      } catch (e) {
        this.advance(4)
        this.dispatchEvent(new Event('error'))
        this.dispatchEvent(new Event('loadend'))
        return
      }
      this.#received = result.headers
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
  File,
  Headers,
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

export { Blob, Response }

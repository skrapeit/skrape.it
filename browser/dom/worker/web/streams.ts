import { TextEncoder } from './encoding'

// Push-only, in-memory streams for reading inline data. No network or native resources.
type Chunk = { value: unknown; done: boolean }
type Pending = { resolve: (chunk: Chunk) => void; reject: (error: unknown) => void }
type Controller = {
  enqueue(value: unknown): void
  close(): void
  error(reason: unknown): void
}
type Source = {
  start?(controller: Controller): unknown
  cancel?(reason: unknown): unknown
  pull?: unknown
  type?: unknown
}
type Transformer = {
  start?(controller: Controller): unknown
  transform?(chunk: unknown, controller: Controller): unknown
  flush?(controller: Controller): unknown
}

const end = (): Chunk => ({ value: undefined, done: true })
const pipe = Symbol('pipe')
const limit = 512
const NativePromise = Promise

class ReadableStream {
  readonly #source: Source
  readonly #queue: unknown[] = []
  readonly #requests: Pending[] = []
  #closing = false
  #failure?: { reason: unknown }
  #reader?: { resolve: () => void; reject: (reason: unknown) => void }

  constructor(source: Source = {}) {
    if (source.type !== undefined || source.pull !== undefined) throw TypeError('Only push streams are supported')
    this.#source = source
    const controller: Controller = {
      enqueue: value => {
        if (this.#closing) throw TypeError('Stream is closed')
        const request = this.#requests.shift()
        if (request) request.resolve({ value, done: false })
        else if (this.#queue.length < limit) this.#queue.push(value)
        else throw RangeError('Stream queue budget exceeded')
      },
      close: () => {
        if (this.#closing) throw TypeError('Stream is closed')
        this.#close()
      },
      error: reason => {
        if (this.#finished) return
        this.#closing = true
        this.#failure = { reason }
        this.#queue.length = 0
        this.#reader?.reject(reason)
        for (const request of this.#requests.splice(0)) request.reject(reason)
      },
    }
    NativePromise.resolve(source.start?.(controller)).catch(controller.error)
  }

  get locked() { return !!this.#reader }
  get #finished() { return this.#closing && !this.#queue.length }

  #close() {
    this.#closing = true
    if (this.#finished) this.#reader?.resolve()
    for (const request of this.#requests.splice(0)) request.resolve(end())
  }

  async #read() {
    if (this.#failure) throw this.#failure.reason
    if (this.#queue.length) {
      const value = this.#queue.shift()
      if (this.#finished) this.#reader?.resolve()
      return { value, done: false }
    }
    if (this.#closing) return end()
    if (this.#requests.length >= limit) throw RangeError('Stream read budget exceeded')
    return new NativePromise<Chunk>((resolve, reject) => this.#requests.push({ resolve, reject }))
  }

  async #cancel(reason?: unknown) {
    if (this.#failure) throw this.#failure.reason
    if (this.#finished) return
    this.#queue.length = 0
    this.#close()
    await this.#source.cancel?.(reason)
  }

  getReader(options?: { mode?: unknown }) {
    if (this.locked || options?.mode !== undefined) throw TypeError('Expected an unlocked default stream')
    const closed = new NativePromise<void>((resolve, reject) => {
      this.#reader = { resolve, reject }
      if (this.#failure) reject(this.#failure.reason)
      else if (this.#finished) resolve()
    })
    closed.catch(() => {})
    const reader = this.#reader
    const invalid = () => NativePromise.reject(TypeError('Reader released'))
    return {
      closed,
      read: () => this.#reader === reader ? this.#read() : invalid(),
      cancel: (reason?: unknown) => this.#reader === reader ? this.#cancel(reason) : invalid(),
      releaseLock: () => {
        if (!reader || this.#reader !== reader) return
        this.#reader = undefined
        reader.reject(TypeError('Reader released'))
        for (const request of this.#requests.splice(0)) request.reject(TypeError('Reader released'))
      },
    }
  }

  pipeThrough(stream: TransformStream) {
    return stream[pipe](this)
  }
}

// A transform consumes one input at a time, awaiting each transform before reading again.
class TransformStream {
  readonly readable: ReadableStream
  readonly #transformer: Transformer
  #controller!: Controller
  #ready!: Promise<unknown>
  #cancelled = false
  #reader?: ReturnType<ReadableStream['getReader']>

  constructor(transformer: Transformer = {}) {
    this.#transformer = transformer
    this.readable = new ReadableStream({
      start: controller => {
        this.#controller = controller
        this.#ready = NativePromise.resolve(transformer.start?.(controller))
        return this.#ready
      },
      cancel: reason => {
        this.#cancelled = true
        return this.#reader?.cancel(reason)
      },
    })
  }

  [pipe](source: ReadableStream) {
    if (this.#reader) throw TypeError('Transform already connected')
    const reader = source.getReader()
    this.#reader = reader
    const target = this.#controller, transformer = this.#transformer
    const pump = async () => {
      try {
        await this.#ready
        while (true) {
          const { value, done } = await reader.read()
          if (this.#cancelled) return
          if (done) break
          if (transformer.transform) await transformer.transform(value, target)
          else target.enqueue(value)
        }
        await transformer.flush?.(target)
        target.close()
      } catch (reason) {
        target.error(reason)
        await reader.cancel(reason).catch(() => {})
      } finally {
        reader.releaseLock()
      }
    }
    void pump()
    return this.readable
  }
}

class TextEncoderStream extends TransformStream {
  get encoding() { return 'utf-8' }
  constructor() {
    const encoder = new TextEncoder()
    let pending = ''
    super({
      transform(chunk, controller) {
        const text = pending + String(chunk)
        const last = text.charCodeAt(text.length - 1)
        pending = last >= 0xd800 && last <= 0xdbff ? text.slice(-1) : ''
        if (text.length > pending.length) controller.enqueue(encoder.encode(text.slice(0, text.length - pending.length)))
      },
      flush(controller) {
        if (pending) controller.enqueue(encoder.encode('\ufffd'))
      },
    })
  }
}

Object.assign(globalThis, { ReadableStream, TransformStream, TextEncoderStream })

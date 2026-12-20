// Only DOM nodes extend the event path. Other targets dispatch to their own listeners.
export const extendPath = Symbol()
export type EventPath = { current: object; target: object; closedRoot?: boolean }[]
const dispatchPath = Symbol()

class EventTarget {}
interface EventTarget {
  [extendPath]?(path: EventPath, composed: boolean): void
  dispatchEvent(event: Event): boolean
}
type Listener = ((event: Event) => void) | { handleEvent(event: Event): void }
type ListenerOptions = boolean | { once?: boolean; capture?: boolean; signal?: AbortSignal }
type EventOptions = { bubbles?: boolean; cancelable?: boolean; composed?: boolean }
// Keep the ordinary listener path allocation-free beyond its existing map entry.
type Registration = boolean | { once: boolean; detach(): void }
type Callbacks = Map<Listener, Registration>
const events = new WeakMap<object, Map<string, Callbacks>>()
const capture = new WeakMap<object, Map<string, Callbacks>>()
const registry = (options?: ListenerOptions) =>
  (typeof options === 'boolean' ? options : options?.capture) ? capture : events
class Event {
  declare type: string
  declare bubbles: boolean
  declare cancelable: boolean
  declare cancelBubble?: boolean
  declare immediate?: boolean
  defaultPrevented = false
  eventPhase = 0
  readonly composed: boolean
  declare message?: string
  declare target: object
  declare currentTarget: object | null
  constructor(type: string, options: EventOptions = {}) {
    this.type = type
    this.composed = !!options.composed
    this.bubbles = !!options.bubbles
    this.cancelable = !!options.cancelable
  }
  declare [dispatchPath]?: EventPath
  composedPath() {
    const path = this[dispatchPath]
    if (!path) return []
    let first = 0
    for (let i = 0; i < path.length && path[i].current !== this.currentTarget; i++) {
      if (path[i].closedRoot) first = i + 1
    }
    return path.slice(first).map(entry => entry.current)
  }
  stopPropagation() {
    this.cancelBubble = true
  }
  stopImmediatePropagation() {
    this.cancelBubble = this.immediate = true
  }
  preventDefault() {
    if (this.cancelable) this.defaultPrevented = true
  }
}
class KeyboardEvent extends Event {
  readonly key: string
  readonly code: string
  readonly keyCode: number
  readonly which: number
  constructor(type: string, options: {
    key?: string; code?: string; keyCode?: number; bubbles?: boolean; cancelable?: boolean; composed?: boolean
  } = {}) {
    super(type, options)
    this.key = options.key ?? ''
    this.code = options.code ?? ''
    this.which = this.keyCode = options.keyCode ?? 0
  }
}
function remove(callbacks: Callbacks, fn: Listener) {
  const registration = callbacks.get(fn)
  if (typeof registration === 'object') registration.detach()
  callbacks.delete(fn)
}

function invoke(target: object, ev: Event, capturing: boolean) {
  ev.currentTarget = target
  ev.eventPhase = target === ev.target ? 2 : capturing ? 1 : 3
  const callbacks = registry(capturing).get(target)?.get(ev.type)
  if (callbacks) {
    for (const [fn, registration] of [...callbacks]) {
      if (callbacks.get(fn) !== registration) continue
      if (typeof registration === 'boolean' ? registration : registration.once) remove(callbacks, fn)
      try {
        if (typeof fn === 'function') fn.call(target, ev)
        else fn.handleEvent(ev)
      } catch (e) {
        reportError(e)
      }
      if (ev.immediate) return
    }
  }
  if (!capturing) {
    try {
      if (Reflect.get(target, 'on' + ev.type)?.call(target, ev) === false) ev.preventDefault()
    } catch (e) {
      reportError(e)
    }
  }
}

const listeners = {
  addEventListener(name: string, fn: Listener, options?: ListenerOptions) {
    if (fn == null) return
    const target = this ?? window
    const store = registry(options)
    const once = typeof options === 'object' && !!options?.once
    const signal = typeof options === 'object' ? options?.signal : undefined
    const state = signal === undefined ? undefined : signalState(signal)
    if (state?.reason !== undefined) return
    if (!store.has(target)) store.set(target, new Map())
    const types = store.get(target)!
    if (!types.has(name)) types.set(name, new Map())
    const callbacks = types.get(name)!
    if (callbacks.has(fn)) return
    if (!state) {
      callbacks.set(fn, once)
      return
    }
    const cancel = () => callbacks.delete(fn)
    const actions = state.actions ??= new Set()
    actions.add(cancel)
    callbacks.set(fn, { once, detach: () => actions.delete(cancel) })
  },
  removeEventListener(name: string, fn: Listener, options?: ListenerOptions) {
    const callbacks = registry(options).get(this ?? window)?.get(name)
    if (callbacks) remove(callbacks, fn)
  },
  dispatchEvent(ev: Event) {
    const source: object = this ?? window
    const path: EventPath = [{ current: source, target: source }]
    if (source instanceof EventTarget) source[extendPath]?.(path, ev.composed)
    ev[dispatchPath] = path
    ev.cancelBubble = ev.immediate = false
    for (let i = path.length - 1; i >= 0; i--) {
      ev.target = path[i].target
      invoke(path[i].current, ev, true)
      if (ev.cancelBubble) break
    }
    for (const { current, target } of path) {
      if (ev.cancelBubble) break
      if (!ev.bubbles && current !== target) continue
      ev.target = target
      invoke(current, ev, false)
    }
    ev.eventPhase = 0
    ev.currentTarget = null
    ev[dispatchPath] = undefined
    return !ev.defaultPrevented
  },
}
Object.assign(EventTarget.prototype, listeners)
class CustomEvent extends Event {
  declare detail: unknown
  constructor(type: string, options: { detail?: unknown; bubbles?: boolean; cancelable?: boolean } = {}) {
    super(type, options)
    this.detail = options.detail
  }
}
const withEvents = <T extends object>(target: T) => Object.assign(target, listeners)

// Abort algorithms run before the public event. A synthetic event must never cancel work.
type SignalState = {
  reason?: unknown
  actions?: Set<() => void>
  sources?: Set<SignalState>
  dependents?: Set<AbortSignal>
}
const signals = new WeakMap<AbortSignal, SignalState>()
const token = Symbol()
function signalState(signal: AbortSignal): SignalState {
  const state = signals.get(signal)
  if (!state) throw TypeError('Expected an AbortSignal')
  return state
}

class DOMException extends Error {
  constructor(message = '', name = 'Error') {
    super(message)
    this.name = name
  }
  get code() {
    if (this.name === 'NotFoundError') return 8
    if (this.name === 'AbortError') return 20
    if (this.name === 'TimeoutError') return 23
    if (this.name === 'DataCloneError') return 25
    return 0
  }
  get [Symbol.toStringTag]() { return 'DOMException' }
}

function abortReason(reason: unknown) {
  return reason === undefined ? new DOMException('The operation was aborted.', 'AbortError') : reason
}

function cancel(signal: AbortSignal, reason: unknown) {
  const state = signalState(signal)
  if (state.reason !== undefined) return
  state.reason = abortReason(reason)
  // Mark the whole group before any user callback can synchronously abort another source.
  const pending = [signal]
  for (const dependent of state.dependents ?? []) {
    const child = signalState(dependent)
    if (child.reason !== undefined) continue
    child.reason = state.reason
    pending.push(dependent)
  }
  for (const current of pending) {
    const entry = signalState(current)
    entry.sources?.forEach(source => source.dependents?.delete(current))
    entry.sources?.clear()
    entry.actions?.forEach(action => action())
    entry.actions?.clear()
    current.dispatchEvent(new Event('abort'))
  }
}

class AbortSignal extends EventTarget {
  onabort: Listener | null = null
  constructor(key: symbol) {
    super()
    if (key !== token) throw TypeError('Illegal constructor')
    signals.set(this, {})
  }
  get aborted() { return signalState(this).reason !== undefined }
  get reason() { return signalState(this).reason }
  get [Symbol.toStringTag]() { return 'AbortSignal' }
  throwIfAborted() {
    const { reason } = signalState(this)
    if (reason !== undefined) throw reason
  }
  static abort(reason?: unknown) {
    const signal = new AbortSignal(token)
    signalState(signal).reason = abortReason(reason)
    return signal
  }
  static timeout(ms: number) {
    const delay = Math.trunc(+ms)
    if (!Number.isSafeInteger(delay) || delay < 0) throw TypeError('Invalid timeout')
    const signal = new AbortSignal(token)
    setTimeout(() => cancel(signal, new DOMException('The operation timed out.', 'TimeoutError')), delay)
    return signal
  }
  static any(inputs: Iterable<AbortSignal>) {
    const states = [...inputs].map(signalState)
    const aborted = states.find(state => state.reason !== undefined)
    if (aborted) return AbortSignal.abort(aborted.reason)
    const signal = new AbortSignal(token)
    const sources = new Set<SignalState>()
    // Flatten composed signals to avoid recursion and duplicate abort events.
    for (const state of states) {
      if (state.sources) state.sources.forEach(source => sources.add(source))
      else sources.add(state)
    }
    signalState(signal).sources = sources
    for (const source of sources) (source.dependents ??= new Set()).add(signal)
    return signal
  }
}

class AbortController {
  #signal = new AbortSignal(token)
  get signal() { return this.#signal }
  get [Symbol.toStringTag]() { return 'AbortController' }
  abort(reason?: unknown) { cancel(this.#signal, reason) }
}

Object.assign(globalThis, { AbortController, AbortSignal, DOMException })

export { DOMException, listeners, type Listener, Event, CustomEvent, KeyboardEvent, EventTarget, withEvents, AbortSignal, signalState }

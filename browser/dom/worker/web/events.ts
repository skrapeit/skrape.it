// Only DOM nodes extend the event path. Other targets dispatch to their own listeners.
export const extendPath = Symbol()
export type EventPath = { current: object; target: object }[]

class EventTarget {}
interface EventTarget {
  [extendPath]?(path: EventPath, composed: boolean): void
  dispatchEvent(event: Event): boolean
}
type Listener = ((event: Event) => void) | { handleEvent(event: Event): void }
type ListenerOptions = boolean | { once?: boolean; capture?: boolean }
type EventOptions = { bubbles?: boolean; cancelable?: boolean; composed?: boolean }
const events = new WeakMap<object, Map<string, Map<Listener, boolean>>>()
const capture = new WeakMap<object, Map<string, Map<Listener, boolean>>>()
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
function invoke(target: object, ev: Event, capturing: boolean) {
  ev.currentTarget = target
  ev.eventPhase = target === ev.target ? 2 : capturing ? 1 : 3
  const callbacks = registry(capturing).get(target)?.get(ev.type)
  if (callbacks) {
    for (const [fn, once] of [...callbacks]) {
      if (!callbacks.has(fn)) continue
      if (once) callbacks.delete(fn)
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
    if (!store.has(target)) store.set(target, new Map())
    const types = store.get(target)!
    if (!types.has(name)) types.set(name, new Map())
    const callbacks = types.get(name)!
    if (!callbacks.has(fn)) callbacks.set(fn, typeof options === 'object' && !!options?.once)
  },
  removeEventListener(name: string, fn: Listener, options?: ListenerOptions) {
    registry(options).get(this ?? window)?.get(name)?.delete(fn)
  },
  dispatchEvent(ev: Event) {
    const source: object = this ?? window
    const path: EventPath = [{ current: source, target: source }]
    if (source instanceof EventTarget) source[extendPath]?.(path, ev.composed)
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

export { listeners, type Listener, Event, CustomEvent, KeyboardEvent, EventTarget, withEvents }

import { call, report } from './bridge'
import { Element, document, upgradeDocument } from './dom'
import { listeners, type Listener, Event, KeyboardEvent, CustomEvent, EventTarget, withEvents } from './events'
import { URL, URLSearchParams, location, installHistory } from './url'

withEvents(window)
installHistory()
const storageKey = Symbol()
class Storage {
  readonly #items = new Map<string, string>()
  constructor(key: symbol) {
    if (key !== storageKey) throw TypeError('Illegal constructor')
  }
  getItem(key: string) {
    return this.#items.get(String(key)) ?? null
  }
  setItem(key: string, value: string) {
    this.#items.set(String(key), String(value))
  }
  removeItem(key: string) {
    this.#items.delete(String(key))
  }
  clear() {
    this.#items.clear()
  }
  get length() {
    return this.#items.size
  }
  key(index: number) {
    let remaining = index >>> 0
    if (remaining < this.length) for (const name of this.#items.keys()) if (remaining-- === 0) return name
    return null
  }
}
const console = Object.fromEntries(['log', 'info', 'debug', 'warn', 'error', 'trace'].map((k) => [k, () => {}]))
Object.assign(window, {
  Event,
  KeyboardEvent,
  onhashchange: null,
  crypto: { randomUUID: () => call('randomUUID') },
  URL,
  location,
  console,
  name: '',
  Storage,
  localStorage: new Storage(storageKey),
  sessionStorage: new Storage(storageKey),
  navigator: {
    userAgent: 'Mozilla/5.0',
    language: 'en-US',
    languages: ['en-US', 'en'],
    platform: 'MacIntel',
    cookieEnabled: true,
  },
  matchMedia: (media: string) => ({
    media,
    matches: String(media)
      .split(',')
      .some((query) => {
        const rules = query
          .trim()
          .toLowerCase()
          .replace(/^only +/, '')
          .split(/ +and +/)
        return rules.every((rule) => {
          const size = /^\((min|max)-(width|height):\s*(\d+(?:\.\d+)?)(px|em|rem)\)$/.exec(rule)
          if (size) {
            const actual = size[2] === 'width' ? innerWidth : innerHeight
            const limit = Number(size[3]) * (size[4] === 'px' ? 1 : 16)
            return size[1] === 'min' ? actual >= limit : actual <= limit
          }
          return [
            'all',
            'screen',
            '(pointer: fine)',
            '(prefers-color-scheme)',
            '(prefers-color-scheme: light)',
            '(display-mode: browser)',
          ].includes(rule)
        })
      }),
    ...listeners,
    addListener(fn: Listener) {
      this.addEventListener('change', fn)
    },
    removeListener(fn: Listener) {
      this.removeEventListener('change', fn)
    },
  }),
  endOfPage() {
    upgradeDocument()
    document.readyState = 'interactive'
    document.dispatchEvent(new Event('readystatechange'))
    document.dispatchEvent(new Event('DOMContentLoaded', { bubbles: true }))
    document.readyState = 'complete'
    document.dispatchEvent(new Event('readystatechange'))
    window.dispatchEvent(new Event('load'))
  },
})
Object.assign(document, {
  styleSheets: [],
  readyState: 'loading',
  location,
  referrer: '',
  defaultView: window,
})

globalThis.reportError = report
Object.assign(globalThis, {
  CustomEvent,
  URLSearchParams,
  frames: window,
  top: window,
  parent: window,
  origin: location.origin,
  alert: (message: unknown) => call('blocked', 'dialog'),
  confirm: (message: unknown) => {
    call('blocked', 'dialog')
    return false
  },
  prompt: (message: unknown) => {
    call('blocked', 'dialog')
    return null
  },
  innerWidth: 1280,
  innerHeight: 720,
  devicePixelRatio: 1,
  scrollX: 0,
  scrollY: 0,
  pageYOffset: 0,
  pageXOffset: 0,
  Image: function Image(w: number, h: number) {
    const img = document.createElement('img') as Element & { width: number; height: number }
    if (w) img.width = w
    if (h) img.height = h
    return img
  },
  screen: { width: 1280, height: 720 },
  HTMLElement: Element,
})
window.scroll = window.scrollTo = function (x: number | { left?: number; top?: number }, y?: number) {
  if (typeof x === 'object') {
    y = x?.top ?? scrollY
    x = x?.left ?? scrollX
  }
  const left = Math.max(0, Number(x) || 0),
    top = Math.max(0, Number(y) || 0)
  if (left === scrollX && top === scrollY) return
  window.pageYOffset = window.scrollY = top
  window.pageXOffset = window.scrollX = left
  requestAnimationFrame(() => document.dispatchEvent(new Event('scroll', { bubbles: true })))
}
window.scrollBy = (x, y) => scrollTo(scrollX + Number(x), scrollY + Number(y))
navigator.vendor = ''
navigator.appVersion = navigator.userAgent
for (const target of [window, document]) {
  Object.defineProperty(target, 'location', {
    get: () => location,
    set: (value: string) => location.assign(value),
  })
}
// Workers are unsupported. Report the load failure asynchronously.
interface Worker extends EventTarget {}
class Worker {
  #timer
  #stopped = false
  #pending: unknown[] = []
  constructor(url: string) {
    withEvents(this)
    const address = new URL(url, location.href)
    if (address.origin !== origin) throw TypeError('Cross-origin worker')
    call('blocked', address.href)
    this.#timer = setTimeout(() => {
      this.#stopped = true
      this.#pending.length = 0
      const failure = new Event('error')
      failure.message = 'Worker resource unavailable offline'
      this.dispatchEvent(failure)
    }, 0)
  }
  postMessage(value: unknown) {
    if (this.#stopped) return
    if (this.#pending.length >= 64) throw RangeError('Worker pending message budget exceeded')
    this.#pending.push(value)
  }
  terminate() {
    this.#pending.length = 0
    this.#stopped = true
    clearTimeout(this.#timer)
  }
}
window.Worker = Worker
// The stylesheet-free host has no @font-face resources.
const fonts = withEvents(new Set())
Object.assign(fonts, {
  status: 'loaded',
  ready: Promise.resolve(fonts),
  async load() {
    return []
  },
  check() {
    return true
  },
})
document.fonts = fonts
const old = window.endOfPage
window.endOfPage = () => {
  try {
    old()
  } catch (e) {
    report(e)
  }
}

;(() => {
  // Embedded builds without Intl only support numeric dates. Cover the explicit
  // en-US Gregorian date subset here and delegate all other calls unchanged.
  if (typeof Intl !== 'undefined' && typeof Intl.DateTimeFormat === 'function') return
  const original = Date.prototype.toLocaleDateString
  const months = 'January February March April May June July August September October November December'.split(' ')
  Object.defineProperty(Date.prototype, 'toLocaleDateString', {
    configurable: true,
    writable: true,
    value: function toLocaleDateString(this: Date, locales?: string | string[], options?: Intl.DateTimeFormatOptions) {
      if (
        locales !== 'en-US' ||
        !options ||
        options.year !== 'numeric' ||
        !['numeric', '2-digit'].includes(options.day ?? '') ||
        !['long', 'short'].includes(options.month ?? '') ||
        Object.keys(options).some((k) => !['year', 'month', 'day'].includes(k)) ||
        !Number.isFinite(this.getTime()) ||
        this.getFullYear() < 1
      ) {
        return original.call(this, locales, options)
      }
      const month = months[this.getMonth()]
      const day = String(this.getDate()).padStart(options.day === '2-digit' ? 2 : 1, '0')
      return (options.month === 'long' ? month : month.slice(0, 3)) + ' ' + day + ', ' + this.getFullYear()
    },
  })
})()

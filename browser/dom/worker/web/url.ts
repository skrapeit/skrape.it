import { call } from './bridge'
import { Event } from './events'

class URL {
  declare protocol: string
  declare host: string
  declare hostname: string
  declare port: string
  declare origin: string
  declare pathname: string
  declare _authority: string
  declare _hash: string
  declare _search: string
  constructor(value: string, base?: string) {
    const input = String(value)
    const href = /^[a-z][\w+.-]*:/i.test(input) && !/^https?:/i.test(input)
      ? input
      : call('resolve', input, base || '')
    const m = /^([a-z][\w+.-]*:)(?:\/\/([^/?#]*))?([^?#]*)(\?[^#]*)?(#.*)?$/i.exec(href)
    if (!m) throw TypeError('unsupported URL')
    this.protocol = m[1].toLowerCase()
    const network = this.protocol === 'https:' || this.protocol === 'http:'
    if (network && !m[2]) throw TypeError('missing host')
    this.host = m[2] || ''
    const split = this.host.lastIndexOf(':')
    const port = split > this.host.lastIndexOf(']')
    this.hostname = port ? this.host.slice(0, split) : this.host
    this.port = port ? this.host.slice(split + 1) : ''
    this._authority = m[2] === undefined ? '' : '//' + this.host
    this.origin = network ? this.protocol + this._authority : 'null'
    if (this.protocol === 'blob:' && /^https?:\/\//i.test(m[3])) this.origin = new URL(m[3]).origin
    this.pathname = m[3] || (network ? '/' : '')
    this._search = m[4] || ''
    this._hash = m[5] || ''
  }
  get href() {
    return this.protocol + this._authority + this.pathname + this.search + this.hash
  }
  get search() {
    return this._search
  }
  set search(v) {
    this._search = v && !String(v).startsWith('?') ? '?' + v : String(v)
  }
  get hash() {
    return this._hash
  }
  set hash(v) {
    this._hash = v && !String(v).startsWith('#') ? '#' + v : String(v)
  }
  toString() {
    return this.href
  }
}
export const maxPairs = 4096

class URLSearchParams {
  declare owner: URL | null
  declare entriesList: [string, string][]
  constructor(str: string | Iterable<[string, string]> = '', owner: URL | null = null) {
    this.owner = owner
    if (str && typeof str === 'object' && Symbol.iterator in str) {
      this.entriesList = []
      for (const pair of str) {
        if (!Array.isArray(pair) || pair.length !== 2) throw TypeError('Expected key-value pairs')
        if (this.entriesList.length >= maxPairs) throw RangeError('Entry limit')
        this.entriesList.push([String(pair[0]), String(pair[1])])
      }
      return
    }
    this.entriesList = String(str)
      .replace(/^\?/, '')
      .split('&')
      .filter(Boolean)
      .map((pair) => {
        const [k, ...rest] = pair.split('=')
        return [decodeURIComponent(k.replace(/\+/g, ' ')), decodeURIComponent(rest.join('=').replace(/\+/g, ' '))]
      })
  }
  sync() {
    if (this.owner) {
      const params = this.toString()
      this.owner.search = params ? '?' + params : ''
    }
  }
  delete(k: string) {
    this.entriesList = this.entriesList.filter((p) => p[0] !== k)
    this.sync()
  }
  append(k: string, v: string) {
    this.entriesList.push([String(k), String(v)])
    this.sync()
  }
  set(k: string, v: string) {
    const key = String(k), value = String(v)
    const first = this.entriesList.findIndex(pair => pair[0] === key)
    if (first < 0) return this.append(key, value)
    this.entriesList[first][1] = value
    this.entriesList = this.entriesList.filter(([name], i) => i === first || name !== key)
    this.sync()
  }
  toString() {
    return this.entriesList
      .map((p) => p.map((t) => encodeURIComponent(t).replace(/%20/g, '+')).join('='))
      .join('&')
  }
  get size() {
    return this.entriesList.length
  }
  getAll(k: string) {
    const key = String(k)
    return this.entriesList.filter(pair => pair[0] === key).map(pair => pair[1])
  }
  get(k: string) {
    return this.entriesList.find((p) => p[0] === k)?.[1] ?? null
  }
  has(k: string) {
    return this.entriesList.some((p) => p[0] === k)
  }
  forEach(fn: (value: string, key: string, params: URLSearchParams) => void) {
    for (let i = 0; i < this.size; i++) {
      const [k, v] = this.entriesList[i]
      fn(v, k, this)
    }
  }
  *keys() {
    for (let i = 0; i < this.size; i++) yield this.entriesList[i][0]
  }
  *values() {
    for (let i = 0; i < this.size; i++) yield this.entriesList[i][1]
  }
  *entries(): IterableIterator<[string, string]> {
    for (let i = 0; i < this.size; i++) yield [...this.entriesList[i]]
  }
  [Symbol.iterator]() {
    return this.entries()
  }
}
Object.defineProperty(URL.prototype, 'searchParams', {
  get() {
    return new URLSearchParams(this.search, this)
  },
})
class Location extends URL {
  override get href() { return super.href }
  override set href(value: string) { this.assign(value) }
  override get search() { return super.search }
  override set search(value: string) {
    const next = new URL(this.href)
    next.search = String(value)
    this.assign(next.href)
  }
  override get hash() { return super.hash }
  override set hash(value: string) {
    const next = new URL(this.href)
    next.hash = String(value)
    if (next.hash === this.hash) return
    const previous = this.href
    updateHistory(next, null, false)
    hashChange(previous, next.href)
  }
  assign(value: string) { navigate(String(value), false) }
  replace(value: string) { navigate(String(value), true) }
  reload() { call('navigate', this.href) }
}
const location = new Location(call('url'))
const historyEntries: { url: string; state: unknown }[] = [{ url: location.href, state: null }]
let historyIndex = 0

function updateHistory(next: URL, state: unknown, replace: boolean) {
  if (next.origin !== location.origin) throw TypeError('Cross-origin history URL')
  if (!replace) {
    if (historyIndex >= 255) throw RangeError('History limit')
    historyEntries.length = ++historyIndex
  }
  historyEntries[historyIndex] = { url: next.href, state }
  Object.assign(location, next)
}

function hashChange(oldURL: string, newURL: string) {
  if (oldURL.split('#', 2)[1] === newURL.split('#', 2)[1]) return
  setTimeout(() => window.dispatchEvent(Object.assign(new Event('hashchange'), { oldURL, newURL })), 0)
}

function navigate(value: string, replace: boolean) {
  const next = new URL(value, location.href)
  if (next.origin === 'null') throw TypeError('unsupported navigation')
  const previous = location.href
  if (!next.hash || next.href.split('#', 1)[0] !== previous.split('#', 1)[0]) {
    call('navigate', next.href)
  } else if (next.href !== previous) {
    updateHistory(next, null, replace)
    hashChange(previous, next.href)
  }
}

export { URL, URLSearchParams, location }
export function installHistory() {
  window.history = {
    get state() { return historyEntries[historyIndex].state },
    get length() { return historyEntries.length },
    replaceState(state, title, url) {
      updateHistory(new URL(url ?? location.href, location.href), state, true)
    },
    pushState(state, title, url) {
      updateHistory(new URL(url ?? location.href, location.href), state, false)
    },
    back() { this.go(-1) },
    forward() { this.go(1) },
    go(delta = 0) {
      if (delta === 0) return location.reload()
      setTimeout(() => {
        const index = historyIndex + Math.trunc(delta)
        const entry = historyEntries[index]
        if (!entry) return
        const previous = location.href
        historyIndex = index
        Object.assign(location, new URL(entry.url))
        window.dispatchEvent(Object.assign(new Event('popstate'), { state: entry.state }))
        hashChange(previous, entry.url)
      }, 0)
    },
  }
}

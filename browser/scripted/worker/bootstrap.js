;(() => {
  Object.defineProperty(globalThis, Symbol.toStringTag, { value: 'Window', configurable: true })
  const cache = []
  const tags = [],
    attributes = [],
    roots = new WeakMap(),
    count = Symbol()
  // The parser can add attributes while parsing. Cache reads only after parsing.
  function readAttribute(el, key) {
    const name = String(key)
    let values = attributes[el._i]
    if (values && Object.hasOwn(values, name)) return values[name]
    const raw = call('attribute', el._i, name)
    const value = raw ? raw.slice(1) : null
    if (get(0).readyState !== 'loading') {
      if (!values) attributes[el._i] = values = { __proto__: null, [count]: 0 }
      if (values[count] < 64 && name.length <= 128) {
        values[name] = value
        values[count]++
      }
    }
    return value
  }
  function invalidateRoots() {
    roots.delete(get(0))
  }
  const changesTree = new Set([
    'after',
    'adjacent',
    'insert',
    'remove',
    'append',
    'setHTML',
    'setText',
    'removeFirst',
  ])
  function call(op, id = 0, a = '', b = '') {
    if (changesTree.has(op)) invalidateRoots()
    return bridge(op, id, String(a), String(b))
  }
  function scoped(css) {
    // No pointing device or hovered element in an offscreen document.
    if (String(css).trim() === ':hover') return null
    return String(css).replace(/(^|,)\s*:scope(?:\s+|(?=>))/g, '$1')
  }
  function get(handle) {
    const type = String(handle)[0]
    const leaf = type === 'c' || type === 't' || type === 'd'
    const i = leaf ? Number(handle.slice(1)) : Number(handle)
    if (i < 0) return null
    if (!cache[i]) {
      if (!leaf) cache[i] = new Element(i)
      else {
        const proto = type === 'c' ? Comment.prototype : type === 't' ? Text.prototype : Node.prototype
        const item = Object.create(proto)
        item._i = i
        if (type === 'd') Object.assign(item, { nodeType: 10, nodeName: 'html' })
        cache[i] = item
      }
    }
    return cache[i]
  }

  class Node {
    get parentNode() {
      return get(call('parent', this._i))
    }
    get parentElement() {
      const parent = this.parentNode
      return parent === document ? null : parent
    }
    get ownerDocument() {
      return this === document ? null : document
    }
    get previousSibling() {
      return get(call('previous', this._i))
    }
    get nextSibling() {
      return get(call('next', this._i))
    }
    get firstChild() {
      return get(call('firstNode', this._i))
    }
    get lastChild() {
      return get(call('lastNode', this._i))
    }
    get childNodes() {
      const s = call('childNodes', this._i)
      return s ? s.split(',').map(get) : []
    }
    get nextElementSibling() {
      let n = this.nextSibling
      while (n && n.nodeType !== 1) n = n.nextSibling
      return n
    }
    get previousElementSibling() {
      let n = this.previousSibling
      while (n && n.nodeType !== 1) n = n.previousSibling
      return n
    }
    get isConnected() {
      for (let el = this; el; el = el.parentNode || el.host) if (el === document) return true
      return false
    }
    get nodeValue() {
      return null
    }
    remove() {
      call('remove', this._i)
    }
    after(...nodes) {
      if (!this.parentNode) return
      for (const node of nodes.reverse()) call('after', this._i, (node instanceof Node ? node : new Text(node))._i)
    }
  }
  class CharacterData extends Node {
    get data() {
      return call('data', this._i)
    }
    set data(v) {
      call('setData', this._i, v ?? '')
    }
    get nodeValue() {
      return this.data
    }
    set nodeValue(v) {
      this.data = v
    }
    get textContent() {
      return this.data
    }
    set textContent(v) {
      this.data = v
    }
    get length() {
      return this.data.length
    }
    appendData(v) {
      this.data += v
    }
    cloneNode() {
      return new this.constructor(this.data)
    }
  }
  class Text extends CharacterData {
    constructor(value = '') {
      super()
      this._i = +call('newText', 0, value)
      cache[this._i] = this
    }
    get nodeType() {
      return 3
    }
    get nodeName() {
      return '#text'
    }
  }
  class Comment extends CharacterData {
    constructor(value = '') {
      super()
      this._i = +call('newComment', 0, value)
      cache[this._i] = this
    }
    get nodeType() {
      return 8
    }
    get nodeName() {
      return '#comment'
    }
  }
  class Element extends Node {
    constructor(i) {
      super()
      this._i = i
    }
    get nodeType() {
      return this instanceof Document ? 9 : this._fragment ? 11 : 1
    }
    get nodeName() {
      return this instanceof Document ? '#document' : this.tagName
    }
    get firstElementChild() {
      return get(call('root', this._i))
    }
    get lastElementChild() {
      return get(call('last', this._i))
    }
    get childElementCount() {
      return this.children.length
    }
    get children() {
      const s = call('children', this._i)
      return s ? s.split(',').map(get) : []
    }
    get attributes() {
      const s = call('attrs', this._i)
      const a = s ? s.split(' ').map((name) => ({ name, value: this.getAttribute(name), specified: true })) : []
      for (const attr of a) if (!(attr.name in a)) a[attr.name] = attr
      return a
    }
    get src() {
      return this.getAttribute('src') || ''
    }
    set src(v) {
      this.setAttribute('src', v)
    }
    cloneNode(deep = false) {
      const copy = this._fragment ? document.createDocumentFragment() : document.createElement(this.tagName)
      for (const { name, value } of this.attributes) copy.setAttribute(name, value)
      if (deep) copy.innerHTML = this.innerHTML
      return copy
    }
    contains(el) {
      for (let p = el; p; p = p.parentNode) if (p === this) return true
      return false
    }
    removeChild(el) {
      if (el.parentNode !== this) throw Error('not a child')
      el.remove()
      return el
    }
    insertBefore(el, ref) {
      if (!ref) return this.appendChild(el)
      if (el._fragment) {
        for (const c of el.childNodes) this.insertBefore(c, ref)
      } else call('insert', this._i, el._i, ref._i)
      return el
    }
    get id() {
      return this.getAttribute('id') || ''
    }
    set id(v) {
      this.setAttribute('id', v)
    }
    get tagName() {
      return (tags[this._i] ??= call('tag', this._i))
    }
    get className() {
      return this.getAttribute('class') || ''
    }
    set className(v) {
      this.setAttribute('class', v)
    }
    get content() {
      if (this.tagName !== 'TEMPLATE') return this.getAttribute('content') || ''
      const fragment = get(call('template', this._i))
      fragment._fragment = true
      return fragment
    }
    set content(v) {
      if (this.tagName !== 'TEMPLATE') this.setAttribute('content', v)
    }
    get innerHTML() {
      return call('html', this._i)
    }
    set innerHTML(v) {
      call('setHTML', this._i, v)
    }
    insertAdjacentHTML(position, html) {
      call('adjacent', this._i, String(position).toLowerCase(), String(html))
    }
    get textContent() {
      return call('text', this._i)
    }
    set textContent(v) {
      call('setText', this._i, v ?? '')
    }
    get innerText() {
      return this.textContent
    }
    set innerText(v) {
      this.textContent = v
    }
    getAttribute(k) {
      return readAttribute(this, k)
    }
    setAttribute(k, v) {
      call('set', this._i, k, v)
      attributes[this._i] = undefined
    }
    hasAttribute(k) {
      return readAttribute(this, k) !== null
    }
    removeAttribute(k) {
      call('delete', this._i, k)
      attributes[this._i] = undefined
    }
    querySelector(css) {
      const query = scoped(css)
      return query === null ? null : get(call('first', this._i, query))
    }
    querySelectorAll(css) {
      const query = scoped(css)
      if (query === null) return []
      const s = call('all', this._i, query)
      return s ? s.split(',').map(get) : []
    }
    getElementsByTagName(tag) {
      return this.querySelectorAll(tag)
    }
    getElementsByClassName(cls) {
      return this.querySelectorAll('.' + cls.trim().split(/\s+/).join('.'))
    }
    matches(css) {
      const query = scoped(css)
      return query !== null && call('matches', this._i, query) === '1'
    }
    closest(css) {
      const query = scoped(css)
      return query === null ? null : get(call('closest', this._i, query))
    }
    appendChild(el) {
      if (el._fragment) {
        for (const c of el.childNodes) this.appendChild(c)
      } else call('append', this._i, el._i)
      return el
    }
  }
  class Document extends Element {
    createDocumentFragment() {
      const f = this.createElement('div')
      f._fragment = true
      return f
    }
    get documentElement() {
      if (this !== get(0) || this.readyState === 'loading') return get(call('root', this._i))
      if (!roots.has(this)) roots.set(this, get(call('root', this._i)))
      return roots.get(this)
    }
    get currentScript() {
      return get(call('current'))
    }
    get head() {
      return this.querySelector('head')
    }
    get body() {
      return this.querySelector('body')
    }
    getElementById(id) {
      return get(call('id', this._i, id))
    }
    createElement(tag) {
      return get(call('create', 0, tag))
    }
    write(...str) {
      call('write', 0, str.join(''))
    }
    writeln(...str) {
      this.write(...str, '\n')
    }
  }
  cache[0] = new Document(0)
  globalThis.DOMParser = class DOMParser {
    parseFromString(value, type) {
      if (!['text/html', 'text/xml', 'application/xml', 'application/xhtml+xml', 'image/svg+xml'].includes(type))
        throw TypeError(type)
      const id = +call('parseDoc', 0, value, type),
        d = new Document(id)
      cache[id] = d
      return d
    }
  }
  get(0).implementation = {
    createHTMLDocument(title) {
      const id = +call('newDoc'),
        d = new Document(id)
      cache[id] = d
      if (title !== undefined) d.head.appendChild(d.createElement('title')).textContent = title
      return d
    },
  }
  Object.assign(globalThis, {
    window: globalThis,
    self: globalThis,
    document: get(0),
    Document,
    Element,
    Node,
    CharacterData,
    Text,
    Comment,
  })
})()
;(() => {
  const call = (op, a = '', b = '') => bridge(op, 0, String(a), String(b))
  const events = new WeakMap()
  class Event {
    constructor(type, options = {}) {
      this.type = type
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
      this.defaultPrevented = true
    }
  }
  const listeners = {
    addEventListener(name, fn, options) {
      if (fn == null) return
      if (!events.has(this)) events.set(this, new Map())
      const types = events.get(this)
      if (!types.has(name)) types.set(name, new Map())
      const callbacks = types.get(name)
      if (!callbacks.has(fn)) callbacks.set(fn, !!options?.once)
    },
    removeEventListener(name, fn) {
      events.get(this)?.get(name)?.delete(fn)
    },
    dispatchEvent(ev) {
      ev.target = this
      const path = [this]
      if (ev.bubbles && this instanceof Node) {
        for (let p = this.parentNode; p; p = p.parentNode) path.push(p)
        if (path[path.length - 1] === document) path.push(window)
      }
      for (const target of path) {
        ev.currentTarget = target
        const callbacks = events.get(target)?.get(ev.type)
        for (const [fn, once] of [...(callbacks ?? [])]) {
          if (!callbacks.has(fn)) continue
          if (once) callbacks.delete(fn)
          try {
            if (typeof fn === 'function') fn.call(target, ev)
            else fn?.handleEvent(ev)
          } catch (e) {
            reportError(e)
          }
          if (ev.immediate) break
        }
        if (!ev.immediate) {
          try {
            target['on' + ev.type]?.call(target, ev)
          } catch (e) {
            reportError(e)
          }
        }
        if (ev.cancelBubble) break
      }
      ev.currentTarget = null
      return !ev.defaultPrevented
    },
  }
  Object.assign(Node.prototype, listeners)
  Object.assign(window, listeners)
  const storage = () => {
    const m = new Map()
    return {
      getItem: (k) => m.get(String(k)) ?? null,
      setItem(k, v) {
        m.set(String(k), String(v))
      },
      removeItem(k) {
        m.delete(String(k))
      },
      clear() {
        m.clear()
      },
      get length() {
        return m.size
      },
      key(i) {
        return [...m.keys()][i] ?? null
      },
    }
  }
  class URL {
    constructor(value, base) {
      const href = call('resolve', value, base || '')
      const m = /^(https?:)\/\/([^/?#]+)([^?#]*)(\?[^#]*)?(#.*)?$/i.exec(href)
      if (!m) throw TypeError('unsupported URL')
      this.protocol = m[1]
      this.host = m[2]
      this.hostname = m[2].split(':')[0]
      this.port = m[2].split(':')[1] || ''
      this.origin = m[1] + '//' + m[2]
      this.pathname = m[3] || '/'
      this.search = m[4] || ''
      this.hash = m[5] || ''
    }
    get href() {
      return this.origin + this.pathname + this.search + this.hash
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
  Object.defineProperties(Element.prototype, {
    classList: {
      get() {
        const classes = () => new Set(this.className.split(/\s+/).filter(Boolean))
        const save = (s) => {
          if (s.size || this.hasAttribute('class')) this.className = [...s].join(' ')
        }
        const api = {
          contains: (c) => classes().has(c),
          add: (...cs) => save(new Set([...classes(), ...cs])),
          remove: (...cs) => save(new Set([...classes()].filter((c) => !cs.includes(c)))),
          toggle: (c, on = !classes().has(c)) => {
            on ? api.add(c) : api.remove(c)
            return on
          },
          replace: (a, b) => {
            if (!api.contains(a)) return false
            save(new Set([...classes()].map((c) => (c === a ? b : c))))
            return true
          },
          [Symbol.iterator]: () => classes()[Symbol.iterator](),
        }
        return api
      },
    },
    dataset: {
      get() {
        const attr = (k) => 'data-' + k.replace(/[A-Z]/g, (c) => '-' + c.toLowerCase())
        return new Proxy(
          {},
          {
            get: (_, k) => this.getAttribute(attr(k)) ?? undefined,
            set: (_, k, v) => {
              this.setAttribute(attr(k), v)
              return true
            },
          },
        )
      },
    },
    style: {
      get() {
        const css = (k) => k.replace(/[A-Z]/g, (c) => '-' + c.toLowerCase())
        const styles = () =>
          new Map(
            (this.getAttribute('style') || '')
              .split(';')
              .filter((p) => p.includes(':'))
              .map((p) => [p.slice(0, p.indexOf(':')).trim(), p.slice(p.indexOf(':') + 1).trim()]),
          )
        const setProperty = (k, v) => {
          if (
            /^(?:min-|max-)?(?:width|height)$/.test(k) &&
            /^-\d*(?:\.\d+)?(?:px|%|em|rem)$/.test(v) &&
            parseFloat(v) < 0
          )
            return
          const s = k === 'css-text' ? new Map() : styles()
          if (k === 'css-text') {
            for (const part of String(v).split(';')) {
              const i = part.indexOf(':')
              if (i > 0 && part.slice(i + 1).trim())
                s.set(part.slice(0, i).trim().toLowerCase(), part.slice(i + 1).trim())
            }
          } else if (v) s.set(k, v)
          else if (!s.delete(k)) return
          this.setAttribute('style', [...s].map(([k, v]) => k + ': ' + v + ';').join(' '))
        }
        return new Proxy(
          {
            setProperty,
            removeProperty: (k) => setProperty(k, ''),
            getPropertyValue: (k) => styles().get(k) || '',
          },
          {
            get: (obj, k) =>
              k === 'cssText' ? this.getAttribute('style') || '' : (obj[k] ?? styles().get(css(k)) ?? ''),
            set: (_, k, v) => {
              setProperty(css(k), v)
              return true
            },
          },
        )
      },
    },
  })
  const location = new URL(call('url'))
  const console = Object.fromEntries(['log', 'info', 'debug', 'warn', 'error', 'trace'].map((k) => [k, () => {}]))
  Object.assign(window, {
    Event,
    URL,
    location,
    console,
    localStorage: storage(),
    sessionStorage: storage(),
    navigator: {
      userAgent: 'Mozilla/5.0',
      language: 'en-US',
      languages: ['en-US', 'en'],
      platform: 'MacIntel',
      cookieEnabled: true,
    },
    matchMedia: (media) => ({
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
      addListener(fn) {
        this.addEventListener('change', fn)
      },
      removeListener(fn) {
        this.removeEventListener('change', fn)
      },
    }),
    endOfPage() {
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
    URL: location.href,
    referrer: '',
    defaultView: window,
  })
})()
;(() => {
  const call = (op, a = '', b = '') => bridge(op, 0, String(a), String(b))
  const report = (e) => call('error', (String(e) + ' ' + (e?.stack || '')).slice(0, 1000))
  globalThis.reportError = report
  const events = ['addEventListener', 'removeEventListener', 'dispatchEvent']
  const withEvents = (o) => {
    for (const key of events) o[key] = window[key]
    return o
  }
  const jobs = new Map()
  let now = 0,
    id = 0
  function schedule(fn, ms, args, period = 0) {
    if (jobs.size >= 512) throw RangeError('timer budget exceeded')
    const delay = Math.max(0, +ms || 0)
    jobs.set(++id, { fn, at: now + delay, args, period })
    return id
  }
  function drainTasks(until) {
    for (let i = 0; i < 256; i++) {
      let nearest = null,
        index
      for (const [k, v] of jobs)
        if (v.at <= until && (!nearest || v.at < nearest.at)) {
          index = k
          nearest = v
        }
      if (!nearest) {
        now = until
        return
      }
      now = nearest.at
      if (nearest.period) nearest.at += nearest.period
      else jobs.delete(index)
      try {
        if (typeof nearest.fn === 'function') nearest.fn.apply(globalThis, nearest.args)
        else (0, eval)(String(nearest.fn))
      } catch (e) {
        report(e)
      }
    }
    throw RangeError('timer execution budget exceeded')
  }
  class Response {
    constructor(url, raw) {
      this.url = url
      this.status = Number(raw.slice(0, 3))
      this.ok = this.status >= 200 && this.status < 300
      this.content = raw.slice(3)
    }
    async text() {
      return this.content
    }
    async json() {
      return JSON.parse(this.content)
    }
    clone() {
      return new Response(this.url, this.status + this.content)
    }
  }
  function request(url, method) {
    if (method.toUpperCase() !== 'GET') throw TypeError('Only GET is supported')
    const u = new URL(String(url), location.href).href
    const raw = call('net', u)
    if (!raw) throw TypeError('Resource unavailable')
    return new Response(u, raw)
  }
  class XMLHttpRequest {
    constructor() {
      withEvents(this)
      this.status = 0
      this.readyState = 0
      this.responseType = ''
      this.responseText = ''
    }
    advance(s) {
      this.readyState = s
      this.dispatchEvent(new Event('readystatechange'))
    }
    open(method, url, async = true) {
      this.method = method
      this.url = url
      this.async = async
      this.advance(1)
    }
    setRequestHeader(k, v) {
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
        this.responseText = result.content
        this.response = this.responseType === 'json' ? JSON.parse(result.content) : result.content
        this.advance(3)
        this.advance(4)
        this.dispatchEvent(new Event('load'))
        this.dispatchEvent(new Event('loadend'))
      }
      if (this.async) this.job = setTimeout(run, 0)
      else run()
    }
  }
  class URLSearchParams {
    constructor(str = '', owner = null) {
      this.owner = owner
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
    delete(k) {
      this.entriesList = this.entriesList.filter((p) => p[0] !== k)
      this.sync()
    }
    append(k, v) {
      this.entriesList.push([String(k), String(v)])
      this.sync()
    }
    set(k, v) {
      this.delete(k)
      this.append(k, v)
    }
    toString() {
      return this.entriesList
        .map((p) => p.map((t) => encodeURIComponent(t).replace(/%20/g, '+')).join('='))
        .join('&')
    }
    get(k) {
      return this.entriesList.find((p) => p[0] === k)?.[1] ?? null
    }
    has(k) {
      return this.entriesList.some((p) => p[0] === k)
    }
    forEach(fn) {
      for (const [k, v] of this.entriesList) fn(v, k, this)
    }
    [Symbol.iterator]() {
      return this.entriesList[Symbol.iterator]()
    }
  }
  class CustomEvent extends Event {
    constructor(type, options = {}) {
      super(type)
      this.detail = options.detail
    }
  }
  Object.assign(globalThis, {
    setTimeout: (fn, delay, ...args) => schedule(fn, delay, args),
    clearTimeout: (key) => {
      jobs.delete(key)
    },
    setInterval: (fn, delay, ...args) => schedule(fn, delay, args, Math.max(1, +delay || 0)),
    clearInterval: (key) => {
      jobs.delete(key)
    },
    requestAnimationFrame: (fn) => schedule(() => fn(now), 16, []),
    cancelAnimationFrame: (key) => {
      jobs.delete(key)
    },
    performance: { now: () => now },
    queueMicrotask: (fn) => Promise.resolve().then(fn),
    drainTasks,
    Text,
    CustomEvent,
    Response,
    XMLHttpRequest,
    URLSearchParams,
    fetch: async (url, options = {}) => request(url, options.method || 'GET'),
    frames: window,
    top: window,
    parent: window,
    origin: location.origin,
    alert: (message) => call('blocked', 'dialog'),
    confirm: (message) => {
      call('blocked', 'dialog')
      return false
    },
    prompt: (message) => {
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
    Image: function Image(w, h) {
      const img = document.createElement('img')
      if (w) img.width = w
      if (h) img.height = h
      return img
    },
    screen: { width: 1280, height: 720 },
    HTMLElement: Element,
  })
  window.scroll = window.scrollTo = function (x, y) {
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
  Object.assign(Node, { ELEMENT_NODE: 1, TEXT_NODE: 3, DOCUMENT_NODE: 9, COMMENT_NODE: 8 })
  navigator.vendor = ''
  navigator.appVersion = navigator.userAgent
  Object.assign(location, {
    replace: (u) => call('blocked', u),
    assign: (u) => call('blocked', u),
    reload: () => call('blocked', location.href),
  })
  function namedControls(form) {
    for (const ctrl of form.querySelectorAll('input,button,select,textarea')) {
      const key = ctrl.getAttribute('name')
      if (key && !(key in form)) form[key] = ctrl
    }
    return form
  }
  function collection(items) {
    items.namedItem = (k) => items.find((el) => el.id === k || el.getAttribute('name') === k) ?? null
    items.item = (i) => items[i] ?? null
    for (const el of items) for (const k of [el.id, el.getAttribute('name')]) if (k && !(k in items)) items[k] = el
    return items
  }
  Object.defineProperties(document, {
    cookie: {
      get() {
        return bridge('cookies', 0, '', '')
      },
      set(value) {
        bridge('setCookie', 0, String(value), '')
      },
    },
    baseURI: {
      get() {
        return location.href
      },
    },
    forms: {
      get() {
        return collection(this.querySelectorAll('form').map(namedControls))
      },
    },
    scripts: {
      get() {
        return collection(this.querySelectorAll('script'))
      },
    },
    title: {
      get() {
        return this.querySelector('title')?.textContent || ''
      },
      set(v) {
        const t = this.querySelector('title') || this.head.appendChild(this.createElement('title'))
        t.textContent = v
      },
    },
  })
  Object.assign(document, {
    createTextNode: (data) => new Text(data),
    createComment: (data) => new Comment(data),
    createElementNS: (ns, tag) => document.createElement(tag),
    getElementsByName: (name) => document.querySelectorAll('[name="' + name + '"]'),
  })
  Object.assign(Element.prototype, {
    click() {
      if (this.disabled) return
      const toggle = this.tagName === 'INPUT' && this.type.toLowerCase() === 'checkbox'
      const previous = this.checked
      if (toggle) this.checked = !previous
      const success = this.dispatchEvent(new Event('click', { bubbles: true, cancelable: true }))
      if (success && this.tagName === 'A' && this.hasAttribute('href')) bridge('navigate', 0, this.href, '')
      if (toggle && !success) this.checked = previous
      if (toggle && success)
        for (const type of ['input', 'change']) this.dispatchEvent(new Event(type, { bubbles: true }))
    },
    reset() {
      if (this.tagName !== 'FORM') throw TypeError('Expected form')
      if (!this.dispatchEvent(new Event('reset', { bubbles: true, cancelable: true }))) return
      for (const field of this.querySelectorAll('input,textarea,select')) {
        fields.delete(field)
        selected.delete(field)
        checked.delete(field)
      }
    },
    focus() {
      const last = document.activeElement
      if (last === this) return
      if (last) last.dispatchEvent(new Event('blur'))
      document.activeElement = this
      this.dispatchEvent(new Event('focus'))
    },
    blur() {
      if (document.activeElement === this) {
        document.activeElement = document.body
        this.dispatchEvent(new Event('blur'))
      }
    },
    prepend(...items) {
      const first = this.firstChild
      for (const item of items) this.insertBefore(item instanceof Node ? item : new Text(item), first)
    },
    append(...items) {
      for (const n of items) this.appendChild(typeof n === 'string' ? new Text(n) : n)
    },
    insertAdjacentElement(pos, el) {
      switch (pos.toLowerCase()) {
        case 'beforebegin':
          return this.parentNode?.insertBefore(el, this)
        case 'afterend':
          return this.parentNode?.insertBefore(el, this.nextSibling)
        case 'afterbegin':
          return this.insertBefore(el, this.firstChild)
        case 'beforeend':
          return this.appendChild(el)
        default:
          throw SyntaxError(pos)
      }
    },
    hasChildNodes() {
      return !!this.firstChild
    },
  })
  const selected = new WeakMap(),
    fields = new WeakMap(),
    checked = new WeakMap()
  Object.defineProperties(Element.prototype, {
    checked: {
      get() {
        return checked.get(this) ?? this.hasAttribute('checked')
      },
      set(value) {
        checked.set(this, !!value)
      },
    },
    options: {
      get() {
        if (this.tagName === 'SELECT') return this.querySelectorAll('option')
      },
    },
    selectedIndex: {
      get() {
        const list = this.options
        if (!list) return undefined
        if (selected.has(this)) return list.indexOf(selected.get(this))
        const i = list.findIndex((o) => o.hasAttribute('selected'))
        return i >= 0 ? i : list.length && !this.multiple ? 0 : -1
      },
      set(i) {
        if (this.options) selected.set(this, this.options[Number(i)] ?? null)
      },
    },
    selected: {
      get() {
        const s = this.closest('select')
        return s ? s.options[s.selectedIndex] === this : this.hasAttribute('selected')
      },
      set(v) {
        const s = this.closest('select')
        if (s && (v || this.selected)) selected.set(s, v ? this : null)
      },
    },
    value: {
      get() {
        if (this.tagName === 'SELECT') return this.options[this.selectedIndex]?.value ?? ''
        if (this.tagName === 'OPTION') return this.getAttribute('value') ?? this.textContent.trim()
        return (
          fields.get(this) ?? this.getAttribute('value') ?? (this.tagName === 'TEXTAREA' ? this.textContent : '')
        )
      },
      set(v) {
        if (this.tagName === 'SELECT') selected.set(this, this.options.find((o) => o.value === String(v)) ?? null)
        else if (this.tagName === 'TEXTAREA' || this.tagName === 'INPUT') fields.set(this, String(v ?? ''))
        else this.setAttribute('value', v)
      },
    },
  })
  for (const key of ['disabled', 'multiple', 'required', 'defer', 'async', 'readOnly', 'autofocus']) {
    const attr = key.toLowerCase()
    Object.defineProperty(Element.prototype, key, {
      get() {
        return this.hasAttribute(attr)
      },
      set(v) {
        if (v) this.setAttribute(attr, '')
        else this.removeAttribute(attr)
      },
    })
  }
  for (const key of ['name', 'media', 'type', 'rel', 'target', 'lang', 'dir', 'alt', 'title', 'htmlFor']) {
    const attr = key === 'htmlFor' ? 'for' : key
    Object.defineProperty(Element.prototype, key, {
      get() {
        return this.getAttribute(attr) || ''
      },
      set(v) {
        this.setAttribute(attr, v)
      },
    })
  }
  Object.defineProperty(Element.prototype, 'href', {
    get() {
      const v = this.getAttribute('href')
      return v === null ? '' : call('resolve', v, location.href)
    },
    set(v) {
      this.setAttribute('href', v)
    },
  })
  Object.defineProperty(Element.prototype, 'hidden', {
    get() {
      return this.hasAttribute('hidden')
    },
    set(v) {
      if (v) this.setAttribute('hidden', '')
      else this.removeAttribute('hidden')
    },
  })
  Object.defineProperty(URL.prototype, 'searchParams', {
    get() {
      return new URLSearchParams(this.search, this)
    },
  })
  for (const key of ['search', 'pathname', 'hostname', 'host', 'origin', 'protocol', 'hash', 'port']) {
    Object.defineProperty(Element.prototype, key, {
      get() {
        if (this.tagName !== 'A' && this.tagName !== 'AREA') return undefined
        try {
          return new URL(this.href, location.href)[key]
        } catch {
          return ''
        }
      },
    })
  }
  window.history = {
    state: null,
    length: 1,
    replaceState(s, title, url) {
      this.state = s
      if (url) Object.assign(location, new URL(url, location.href))
    },
    pushState(s, title, url) {
      this.replaceState(s, title, url)
      this.length++
    },
  }
  // Workers are unsupported. Report the load failure asynchronously.
  class Worker {
    #timer
    #stopped = false
    #pending = []
    constructor(url) {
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
    postMessage(value) {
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
  Object.defineProperty(Element.prototype, 'form', {
    get() {
      const id = this.getAttribute('form')
      if (id) return document.getElementById(id)
      for (let p = this.parentElement; p; p = p.parentElement) if (p.tagName === 'FORM') return p
      return null
    },
  })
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
  const old = globalThis.endOfPage
  globalThis.endOfPage = () => {
    try {
      old()
    } catch (e) {
      report(e)
    }
  }
})()
;(() => {
  // Zero-size boxes with approximate document flow for viewport-triggered code.
  class DOMRect {
    constructor(x = 0, y = 0, width = 0, height = 0) {
      Object.assign(this, { x, y, width, height })
    }
    get top() {
      return Math.min(this.y, this.y + this.height)
    }
    get left() {
      return Math.min(this.x, this.x + this.width)
    }
    get bottom() {
      return Math.max(this.y, this.y + this.height)
    }
    get right() {
      return Math.max(this.x, this.x + this.width)
    }
    toJSON() {
      const { x, y, width, height, top, left, bottom, right } = this
      return { x, y, width, height, top, left, bottom, right }
    }
  }
  const shadows = new WeakMap()
  Object.defineProperties(Element.prototype, {
    shadowRoot: {
      get() {
        const root = shadows.get(this)
        return root?.mode === 'open' ? root : null
      },
    },
    isConnected: {
      get() {
        for (let el = this; el; el = el.parentNode || el.host) if (el === document) return true
        return false
      },
    },
  })
  for (const name of [
    'clientWidth',
    'clientHeight',
    'offsetHeight',
    'offsetWidth',
    'offsetTop',
    'offsetLeft',
    'scrollWidth',
    'scrollHeight',
  ]) {
    Object.defineProperty(Element.prototype, name, {
      get() {
        return 0
      },
    })
  }
  Object.assign(Element.prototype, {
    getClientRects() {
      return Object.assign([], { item: () => null })
    },
    getBoundingClientRect() {
      const top = Number(bridge('flowTop', this._i, '', '')) - scrollY
      return new DOMRect(0, top)
    },
    attachShadow({ mode }) {
      if (mode !== 'open' && mode !== 'closed') throw TypeError('Invalid shadow mode')
      if (shadows.has(this)) throw Error('Shadow root already attached')
      const fragment = document.createDocumentFragment()
      Object.defineProperties(fragment, { host: { value: this }, mode: { value: mode } })
      shadows.set(this, fragment)
      return fragment
    },
    createTBody() {
      if (this.tagName !== 'TABLE') throw TypeError('Expected a table')
      const body = document.createElement('tbody')
      return this.insertBefore(
        body,
        this.children.find((e) => e.tagName === 'TFOOT'),
      )
    },
  })
  class IntersectionObserver {
    #pending = new Set()
    #watched = new Set()
    #timer = null
    #callback
    constructor(callback, { root = null, rootMargin = '0px', threshold = 0 } = {}) {
      if (typeof callback !== 'function') throw TypeError('callback required')
      this.#callback = callback
      this.root = root
      this.rootMargin = rootMargin
      this.thresholds = [].concat(threshold).sort((a, b) => a - b)
      if (this.thresholds.some((n) => n < 0 || n > 1)) throw RangeError('Threshold outside [0,1]')
    }
    observe(target) {
      if (!(target instanceof Element)) throw TypeError('Element required')
      if (this.#watched.has(target)) return
      this.#watched.add(target)
      this.#pending.add(target)
      this.#timer ??= setTimeout(() => {
        this.#timer = null
        const records = this.takeRecords()
        if (records.length) this.#callback(records, this)
      }, 0)
    }
    takeRecords() {
      const entries = Array.from(this.#pending, (target) => ({
        target,
        time: performance.now(),
        intersectionRatio: 0,
        isIntersecting: false,
        boundingClientRect: target.getBoundingClientRect(),
        intersectionRect: new DOMRect(),
        rootBounds: this.root?.getBoundingClientRect() ?? new DOMRect(0, 0, innerWidth, innerHeight),
      }))
      this.#pending.clear()
      return entries
    }
    unobserve(target) {
      this.#pending.delete(target)
      this.#watched.delete(target)
    }
    disconnect() {
      this.#watched.clear()
      this.#pending.clear()
      clearTimeout(this.#timer)
      this.#timer = null
    }
  }
  const types = {
    Anchor: ['A'],
    Button: ['BUTTON'],
    Heading: ['H1', 'H2', 'H3', 'H4', 'H5', 'H6'],
    Input: ['INPUT'],
    Label: ['LABEL'],
    Link: ['LINK'],
    Select: ['SELECT'],
    TextArea: ['TEXTAREA'],
    Table: ['TABLE'],
    Form: ['FORM'],
    Image: ['IMG'],
    Script: ['SCRIPT'],
    Div: ['DIV'],
    Span: ['SPAN'],
  }
  for (const [name, tags] of Object.entries(types)) {
    window['HTML' + name + 'Element'] = class extends Element {
      static [Symbol.hasInstance](node) {
        return node instanceof Element && tags.includes(node.tagName)
      }
    }
  }
  function getComputedStyle(el) {
    if (!(el instanceof Element)) throw TypeError('Expected an element')
    const defaults = {
      colorScheme: 'normal',
      backgroundColor: 'rgba(0, 0, 0, 0)',
      color: 'rgb(0, 0, 0)',
      visibility: 'visible',
      position: 'static',
      opacity: '1',
    }
    return new Proxy(el.style, { get: (style, key) => style[key] || defaults[key] || '' })
  }
  Object.assign(window, { IntersectionObserver, DOMRect, getComputedStyle })
})()
;(() => {
  // Embedded builds without Intl only support numeric dates. Cover the explicit
  // en-US Gregorian date subset here and delegate all other calls unchanged.
  if (typeof Intl !== 'undefined' && Intl.DateTimeFormat) return
  const original = Date.prototype.toLocaleDateString
  const months = 'January February March April May June July August September October November December'.split(' ')
  Object.defineProperty(Date.prototype, 'toLocaleDateString', {
    configurable: true,
    writable: true,
    value: function toLocaleDateString(locales, options) {
      if (
        locales !== 'en-US' ||
        !options ||
        options.year !== 'numeric' ||
        !['numeric', '2-digit'].includes(options.day) ||
        !['long', 'short'].includes(options.month) ||
        Object.keys(options).some((k) => !['year', 'month', 'day'].includes(k)) ||
        !Number.isFinite(this.getTime()) ||
        this.getFullYear() < 1
      ) {
        return original.apply(this, arguments)
      }
      const month = months[this.getMonth()]
      const day = String(this.getDate()).padStart(options.day === '2-digit' ? 2 : 1, '0')
      return (options.month === 'long' ? month : month.slice(0, 3)) + ' ' + day + ', ' + this.getFullYear()
    },
  })
})()

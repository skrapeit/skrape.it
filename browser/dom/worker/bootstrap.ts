// Only the embedded engine and this synchronous host function exist at startup.
type DomOperation =
  | 'create' | 'createNS' | 'namespace' | 'template' | 'newText' | 'newComment' | 'parseDoc' | 'newDoc'
  | 'parent' | 'previous' | 'next' | 'firstNode' | 'lastNode' | 'childNodes'
  | 'base' | 'data' | 'setData' | 'remove' | 'root' | 'last' | 'children' | 'attrs'
  | 'insert' | 'append' | 'tag' | 'id' | 'closest' | 'matches' | 'first' | 'all'
  | 'set' | 'delete' | 'attribute' | 'html' | 'adjacent' | 'setHTML' | 'text' | 'setText'
  | 'current' | 'queueScript' | 'write' | 'computed' | 'box' | 'stylesheet'
type PageOperation =
  | 'atob' | 'btoa' | 'encode' | 'decode' | 'inlineScript' | 'moduleSupport' | 'moduleMap'
  | 'randomUUID' | 'resolve' | 'url' | 'error' | 'net' | 'blocked' | 'cookies' | 'setCookie' | 'navigate'
declare function bridge(op: DomOperation | PageOperation, node: number, argument: string, value: string): string

declare const window: typeof globalThis & {
  scrollX: number
  scrollY: number
  pageXOffset: number
  pageYOffset: number
  dispatchEvent(event: { type: string }): boolean
  endOfPage(): void
  scroll: typeof scrollTo
  scrollBy(x: number, y: number): void
  history: {
    state: unknown
    length: number
    go(delta?: number): void
    back(): void
    forward(): void
    replaceState(state: unknown, title: string, url?: string): void
    pushState(state: unknown, title: string, url?: string): void
  }
  [name: `HTML${string}Element`]: Function
  Worker: new (url: string) => { postMessage(value: unknown): void; terminate(): void }
}
declare const navigator: { userAgent: string; vendor: string; appVersion: string }
declare const origin: string
declare const innerWidth: number, innerHeight: number, scrollX: number, scrollY: number
declare const performance: { now(): number }
declare function reportError(reason: unknown): void
declare function setTimeout(fn: () => void, delay: number): number
declare function clearTimeout(timer: number): void
declare function requestAnimationFrame(fn: (time: number) => void): number
declare function scrollTo(x: number, y: number): void

;(() => {
  Object.defineProperty(globalThis, Symbol.toStringTag, { value: 'Window', configurable: true })
  const cache: Node[] = []
  const tags: string[] = [],
    attributes: (AttributeCache | undefined)[] = [],
    roots = new WeakMap<Document, Element | null>(),
    count = Symbol()
  type AttributeCache = Record<string, string | null> & { [count]: number }
  // The parser can add attributes while parsing. Cache reads only after parsing.
  function readAttribute(el: Element, key: string): string | null {
    const name = String(key)
    let values = attributes[el._i]
    if (values && Object.hasOwn(values, name)) return values[name]
    const raw = dom('attribute', el._i, name)
    const value = raw ? raw.slice(1) : null
    if (document.readyState !== 'loading') {
      if (!values) attributes[el._i] = values = { __proto__: null, [count]: 0 }
      if (values[count] < 64 && name.length <= 128) {
        values[name] = value
        values[count]++
      }
    }
    return value
  }
  const changesTree = new Set<DomOperation>([
    'adjacent',
    'insert',
    'remove',
    'append',
    'setHTML',
    'setText',
  ])
  function dom(op: DomOperation, id = 0, a: unknown = '', b: unknown = '') {
    const structural = changesTree.has(op)
    if (structural) roots.delete(document)
    const key = String(a)
    const value = String(b)
    if (observers.size && (structural || op === 'set' || op === 'delete' || op === 'setData')) {
      const notify = observeMutation(op, cache[id], key, value)
      const result = bridge(op, id, key, value)
      notify?.()
      return result
    }
    return bridge(op, id, key, value)
  }
  function scoped(css: string) {
    // No pointing device or hovered element in an offscreen document.
    if (String(css).trim() === ':hover') return null
    return String(css).replace(/(^|,)\s*:scope(?:\s+|(?=>))/g, '$1')
  }
  function element(handle: string) {
    return get(handle) as Element | null
  }
  function get(handle: string): Node | null {
    const type = handle[0]
    const leaf = type === 'c' || type === 't' || type === 'd'
    const i = leaf || type === 'v' ? Number(handle.slice(1)) : Number(handle)
    if (i < 0) return null
    if (!cache[i]) {
      if (type === 'v') cache[i] = new HTMLCanvasElement(i)
      else if (!leaf) cache[i] = new Element(i)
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

  class NodeList<T extends Node> extends Array<T> {
    item(index: number) {
      return this[index] ?? null
    }
  }
  class HTMLCollection extends NodeList<Element> {
    namedItem(name: string) {
      return this.find(el => el.id === name || el.getAttribute('name') === name) ?? null
    }
  }
  interface Node {
    get nodeType(): number
  }
  class Window {
    static [Symbol.hasInstance](value: unknown) {
      return value === globalThis
    }
  }
  class EventTarget {}
  interface EventTarget {
    dispatchEvent(event: Event): boolean
  }
  class Node extends EventTarget {
    declare _i: number
    declare _fragment?: boolean
    declare host?: Element
    get parentNode(): Element | null {
      return element(dom('parent', this._i))
    }
    get parentElement(): Element | null {
      const parent = this.parentNode
      return parent === document ? null : parent
    }
    get ownerDocument(): Document | null {
      return this === (document as Node) ? null : document
    }
    get previousSibling() {
      return get(dom('previous', this._i))
    }
    get nextSibling() {
      return get(dom('next', this._i))
    }
    get firstChild() {
      return get(dom('firstNode', this._i))
    }
    get lastChild() {
      return get(dom('lastNode', this._i))
    }
    get childNodes() {
      const s = dom('childNodes', this._i)
      return NodeList.from(s ? s.split(',') : [], h => get(h)!) as NodeList<Node>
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
    getRootNode(options: { composed?: boolean } = {}): Node {
      let top: Node = this
      for (let parent = top.parentNode; parent; parent = top.parentNode) top = parent
      return options.composed && top.host ? top.host.getRootNode(options) : top
    }
    get isConnected() {
      for (let el: Node | undefined = this; el; el = el.parentNode || el.host) if (el === document) return true
      return false
    }
    get nodeValue(): string | null {
      return null
    }
    before(...nodes: (Node | string)[]) {
      const parent = this.parentNode
      if (parent) for (const item of nodes) parent.insertBefore(item instanceof Node ? item : new Text(item), this)
    }
    replaceWith(...nodes: (Node | string)[]) {
      this.before(...nodes)
      if (!nodes.includes(this)) this.remove()
    }
    remove() {
      dom('remove', this._i)
      if (definitions.size && this instanceof Element) visitCustom(this, false)
    }
    after(...nodes: (Node | string)[]) {
      const parent = this.parentNode
      if (!parent) return
      const next = this.nextSibling
      for (const item of nodes) parent.insertBefore(item instanceof Node ? item : new Text(item), next)
    }
  }
  class CharacterData extends Node {
    get data() {
      return dom('data', this._i)
    }
    set data(v) {
      dom('setData', this._i, v ?? '')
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
    appendData(v: string) {
      this.data += v
    }
    cloneNode() {
      return new (this.constructor as new (value: string) => CharacterData)(this.data)
    }
  }
  class Text extends CharacterData {
    constructor(value = '') {
      super()
      this._i = +dom('newText', 0, value)
      cache[this._i] = this
    }
    get nodeType(): number {
      return 3
    }
    get nodeName(): string {
      return '#text'
    }
  }
  class Comment extends CharacterData {
    constructor(value = '') {
      super()
      this._i = +dom('newComment', 0, value)
      cache[this._i] = this
    }
    get nodeType(): number {
      return 8
    }
    get nodeName(): string {
      return '#comment'
    }
  }
  interface Element {
    getBoundingClientRect(): DOMRect
  }
  class Element extends Node {
    declare style: Record<PropertyKey, string>
    declare type: string
    declare checked: boolean
    declare disabled: boolean
    declare href: string
    declare value: string
    constructor(i?: number) {
      super()
      if (i === undefined) {
        if (upgrading) {
          const existing = upgrading
          upgrading = undefined
          return existing
        }
        const tag = customTags.get(new.target)
        if (!tag) throw TypeError('Illegal constructor')
        i = Number(dom('create', 0, tag))
        cache[i] = this
      }
      this._i = i
    }
    get nodeType(): number {
      return this instanceof Document ? 9 : this._fragment ? 11 : 1
    }
    get namespaceURI() {
      return dom('namespace', this._i)
    }
    get localName() {
      return this.tagName.toLowerCase()
    }
    get nodeName(): string {
      return this instanceof Document ? '#document' : this.tagName
    }
    get firstElementChild() {
      return element(dom('root', this._i))
    }
    get lastElementChild() {
      return element(dom('last', this._i))
    }
    get childElementCount() {
      return this.children.length
    }
    get children() {
      const s = dom('children', this._i)
      return HTMLCollection.from(s ? s.split(',') : [], h => element(h)!) as HTMLCollection
    }
    hasAttributes() {
      return !!dom('attrs', this._i)
    }
    getAttributeNames() {
      const raw = dom('attrs', this._i)
      return raw ? raw.split(' ') : []
    }
    get attributes() {
      const s = dom('attrs', this._i)
      const a = s ? s.split(' ').map((name) => ({ name, value: this.getAttribute(name), specified: true })) : []
      for (const attr of a) if (!(attr.name in a)) Reflect.set(a, attr.name, attr)
      return a
    }
    get src(): string {
      const value = this.getAttribute('src')
      if (this.tagName === 'SCRIPT' && value) return new URL(value, document.baseURI).href
      return value || ''
    }
    get text() {
      return this.textContent
    }
    set text(value: string) {
      this.textContent = value
    }
    set src(v) {
      this.setAttribute('src', v)
    }
    cloneNode(deep = false): Element {
      // Serializing and reparsing changes whitespace, comments and adjacent text nodes.
      const copy = this._fragment
        ? document.createDocumentFragment()
        : element(dom('createNS', 0, this.localName, this.namespaceURI))!
      for (const { name, value } of this.attributes) copy.setAttribute(name, value)
      if (deep) {
        const source = this.tagName === 'TEMPLATE' ? this.content as Element : this
        const target = copy.tagName === 'TEMPLATE' ? copy.content as Element : copy
        for (const child of source.childNodes) {
          if (child instanceof Element || child instanceof CharacterData) target.appendChild(child.cloneNode(true))
        }
      }
      return copy
    }
    contains(el: Node | null) {
      for (let p = el; p; p = p.parentNode) if (p === this) return true
      return false
    }
    removeChild(el: Node) {
      if (el.parentNode !== this) throw Error('not a child')
      el.remove()
      return el
    }
    insertBefore<T extends Node>(el: T, ref?: Node | null): T {
      if (!ref) return this.appendChild(el)
      if (el._fragment) {
        for (const c of el.childNodes) this.insertBefore(c, ref)
      } else {
        dom('insert', this._i, el._i, ref._i)
        if (definitions.size && el instanceof Element) visitCustom(el, this.isConnected)
        if (pendingResources.size) insertedResource(this, el)
      }
      return el
    }
    get id() {
      return this.getAttribute('id') || ''
    }
    set id(v: string) {
      this.setAttribute('id', v)
    }
    get tagName() {
      return (tags[this._i] ??= dom('tag', this._i))
    }
    get className() {
      return this.getAttribute('class') || ''
    }
    set className(v) {
      this.setAttribute('class', v)
    }
    get content(): string | Element {
      if (this.tagName !== 'TEMPLATE') return this.getAttribute('content') || ''
      const fragment = element(dom('template', this._i))!
      Object.setPrototypeOf(fragment, DocumentFragment.prototype)
      fragment._fragment = true
      return fragment
    }
    set content(v: string) {
      if (this.tagName !== 'TEMPLATE') this.setAttribute('content', v)
    }
    get innerHTML() {
      return dom('html', this._i)
    }
    set innerHTML(v) {
      const removed = definitions.size ? this.children : null
      dom('setHTML', this._i, v)
      if (removed) for (const el of removed) visitCustom(el, false)
      if (definitions.size) for (const el of this.children) visitCustom(el, this.isConnected)
    }
    insertAdjacentHTML(position: string, html: string) {
      dom('adjacent', this._i, String(position).toLowerCase(), String(html))
    }
    get textContent() {
      return dom('text', this._i)
    }
    set textContent(v) {
      const removed = definitions.size ? this.children : null
      dom('setText', this._i, v ?? '')
      if (pendingResources.has(this)) startResource(this)
      if (removed) for (const el of removed) visitCustom(el, false)
    }
    get innerText() {
      return this.textContent
    }
    set innerText(v) {
      this.textContent = v
    }
    getAttribute(k: string) {
      return readAttribute(this, k)
    }
    setAttribute(k: string, v: unknown) {
      const change = definitions.size && observedChange(this, k)
      dom('set', this._i, k, v)
      attributes[this._i] = undefined
      if (change) change(String(v))
      if (dynamicLinks.has(this) && /^(rel|href)$/i.test(k)) pendingResources.add(this)
      if (pendingResources.has(this) && /^(src|rel|href)$/i.test(k)) startResource(this)
    }
    hasAttribute(k: string) {
      return readAttribute(this, k) !== null
    }
    removeAttribute(k: string) {
      const change = definitions.size && observedChange(this, k)
      dom('delete', this._i, k)
      attributes[this._i] = undefined
      if (change) change(null)
    }
    querySelector(css: string): Element | null {
      const query = scoped(css)
      return query === null ? null : element(dom('first', this._i, query))
    }
    querySelectorAll(css: string) {
      const query = scoped(css)
      const s = query === null ? '' : dom('all', this._i, query)
      return NodeList.from(s ? s.split(',') : [], h => element(h)!) as NodeList<Element>
    }
    getElementsByTagName(tag: string) {
      return this.querySelectorAll(tag)
    }
    getElementsByClassName(cls: string) {
      return this.querySelectorAll('.' + cls.trim().split(/\s+/).join('.'))
    }
    matches(css: string) {
      const query = scoped(css)
      return query !== null && dom('matches', this._i, query) === '1'
    }
    closest(css: string) {
      const query = scoped(css)
      return query === null ? null : element(dom('closest', this._i, query))
    }
    appendChild<T extends Node>(el: T): T {
      if (el._fragment) {
        for (const c of el.childNodes) this.appendChild(c)
      } else {
        dom('append', this._i, el._i)
        if (definitions.size && el instanceof Element) visitCustom(el, this.isConnected)
        if (pendingResources.size) insertedResource(this, el)
      }
      return el
    }
  }
  // Only explicitly created scripts and stylesheet links can start requests.
  const dynamicLinks = new WeakSet<Element>()
  const queuedLinks = new WeakSet<Element>()
  const pendingResources = new Set<Element>()
  const resourceContainers = new WeakSet<Element>()
  let inlineScript: Element | undefined

  function insertedResource(parent: Element, child: Node) {
    if (pendingResources.has(parent)) startResource(parent)
    if (!(child instanceof Element)) return
    // A framework may keep detached scripts for feature detection. Don't walk them
    // on every unrelated DOM insertion. Only mark branches containing new scripts.
    if (!pendingResources.has(child) && !resourceContainers.has(child)) return
    if (!parent.isConnected) {
      for (let node: Element | null = parent; node && !resourceContainers.has(node); node = node.parentElement) {
        resourceContainers.add(node)
      }
      return
    }
    if (pendingResources.has(child)) startResource(child)
    if (resourceContainers.delete(child)) {
      for (const el of child.querySelectorAll('script,link')) if (pendingResources.has(el)) startResource(el)
    }
  }

  function startResource(element: Element) {
    if (!element.isConnected) return
    if (element.tagName !== 'LINK') return startScript(element)
    startStylesheet(element)
  }

  function startStylesheet(link: Element) {
    const active = () => link.isConnected && /(^|\s)stylesheet(\s|$)/i.test(link.getAttribute('rel') || '')
    if (!active() || !link.getAttribute('href')) return
    pendingResources.delete(link)
    if (queuedLinks.has(link)) return
    queuedLinks.add(link)
    setTimeout(() => {
      queuedLinks.delete(link)
      if (!active() || !link.getAttribute('href')) return
      const loaded = dom('stylesheet', link._i, link.href) === '1'
      link.dispatchEvent(new Event(loaded ? 'load' : 'error'))
    }, 0)
  }

  function startScript(script: Element) {
    const type = script.type.toLowerCase().split(';', 1)[0].trim()
    const module = type === 'module'
    if (module || script.hasAttribute('nomodule')) {
      if (module !== (call('moduleSupport') === '1')) return
    }
    if (!module && type && !/^(application|text)\/(java|ecma)script$/.test(type)) return
    const external = script.hasAttribute('src')
    const source = external ? script.src : script.textContent
    if (!source && !external) return
    pendingResources.delete(script)
    if (module && external && source) {
      import(source).then(
        () => script.dispatchEvent(new Event('load')),
        () => script.dispatchEvent(new Event('error')),
      )
    } else if (external || module) {
      dom('queueScript', script._i, external ? 'src' : 'module', source)
    } else {
      call('inlineScript')
      const previous = inlineScript
      inlineScript = script
      try {
        (0, eval)(source)
      } catch (error) {
        reportError(error)
      } finally {
        inlineScript = previous
      }
    }
  }

  function scriptEvent(handle: number, type: string) {
    cache[handle].dispatchEvent(new Event(type))
  }

  function registerImports() {
    const { imports } = JSON.parse(document.currentScript!.textContent)
    if (!imports || typeof imports !== 'object') return
    const base = document.baseURI
    for (const [name, path] of Object.entries(imports)) {
      if (!name || typeof path !== 'string' || (name.endsWith('/') && !path.endsWith('/'))) continue
      if (!/^(\.\.?\/|\/|https?:\/\/)/.test(path)) continue
      call('moduleMap', name, new URL(path, base).href)
    }
  }

  class Document extends Element {
    declare readyState: 'loading' | 'interactive' | 'complete'
    declare activeElement: Element | null
    declare implementation: { createHTMLDocument(title?: string): Document }
    declare fonts: Set<unknown>
    declare baseURI: string
    importNode<T extends Element | CharacterData>(node: T, deep = false) {
      return node.cloneNode(deep)
    }
    createTreeWalker(root: Node, whatToShow = 0xffffffff) {
      return {
        currentNode: root,
        nextNode(): Node | null {
          let current: Node = this.currentNode
          while (true) {
            const child = current.firstChild
            if (child) current = child
            else {
              while (current !== root && !current.nextSibling) {
                if (!current.parentNode) return null
                current = current.parentNode
              }
              if (current === root) return null
              current = current.nextSibling!
            }
            if (whatToShow & (1 << (current.nodeType - 1))) return (this.currentNode = current)
          }
        },
      }
    }
    createDocumentFragment() {
      const f = this.createElement('div')
      Object.setPrototypeOf(f, DocumentFragment.prototype)
      f._fragment = true
      return f
    }
    get documentElement(): Element | null {
      if (this !== document || this.readyState === 'loading') return element(dom('root', this._i))
      if (!roots.has(this)) roots.set(this, element(dom('root', this._i)))
      return roots.get(this)!
    }
    get currentScript() {
      return inlineScript ?? element(dom('current'))
    }
    get head(): Element | null {
      return this.querySelector('head')
    }
    get body() {
      return this.querySelector('body')
    }
    getElementById(id: string) {
      return element(dom('id', this._i, id))
    }
    createElement(tag: string): Element {
      const name = tag.toLowerCase()
      const ctor = definitions.size && definitions.get(name)
      const created = ctor ? new ctor() : element(dom('create', 0, tag))!
      if (name === 'script' || name === 'link') pendingResources.add(created)
      if (name === 'link') dynamicLinks.add(created)
      return created
    }
    write(...str: unknown[]) {
      dom('write', 0, str.join(''))
    }
    writeln(...str: unknown[]) {
      this.write(...str, '\n')
    }
  }

  class HTMLCanvasElement extends Element {
    #context?: InstanceType<typeof CanvasRenderingContext2D>

    getContext(type: string) {
      if (type !== '2d') return null
      return this.#context ??= new CanvasRenderingContext2D(this)
    }
    #size(name: string, fallback: number) {
      const value = Number(/^\s*\+?(\d+)/.exec(this.getAttribute(name) ?? '')?.[1])
      return value <= 0x7fffffff ? value : fallback
    }
    get width() { return this.#size('width', 300) }
    get height() { return this.#size('height', 150) }
    set width(value: number) { this.setAttribute('width', value >>> 0) }
    set height(value: number) { this.setAttribute('height', value >>> 0) }

    override setAttribute(name: string, value: unknown) {
      super.setAttribute(name, value)
      if (/^(width|height)$/i.test(name)) this.#context?.reset()
    }
    override removeAttribute(name: string) {
      const reset = this.#context && /^(width|height)$/i.test(name) && this.hasAttribute(name)
      super.removeAttribute(name)
      if (reset) this.#context?.reset()
    }
  }

  class SVGElement extends Element {
    static [Symbol.hasInstance](node: unknown) {
      return node instanceof Element && node.namespaceURI === 'http://www.w3.org/2000/svg'
    }
  }
  class SVGAElement extends SVGElement {
    static override [Symbol.hasInstance](node: unknown) {
      return node instanceof SVGElement && node.localName === 'a'
    }
  }
  class MathMLElement extends Element {
    static [Symbol.hasInstance](node: unknown) {
      return node instanceof Element && node.namespaceURI === 'http://www.w3.org/1998/Math/MathML'
    }
  }
  class DocumentFragment extends Element {}
  class ShadowRoot extends DocumentFragment {
    declare mode: 'open' | 'closed'
  }
  interface CustomElement extends Element {
    attributeChangedCallback?(name: string, previous: string | null, value: string | null): void
    connectedCallback?(): void
    disconnectedCallback?(): void
  }
  interface CustomConstructor {
    new(): CustomElement
    observedAttributes?: string[]
  }
  const definitions = new Map<string, CustomConstructor>()
  const customTags = new WeakMap<Function, string>()
  const connected = new WeakSet<Element>()
  const shadows = new WeakMap<Element, ShadowRoot>()
  const whenDefined = new Map<string, ((ctor: CustomConstructor) => void)[]>()
  let upgrading: Element | undefined
  let hasOpenShadow = false

  function observedChange(el: CustomElement, key: string) {
    const name = key.toLowerCase()
    const ctor = el.constructor as CustomConstructor
    if (!el.attributeChangedCallback || !ctor.observedAttributes?.includes(name)) return
    const previous = el.getAttribute(name)
    return (value: string | null) => {
      if (value !== null || previous !== null) el.attributeChangedCallback!(name, previous, value)
    }
  }

  function visitCustom(root: Element, attached: boolean) {
    const pending = [root]
    while (pending.length) {
      const el: CustomElement = pending.pop()!
      const ctor = definitions.get(el.localName)
      if (ctor) {
        if (!ctor.prototype.isPrototypeOf(el)) {
          // A parsed element must keep its identity when its class is registered later.
          Object.setPrototypeOf(el, ctor.prototype)
          upgrading = el
          try {
            new ctor()
          } finally {
            upgrading = undefined
          }
          for (const name of ctor.observedAttributes ?? []) {
            const value = el.getAttribute(name)
            if (value !== null) el.attributeChangedCallback?.(name, null, value)
          }
        }
        if (attached && !connected.has(el)) {
          connected.add(el)
          el.connectedCallback?.()
        } else if (!attached && connected.delete(el)) el.disconnectedCallback?.()
      }
      const children = el.children
      for (let i = children.length - 1; i >= 0; i--) pending.push(children[i])
      const shadow = shadows.get(el)
      if (shadow) pending.push(shadow)
    }
  }
  const customElements = {
    define(name: string, ctor: CustomConstructor) {
      if (!/^[a-z][.0-9_a-z-]*-[.0-9_a-z-]*$/.test(name)) throw SyntaxError('Invalid custom element name')
      if (definitions.has(name) || customTags.has(ctor)) throw Error('Already defined')
      definitions.set(name, ctor)
      customTags.set(ctor, name)
      visitCustom(document, true)
      for (const resolve of whenDefined.get(name) ?? []) resolve(ctor)
      whenDefined.delete(name)
    },
    get: (name: string) => definitions.get(name),
    upgrade: (root: Element) => visitCustom(root, root.isConnected),
    whenDefined(name: string) {
      return new Promise<CustomConstructor>(resolve => {
        const ctor = definitions.get(name)
        if (ctor) return resolve(ctor)
        if (!whenDefined.has(name)) whenDefined.set(name, [])
        whenDefined.get(name)!.push(resolve)
      })
    },
  }

  // Only automation traverses open shadow roots. Page selectors stay scoped to their root.
  function actionTarget(selector: string): Element | null {
    const roots: Element[] = [document]
    for (const root of roots) {
      const item = root.querySelector(selector)
      if (item) return item
      if (hasOpenShadow) for (const el of root.querySelectorAll('*')) {
        const shadow = shadows.get(el)
        if (shadow?.mode === 'open') roots.push(shadow)
      }
    }
    return null
  }

  type MutationType = 'attributes' | 'childList' | 'characterData'
  interface ObserverOptions {
    attributes?: boolean
    childList?: boolean
    characterData?: boolean
    subtree?: boolean
    attributeFilter?: string[]
    attributeOldValue?: boolean
    characterDataOldValue?: boolean
  }
  interface MutationRecord {
    target: Node
    type: MutationType
    attributeName: string | null
    oldValue: string | null
    addedNodes: Node[]
    removedNodes: Node[]
  }
  const observers = new Set<MutationObserver>()
  class MutationObserver {
    readonly targets = new Map<Node, ObserverOptions>()
    readonly callback: (records: MutationRecord[], observer: MutationObserver) => void
    #records: MutationRecord[] = []
    constructor(callback: MutationObserver['callback']) {
      if (typeof callback !== 'function') throw TypeError('Expected observer callback')
      this.callback = callback
    }
    observe(target: Node, options: ObserverOptions) {
      if (!(target instanceof Node)) throw TypeError('Expected Node')
      const flags = { ...options }
      if (flags.attributeFilter || flags.attributeOldValue !== undefined) flags.attributes ??= true
      if (flags.characterDataOldValue !== undefined) flags.characterData ??= true
      if (!flags.attributes && (flags.attributeFilter || flags.attributeOldValue)) throw TypeError('Attributes disabled')
      if (!flags.characterData && flags.characterDataOldValue) throw TypeError('Character data disabled')
      if (!flags.attributes && !flags.childList && !flags.characterData) throw TypeError('No mutation types')
      this.targets.set(target, flags)
      observers.add(this)
    }
    disconnect() {
      observers.delete(this)
      this.targets.clear()
      this.#records.length = 0
    }
    takeRecords() {
      return this.#records.splice(0)
    }
    enqueue(record: MutationRecord) {
      if (this.#records.push(record) === 1) {
        Promise.resolve().then(() => {
          const records = this.takeRecords()
          if (records.length) this.callback(records, this)
        }).catch(reportError)
      }
    }
  }

  function recipients(target: Node, type: MutationType, name: string | null = null) {
    const matches = new Map<MutationObserver, boolean>()
    for (const observer of observers) {
      for (const [root, options] of observer.targets) {
        if (!options[type] || (name && options.attributeFilter && !options.attributeFilter.includes(name))) continue
        if (root !== target && !(options.subtree && root instanceof Element && root.contains(target))) continue
        const old = type === 'attributes' ? options.attributeOldValue : options.characterDataOldValue
        matches.set(observer, !!old || !!matches.get(observer))
      }
    }
    if (!matches.size) return
    const old = name && target instanceof Element ? target.getAttribute(name) : target.nodeValue
    return (addedNodes: Node[] = [], removedNodes: Node[] = []) => {
      for (const [observer, keepOld] of matches) {
        observer.enqueue({ target, type, attributeName: name, oldValue: keepOld ? old : null, addedNodes, removedNodes })
      }
    }
  }

  // Capture interest before the write, but only enqueue after the bridge succeeds.
  function observeMutation(op: DomOperation, node: Node, key: string, value: string) {
    if (op === 'setData') return recipients(node, 'characterData')
    if (op === 'set' || op === 'delete') {
      if (op === 'delete' && node instanceof Element && !node.hasAttribute(key)) return
      return recipients(node, 'attributes', key.toLowerCase())
    }
    if (op === 'remove') {
      const parent = node.parentNode
      const notify = parent && recipients(parent, 'childList')
      if (notify) return () => notify([], [node])
      return
    }
    // Moving one node has constant cost even when a framework appends thousands of siblings.
    if (op === 'insert' || op === 'append') {
      if (op === 'insert' && key === value) return
      const child = cache[Number(key)]
      const previous = child.parentNode
      const remove = previous && recipients(previous, 'childList')
      const add = recipients(node, 'childList')
      if (remove || add) return () => {
        remove?.([], [child])
        add?.([child], [])
      }
      return
    }
    const outside = op === 'adjacent' && (key === 'beforebegin' || key === 'afterend')
    const target = outside ? node.parentNode : node
    if (!target) return
    const notify = recipients(target, 'childList')
    if (!notify) return
    const previous = target.childNodes
    return () => {
      const current = target.childNodes
      if (op === 'adjacent') {
        const before = new Set(previous)
        const added = current.filter(child => !before.has(child))
        if (added.length) notify(added, [])
      } else if (current.length || previous.length) notify(current, previous)
    }
  }

  class CSSStyleSheet {
    cssRules: { cssText: string }[] = []
    replaceSync(text: string) {
      this.cssRules = [{ cssText: text }]
    }
    async replace(text: string) {
      this.replaceSync(text)
      return this
    }
  }
  const document = new Document(0)
  cache[0] = document
  class DOMParser {
    parseFromString(value: string, type: string) {
      if (!['text/html', 'text/xml', 'application/xml', 'application/xhtml+xml', 'image/svg+xml'].includes(type))
        throw TypeError(type)
      const id = +dom('parseDoc', 0, value, type),
        d = new Document(id)
      cache[id] = d
      return d
    }
  }
  document.implementation = {
    createHTMLDocument(title) {
      const id = +dom('newDoc'),
        d = new Document(id)
      cache[id] = d
      if (title !== undefined) d.head!.appendChild(d.createElement('title')).textContent = title
      return d
    },
  }
  Object.assign(globalThis, {
    Window,
    constructor: Window,
    window: globalThis,
    self: globalThis,
    document,
    DOMParser,
    CSSStyleSheet,
    MutationObserver,
    Document,
    DocumentFragment,
    ShadowRoot,
    customElements,
    actionTarget,
    registerImports,
    scriptEvent,
    HTMLCanvasElement,
    SVGElement,
    SVGAElement,
    MathMLElement,
    NodeList,
    HTMLCollection,
    EventTarget,
    Element,
    Node,
    CharacterData,
    Text,
    Comment,
  })

  const call = (op: PageOperation, a: unknown = '', b: unknown = '') => bridge(op, 0, String(a), String(b))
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
      key?: string; code?: string; keyCode?: number; bubbles?: boolean; cancelable?: boolean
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
      const source = this ?? window
      const path: { current: object; target: object }[] = [{ current: source, target: source }]
      if (source instanceof Node) {
        let target: Node = source
        let current: Node | null = source
        while (current) {
          if (current instanceof ShadowRoot && ev.composed) target = current = current.host!
          else current = current.parentNode
          if (current) path.push({ current, target })
          if (current === document) path.push({ current: window, target })
        }
      }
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
  Object.assign(window, listeners)
  const storage = () => {
    const m = new Map<string, string>()
    return {
      getItem: (k: string) => m.get(String(k)) ?? null,
      setItem(k: string, v: string) {
        m.set(String(k), String(v))
      },
      removeItem(k: string) {
        m.delete(String(k))
      },
      clear() {
        m.clear()
      },
      get length() {
        return m.size
      },
      key(i: number) {
        return [...m.keys()][i] ?? null
      },
    }
  }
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
  Object.defineProperties(Element.prototype, {
    classList: {
      get() {
        const classes = () => new Set<string>(this.className.split(/\s+/).filter(Boolean))
        const save = (s: Set<string>) => {
          if (s.size || this.hasAttribute('class')) this.className = [...s].join(' ')
        }
        const api = {
          contains: (c: string) => classes().has(c),
          add: (...cs: string[]) => save(new Set([...classes(), ...cs])),
          remove: (...cs: string[]) => save(new Set([...classes()].filter((c) => !cs.includes(c)))),
          toggle: (c: string, on = !classes().has(c)) => {
            on ? api.add(c) : api.remove(c)
            return on
          },
          replace: (a: string, b: string) => {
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
        const attr = (k: string) => 'data-' + k.replace(/[A-Z]/g, (c) => '-' + c.toLowerCase())
        return new Proxy(
          {},
          {
            get: (_, k) => typeof k === 'string' ? this.getAttribute(attr(k)) ?? undefined : undefined,
            set: (_, k, v) => {
              if (typeof k !== 'string') return false
              this.setAttribute(attr(k), v)
              return true
            },
          },
        )
      },
    },
    style: {
      get() {
        const css = (k: string) => k.startsWith('--') ? k : k.replace(/[A-Z]/g, (c) => '-' + c.toLowerCase())
        const styles = () =>
          new Map(
            (this.getAttribute('style') || '')
              .split(';')
              .filter((p: string) => p.includes(':'))
              .map((p: string) => [p.slice(0, p.indexOf(':')).trim(), p.slice(p.indexOf(':') + 1).trim()]),
          )
        const setProperty = (k: string, v: string) => {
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
            removeProperty: (k: string) => setProperty(k, ''),
            getPropertyValue: (k: string) => styles().get(k) || '',
          },
          {
            get: (obj, k) => {
              if (k === 'cssText') return this.getAttribute('style') || ''
              return Reflect.get(obj, k) ?? (typeof k === 'string' ? styles().get(css(k)) ?? '' : undefined)
            },
            set: (_, k, v) => {
              if (typeof k !== 'string') return false
              setProperty(css(k), v)
              return true
            },
          },
        )
      },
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
  const console = Object.fromEntries(['log', 'info', 'debug', 'warn', 'error', 'trace'].map((k) => [k, () => {}]))
  Object.assign(window, {
    Event,
    KeyboardEvent,
    onhashchange: null,
    crypto: { randomUUID: () => call('randomUUID') },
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
      if (definitions.size) visitCustom(document, true)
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

  const report = (error: unknown) => {
    const stack = error instanceof Error ? error.stack : ''
    call('error', (String(error) + ' ' + (stack || '')).slice(0, 1000))
  }
  globalThis.reportError = report
  const withEvents = <T extends object>(target: T) => Object.assign(target, listeners)
  type Timer = { fn: ((...args: unknown[]) => void) | string; at: number; args: unknown[]; period: number }
  const jobs = new Map<number, Timer>()
  let now = 0,
    id = 0
  // Actions advance virtual time without sleeping. Keep wall-clock reads in step with timers.
  const wallTime = Date.now
  Date.now = () => wallTime() + now
  function schedule(fn: Timer['fn'], ms: number, args: unknown[], period = 0) {
    if (jobs.size >= 512) throw RangeError('timer budget exceeded')
    const delay = Math.max(0, +ms || 0)
    jobs.set(++id, { fn, at: now + delay, args, period })
    return id
  }
  function drainTasks(duration: number) {
    const until = now + duration
    for (let i = 0; i < 256; i++) {
      let nearest: Timer | null = null,
        index = 0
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

  // JSCore's background compiler can finish after the snapshot. Use the same
  // promise queue for both engines and keep QuickJS's optional module cold.
  type Bytes = ArrayBuffer | ArrayBufferView
  interface WasmApi {
    Module: new (input: Bytes) => object
    Instance: new (module: object, imports?: object) => object
    validate(input: Bytes): boolean
    compile(input: Bytes): Promise<object>
    instantiate(input: object, imports?: object): Promise<object>
    compileStreaming?: unknown
    instantiateStreaming?: unknown
  }
  const loadWasm: (() => WasmApi) | undefined = Reflect.get(globalThis, 'loadWasm')
  if (loadWasm) Reflect.deleteProperty(globalThis, 'loadWasm')

  function installWasm(value: unknown) {
    Object.defineProperty(globalThis, 'WebAssembly', { configurable: true, writable: true, value })
  }

  function wasmApi(api: WasmApi) {
    if (loadWasm) {
      // polywasm otherwise reads the entire backing buffer of a DataView.
      const bytes = (input: Bytes) => ArrayBuffer.isView(input)
        ? new Uint8Array(input.buffer, input.byteOffset, input.byteLength)
        : input
      const { validate } = api
      api.validate = input => validate(bytes(input))
      api.Module = class Module extends api.Module {
        constructor(input: Bytes) { super(bytes(input)) }
      }
    }
    const { Module, Instance } = api
    api.compile = async input => new Module(input)
    api.instantiate = async (input, imports) => {
      if (input instanceof Module) return new Instance(input, imports)
      const module = new Module(input as Bytes)
      return { module, instance: new Instance(module, imports) }
    }
    delete api.compileStreaming
    delete api.instantiateStreaming
    return api
  }

  if (loadWasm) {
    Object.defineProperty(globalThis, 'WebAssembly', {
      configurable: true,
      get() {
        const api = wasmApi(loadWasm())
        installWasm(api)
        return api
      },
      set: installWasm,
    })
  } else {
    const native = Reflect.get(globalThis, 'WebAssembly')
    if (native) wasmApi(native)
  }

  function invalidBase64(): never {
    throw Object.assign(new Error('Invalid character'), { name: 'InvalidCharacterError' })
  }
  function atob(input: string) {
    let value = String(input).replace(/[\t\n\f\r ]/g, '')
    if (value.length % 4 === 0) value = value.replace(/==?$/, '')
    if (value.length % 4 === 1 || /[^A-Za-z0-9+/]/.test(value)) invalidBase64()
    return call('atob', value.padEnd(Math.ceil(value.length / 4) * 4, '='))
  }
  function btoa(input: string) {
    const value = String(input)
    if (/[^\x00-\xff]/.test(value)) invalidBase64()
    return call('btoa', value)
  }

  // The bridge uses strings. Encode each byte as one code unit for a lossless round trip.
  class TextEncoder {
    readonly encoding = 'utf-8'
    encode(value = '') {
      return Uint8Array.from(call('encode', String(value)), ch => ch.charCodeAt(0))
    }
  }
  class TextDecoder {
    readonly encoding = 'utf-8'
    constructor(label = 'utf-8') {
      if (!/^utf-?8$/i.test(label.trim())) throw RangeError('Only UTF-8 is supported')
    }
    decode(input: ArrayBuffer | ArrayBufferView = new Uint8Array(), options: { stream?: boolean } = {}) {
      if (options.stream) throw TypeError('Streaming decode is unsupported')
      const bytes = ArrayBuffer.isView(input)
        ? new Uint8Array(input.buffer, input.byteOffset, input.byteLength)
        : new Uint8Array(input)
      let data = ''
      for (let i = 0; i < bytes.length; i += 1024) data += String.fromCharCode(...bytes.subarray(i, i + 1024))
      return call('decode', data).replace(/^\uFEFF/, '')
    }
  }

  // The resource port transports decoded text. Keep large responses as strings until
  // a caller actually asks for the UTF-8 byte count.
  class Blob {
    #text: string
    readonly type: string
    constructor(parts: (string | Blob)[] = [], options: { type?: string } = {}) {
      this.#text = parts.map(part => part instanceof Blob ? part.#text : String(part)).join('')
      this.type = (options.type || '').toLowerCase()
    }
    get size() {
      let bytes = 0
      for (const char of this.#text) {
        const code = char.codePointAt(0)!
        bytes += code < 128 ? 1 : code < 2048 ? 2 : code < 65536 ? 3 : 4
      }
      return bytes
    }
    async text() {
      return this.#text
    }
    get [Symbol.toStringTag]() {
      return 'Blob'
    }
  }

  class Response {
    declare url: string
    declare status: number
    declare ok: boolean
    declare content: string
    constructor(url: string, raw: string) {
      this.url = url
      this.status = Number(raw.slice(0, 3))
      this.ok = this.status >= 200 && this.status < 300
      this.content = raw.slice(3)
    }
    async text() {
      return this.content
    }
    async blob() {
      return new Blob([this.content])
    }
    async json() {
      return JSON.parse(this.content)
    }
    clone() {
      return new Response(this.url, this.status + this.content)
    }
  }
  function request(url: string, method: string) {
    if (method.toUpperCase() !== 'GET') throw TypeError('Only GET is supported')
    const target = new URL(String(url), document.baseURI)
    if (target.origin === 'null') throw TypeError('unsupported resource')
    const u = target.href
    const raw = call('net', u)
    if (!raw) throw TypeError('Resource unavailable')
    return new Response(u, raw)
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
        this.responseText = result.content
        switch (this.responseType) {
          case 'blob':
            this.response = new Blob([result.content])
            break
          case 'json':
            try {
              this.response = JSON.parse(result.content)
            } catch {
              this.response = null
            }
            break
          default:
            this.response = result.content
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
  class URLSearchParams {
    declare owner: URL | null
    declare entriesList: [string, string][]
    constructor(str = '', owner: URL | null = null) {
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
    delete(k: string) {
      this.entriesList = this.entriesList.filter((p) => p[0] !== k)
      this.sync()
    }
    append(k: string, v: string) {
      this.entriesList.push([String(k), String(v)])
      this.sync()
    }
    set(k: string, v: string) {
      this.delete(k)
      this.append(k, v)
    }
    toString() {
      return this.entriesList
        .map((p) => p.map((t) => encodeURIComponent(t).replace(/%20/g, '+')).join('='))
        .join('&')
    }
    get(k: string) {
      return this.entriesList.find((p) => p[0] === k)?.[1] ?? null
    }
    has(k: string) {
      return this.entriesList.some((p) => p[0] === k)
    }
    forEach(fn: (value: string, key: string, params: URLSearchParams) => void) {
      for (const [k, v] of this.entriesList) fn(v, k, this)
    }
    [Symbol.iterator]() {
      return this.entriesList[Symbol.iterator]()
    }
  }
  class CustomEvent extends Event {
    declare detail: unknown
    constructor(type: string, options: { detail?: unknown; bubbles?: boolean; cancelable?: boolean } = {}) {
      super(type, options)
      this.detail = options.detail
    }
  }
  Object.assign(globalThis, {
    setTimeout: (fn: Timer['fn'], delay: number, ...args: unknown[]) => schedule(fn, delay, args),
    clearTimeout: (key: number) => {
      jobs.delete(key)
    },
    setInterval: (fn: Timer['fn'], delay: number, ...args: unknown[]) => schedule(fn, delay, args, Math.max(1, +delay || 0)),
    clearInterval: (key: number) => {
      jobs.delete(key)
    },
    requestAnimationFrame: (fn: (time: number) => void) => schedule(() => fn(now), 16, []),
    cancelAnimationFrame: (key: number) => {
      jobs.delete(key)
    },
    performance: { now: () => now },
    queueMicrotask: (fn: () => void) => Promise.resolve().then(fn),
    drainTasks,
    Text,
    CustomEvent,
    atob,
    btoa,
    TextEncoder,
    TextDecoder,
    Blob,
    Response,
    XMLHttpRequest,
    URLSearchParams,
    fetch: async (url: string, options: { method?: string } = {}) => request(url, options.method || 'GET'),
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
  const nodeTypes = {
    ELEMENT_NODE: 1, TEXT_NODE: 3, COMMENT_NODE: 8, DOCUMENT_NODE: 9, DOCUMENT_FRAGMENT_NODE: 11,
  }
  Object.assign(Node, nodeTypes)
  Object.assign(Node.prototype, nodeTypes)
  for (const type of ['input', 'change', 'keydown', 'keypress', 'keyup', 'click', 'dblclick', 'submit', 'focus', 'blur']) {
    Reflect.set(Element.prototype, 'on' + type, null)
  }
  navigator.vendor = ''
  navigator.appVersion = navigator.userAgent
  for (const target of [window, document]) {
    Object.defineProperty(target, 'location', {
      get: () => location,
      set: (value: string) => location.assign(value),
    })
  }
  function namedControls(form: Element) {
    for (const ctrl of form.querySelectorAll('input,button,select,textarea')) {
      const key = ctrl.getAttribute('name')
      if (key && !(key in form)) Reflect.set(form, key, ctrl)
    }
    return form
  }
  function collection(items: Element[]) {
    const namedItem = (k: string) => items.find((el) => el.id === k || el.getAttribute('name') === k) ?? null
    const item = (i: number) => items[i] ?? null
    Object.assign(items, { namedItem, item })
    for (const el of items) {
      for (const key of [el.id, el.getAttribute('name')]) {
        if (key && !(key in items)) Reflect.set(items, key, el)
      }
    }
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
    URL: {
      get() {
        return location.href
      },
    },
    baseURI: {
      get() {
        const base = dom('base')
        return base ? new URL(base, location.href).href : location.href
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
    createTextNode: (data: string) => new Text(data),
    createComment: (data: string) => new Comment(data),
    createElementNS(ns: string, tag: string) {
      return ns === 'http://www.w3.org/1999/xhtml' ? document.createElement(tag) : element(dom('createNS', 0, tag, ns))
    },
    getElementsByName: (name: string) => document.querySelectorAll('[name="' + name + '"]'),
  })
  Object.assign(Element.prototype, {
    click(this: Element) {
      if (this.disabled) return
      const toggle = this.tagName === 'INPUT' && this.type.toLowerCase() === 'checkbox'
      const previous = this.checked
      if (toggle) checked.set(this, !previous)
      const success = this.dispatchEvent(new Event('click', { bubbles: true, cancelable: true, composed: true }))
      if (success && this.tagName === 'A' && this.hasAttribute('href')) {
        location.assign(this.href)
      }
      if (toggle && !success) checked.set(this, previous)
      if (toggle && success)
        for (const type of ['input', 'change']) this.dispatchEvent(new Event(type, { bubbles: true, composed: type === 'input' }))
    },
    reset(this: Element) {
      if (this.tagName !== 'FORM') throw TypeError('Expected form')
      if (!this.dispatchEvent(new Event('reset', { bubbles: true, cancelable: true }))) return
      for (const field of this.querySelectorAll('input,textarea,select')) {
        fields.delete(field)
        selected.delete(field)
        checked.delete(field)
      }
    },
    focus(this: Element) {
      const last = document.activeElement
      if (last === this) return
      if (last) last.dispatchEvent(new Event('blur'))
      document.activeElement = this
      this.dispatchEvent(new Event('focus'))
      this.dispatchEvent(new Event('focusin', { bubbles: true }))
    },
    blur(this: Element) {
      if (document.activeElement === this) {
        document.activeElement = document.body
        this.dispatchEvent(new Event('blur'))
      }
    },
    replaceChildren(this: Element, ...items: (string | Node)[]) {
      this.textContent = ''
      for (const n of items) this.appendChild(typeof n === 'string' ? new Text(n) : n)
    },
    prepend(this: Element, ...items: (string | Node)[]) {
      const first = this.firstChild
      for (const item of items) this.insertBefore(item instanceof Node ? item : new Text(item), first)
    },
    append(this: Element, ...items: (string | Node)[]) {
      for (const n of items) this.appendChild(typeof n === 'string' ? new Text(n) : n)
    },
    insertAdjacentElement(this: Element, pos: string, el: Element) {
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
    hasChildNodes(this: Element) {
      return !!this.firstChild
    },
  })
  const selected = new WeakMap<Element, Element | null>()
  const fields = new WeakMap<Element, string>()
  const checked = new WeakMap<Element, boolean>()
  // A user edit updates the native control before listeners run, bypassing page-defined setters.
  Object.assign(window, {
    fillControl(el: Element, value: string) {
      fields.set(el, value)
      el.dispatchEvent(new Event('input', { bubbles: true, composed: true }))
      el.dispatchEvent(new Event('change', { bubbles: true }))
    },
  })
  Object.defineProperties(Element.prototype, {
    selectionStart: {
      get() {
        return this.value.length
      },
    },
    selectionEnd: {
      get() {
        return this.value.length
      },
    },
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
        const i = list.findIndex((o: Element) => o.hasAttribute('selected'))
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
        if (this.tagName === 'SELECT') selected.set(this, this.options.find((o: Element) => o.value === String(v)) ?? null)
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
      return v === null ? '' : call('resolve', v, document.baseURI)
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
  for (const key of ['search', 'pathname', 'hostname', 'host', 'origin', 'protocol', 'hash', 'port'] as const) {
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
  const old = window.endOfPage
  window.endOfPage = () => {
    try {
      old()
    } catch (e) {
      report(e)
    }
  }

  // Expose text track metadata for media controls without decoding audio or video.
  const textTracks = new WeakMap<Element, { mode: string; cues: null; kind: string; language: string; label: string }>()
  Object.defineProperties(Element.prototype, {
    track: {
      get(this: Element) {
        if (this.tagName !== 'TRACK') return
        let track = textTracks.get(this)
        if (!track) {
          track = {
            mode: 'disabled', cues: null,
            kind: this.getAttribute('kind') || 'subtitles',
            language: this.getAttribute('srclang') || '',
            label: this.getAttribute('label') || '',
          }
          textTracks.set(this, track)
        }
        return track
      },
    },
    play: {
      get(this: Element) {
        if (this.tagName !== 'AUDIO' && this.tagName !== 'VIDEO') return
        return () => Promise.reject(Object.assign(new Error('Media playback unavailable'), { name: 'NotSupportedError' }))
      },
    },
    pause: {
      get(this: Element) {
        if (this.tagName === 'AUDIO' || this.tagName === 'VIDEO') return () => {}
      },
    },
    paused: {
      get(this: Element) {
        if (this.tagName === 'AUDIO' || this.tagName === 'VIDEO') return true
      },
    },
    textTracks: {
      get(this: Element) {
        if (this.tagName !== 'AUDIO' && this.tagName !== 'VIDEO') return
        return this.children.filter(el => el.tagName === 'TRACK').map(el => Reflect.get(el, 'track'))
      },
    },
  })

  // The host computes boxes in document coordinates and invalidates them on DOM writes.
  class DOMRect {
    declare x: number
    declare y: number
    declare width: number
    declare height: number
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
  Object.defineProperties(Element.prototype, {
    shadowRoot: {
      get() {
        const root = shadows.get(this)
        return root?.mode === 'open' ? root : null
      },
    },
  })
  // The host returns one compact record for all related CSSOM measurements.
  function box(el: Element) {
    const raw = dom('box', el._i)
    if (!raw) return null
    const [x, y, width, height, clientWidth, clientHeight, contentWidth, contentHeight, left, top, fixed] =
      raw.split(',').map(Number)
    return {
      x, y, width, height, clientWidth, clientHeight, contentWidth, contentHeight, left, top,
      rect: new DOMRect(x - (fixed ? 0 : scrollX), y - (fixed ? 0 : scrollY), width, height),
    }
  }
  const measurements = {
    clientWidth: 'clientWidth', clientHeight: 'clientHeight',
    offsetWidth: 'width', offsetHeight: 'height', offsetTop: 'y', offsetLeft: 'x',
    scrollWidth: 'clientWidth', scrollHeight: 'clientHeight',
  } as const
  for (const [name, field] of Object.entries(measurements)) {
    Object.defineProperty(Element.prototype, name, {
      get(this: Element) {
        return Math.round(box(this)?.[field] ?? 0)
      },
    })
  }
  Object.assign(Element.prototype, {
    getClientRects(this: Element) {
      const current = box(this)
      const list = current ? [current.rect] : []
      return Object.assign(list, { item: (i: number) => list[i] ?? null })
    },
    getBoundingClientRect(this: Element) {
      return box(this)?.rect ?? new DOMRect()
    },
    checkVisibility(this: Element, options: { visibilityProperty?: boolean; opacityProperty?: boolean } = {}) {
      if (!box(this)) return false
      if (options.visibilityProperty && dom('computed', this._i, 'visibility') !== 'visible') return false
      if (options.opacityProperty) {
        for (let node: Element | null = this; node; node = node.parentElement)
          if (Number(dom('computed', node._i, 'opacity')) === 0) return false
      }
      return true
    },
    attachShadow(this: Element, { mode }: { mode: string }) {
      if (mode !== 'open' && mode !== 'closed') throw TypeError('Invalid shadow mode')
      if (shadows.has(this)) throw Error('Shadow root already attached')
      const fragment = document.createDocumentFragment()
      Object.defineProperties(fragment, { host: { value: this }, mode: { value: mode } })
      if (mode === 'open') hasOpenShadow = true
      Object.setPrototypeOf(fragment, ShadowRoot.prototype)
      shadows.set(this, fragment as ShadowRoot)
      return fragment
    },
    createTBody(this: Element) {
      if (this.tagName !== 'TABLE') throw TypeError('Expected a table')
      const body = document.createElement('tbody')
      return this.insertBefore(
        body,
        this.children.find((e) => e.tagName === 'TFOOT'),
      )
    },
  })
  abstract class ElementObserver {
    #pending = new Set<Element>()
    #watched = new Set<Element>()
    #timer: number | null = null
    protected abstract deliver(): void
    protected targets() {
      const targets = this.#pending
      this.#pending = new Set<Element>()
      return targets
    }
    observe(target: Element) {
      if (!(target instanceof Element)) throw TypeError('Element required')
      if (this.#watched.has(target)) return
      this.#watched.add(target)
      this.#pending.add(target)
      this.#timer ??= setTimeout(() => {
        this.#timer = null
        if (this.#pending.size) this.deliver()
      }, 0)
    }
    unobserve(target: Element) {
      this.#pending.delete(target)
      this.#watched.delete(target)
    }
    disconnect() {
      this.#watched.clear()
      this.#pending.clear()
      if (this.#timer !== null) clearTimeout(this.#timer)
      this.#timer = null
    }
  }
  class IntersectionObserver extends ElementObserver {
    declare root: Element | null
    declare rootMargin: string
    declare thresholds: number[]
    #callback
    constructor(
      callback: (entries: ReturnType<IntersectionObserver['takeRecords']>, observer: IntersectionObserver) => void,
      { root = null, rootMargin = '0px', threshold = 0 }: {
        root?: Element | null
        rootMargin?: string
        threshold?: number | number[]
      } = {},
    ) {
      super()
      if (typeof callback !== 'function') throw TypeError('callback required')
      this.#callback = callback
      this.root = root
      this.rootMargin = rootMargin
      this.thresholds = ([] as number[]).concat(threshold).sort((a, b) => a - b)
      if (this.thresholds.some((n) => n < 0 || n > 1)) throw RangeError('Threshold outside [0,1]')
    }
    protected deliver() {
      this.#callback(this.takeRecords(), this)
    }
    takeRecords() {
      const rootBounds = this.root?.getBoundingClientRect() ?? new DOMRect(0, 0, innerWidth, innerHeight)
      return Array.from(this.targets(), target => {
        const rect = target.getBoundingClientRect()
        const left = Math.max(rootBounds.left, rect.left)
        const top = Math.max(rootBounds.top, rect.top)
        const width = Math.min(rootBounds.right, rect.right) - left
        const height = Math.min(rootBounds.bottom, rect.bottom) - top
        const isIntersecting = width > 0 && height > 0
        return {
          target, time: performance.now(), rootBounds, isIntersecting,
          boundingClientRect: rect,
          intersectionRatio: isIntersecting ? (width * height) / (rect.width * rect.height) : 0,
          intersectionRect: isIntersecting ? new DOMRect(left, top, width, height) : new DOMRect(),
        }
      })
    }
  }
  class ResizeObserver extends ElementObserver {
    #callback
    constructor(callback: (entries: ReturnType<ResizeObserver['entries']>, observer: ResizeObserver) => void) {
      super()
      if (typeof callback !== 'function') throw TypeError('callback required')
      this.#callback = callback
    }
    private entries() {
      return Array.from(this.targets(), target => {
        const current = box(target)
        const contentRect = current
          ? new DOMRect(current.left, current.top, current.contentWidth, current.contentHeight)
          : new DOMRect()
        const size = [{ inlineSize: contentRect.width, blockSize: contentRect.height }]
        return {
          target, contentRect,
          borderBoxSize: [{ inlineSize: current?.width ?? 0, blockSize: current?.height ?? 0 }],
          contentBoxSize: size, devicePixelContentBoxSize: size,
        }
      })
    }
    protected deliver() {
      this.#callback(this.entries(), this)
    }
  }
  const types = {
    Anchor: ['A'],
    Button: ['BUTTON'],
    Heading: ['H1', 'H2', 'H3', 'H4', 'H5', 'H6'],
    Input: ['INPUT'],
    IFrame: ['IFRAME'],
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
    window[`HTML${name}Element`] = class extends Element {
      static [Symbol.hasInstance](node: unknown) {
        return node instanceof Element && tags.includes(node.tagName)
      }
    }
  }
  // Feature detection covers the declaration forms the layout code understands.
  const variable = /^var\(\s*(--[\w-]+)\s*(?:,([^()]*))?\)$/
  function supports(property: string, value?: string): boolean {
    if (value === undefined) {
      let condition = String(property).trim()
      if (condition.startsWith('(') && condition.endsWith(')')) condition = condition.slice(1, -1)
      const colon = condition.indexOf(':')
      return colon > 0 && supports(condition.slice(0, colon).trim(), condition.slice(colon + 1))
    }
    const token = String(value).trim()
    if (/^--[\w-]+$/.test(property)) return !!token && !/[;{}]/.test(token)
    switch (property.toLowerCase()) {
      case 'display': return /^(none|block|inline|inline-block)$/.test(token) || variable.test(token)
      case 'position': return /^(static|relative|absolute|fixed)$/.test(token) || variable.test(token)
      case 'box-sizing': return /^(content-box|border-box)$/.test(token) || variable.test(token)
      case 'height':
      case 'width': return /^(auto|0|\d*\.?\d+(px|%|rem|vw|vh))$/.test(token) || variable.test(token)
      default: return /^(color|background-color|visibility|opacity)$/i.test(property) && variable.test(token)
    }
  }

  function escapeIdentifier(value: string) {
    const input = String(value)
    return input.replace(/[\x00-\x1f\x7f]|^-?\d|^-$|[^\w\x80-\uffff-]/g, token => {
      if (token === '\0') return '\ufffd'
      const char = token.slice(-1)
      if (/[\x01-\x1f\x7f\d]/.test(char)) return token.slice(0, -1) + '\\' + char.charCodeAt(0).toString(16) + ' '
      return '\\' + char
    })
  }

  function getComputedStyle(el: Element) {
    if (!(el instanceof Element)) throw TypeError('Expected an element')
    const getPropertyValue = (key: string) => dom('computed', el._i, key.startsWith('--') ? key : key.toLowerCase())
    const readOnly = () => { throw TypeError('Computed style is read-only') }
    const methods = { getPropertyValue, setProperty: readOnly, removeProperty: readOnly }
    return new Proxy(methods, {
      get(target, key) {
        if (typeof key !== 'string' || Object.hasOwn(target, key)) return Reflect.get(target, key)
        return getPropertyValue(key.startsWith('--') ? key : key.replace(/[A-Z]/g, c => '-' + c.toLowerCase()))
      },
      set: readOnly,
    })
  }
  Object.assign(window, { CSS: { supports, escape: escapeIdentifier }, IntersectionObserver, ResizeObserver, DOMRect, getComputedStyle })
})()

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

import { mutationObservers } from './mutations'
import type { DOMRect } from './layout'
import { call } from './bridge'
import { CanvasRenderingContext2D } from './canvas'
import { DOMException, Event, EventTarget, extendPath, type EventPath } from './events'
import { URL } from './url'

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
class Node extends EventTarget {
  [extendPath](path: EventPath, composed: boolean) {
    let target: Node = this
    let current: Node | null = this
    while (current) {
      if (current instanceof ShadowRoot && composed) {
        if (current.mode === 'closed') path[path.length - 1].closedRoot = true
        target = current = current.host!
      }
      else current = current.parentNode
      if (current) path.push({ current, target })
      if (current === document) path.push({ current: window, target })
    }
  }

  declare _i: number
  declare _fragment?: boolean
  declare host?: Element
  compareDocumentPosition(other: Node) {
    if (!(other instanceof Node)) throw TypeError('Expected a Node')
    return this === other ? 0 : Number(dom('position', this._i, other._i))
  }
  isEqualNode(other: Node | null = null): boolean {
    if (other === this) return true
    if (other == null) return false
    if (!(other instanceof Node)) throw TypeError('Expected a Node')
    // Compare nodes, not markup. Attribute order is immaterial, child order is not.
    const pending: Node[] = [this, other]
    while (pending.length) {
      const right = pending.pop()!, left = pending.pop()!
      if (left.nodeType !== right.nodeType) return false
      if (left instanceof CharacterData) {
        if (left.data !== (right as CharacterData).data) return false
        continue
      }
      if (!(left instanceof Element && right instanceof Element)) continue
      if (left.nodeType === 1) {
        if (left.localName !== right.localName || left.namespaceURI !== right.namespaceURI) return false
        const attributes = left.getAttributeNames()
        if (attributes.length !== right.getAttributeNames().length) return false
        for (const name of attributes) if (left.getAttribute(name) !== right.getAttribute(name)) return false
      }
      const a = left.childNodes, b = right.childNodes
      if (a.length !== b.length) return false
      for (let i = a.length - 1; i >= 0; i--) pending.push(a[i], b[i])
    }
    return true
  }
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
// The HTML parser preserves the standard foreign attributes as qualified keys.
function attributeKey(namespace: string | null, local: string) {
  switch (namespace) {
    case null: case undefined: case '': return local.includes(':') || local === 'xmlns' ? null : local
    case 'http://www.w3.org/2000/xmlns/': return local === 'xmlns' ? local : 'xmlns:' + local
    case 'http://www.w3.org/XML/1998/namespace': return 'xml:' + local
    case 'http://www.w3.org/1999/xlink': return 'xlink:' + local
    default: return null
  }
}

interface Element {
  getBoundingClientRect(): DOMRect
}
class Element extends Node {
  declare style: Record<PropertyKey, string>
  declare type: string
  declare focus: () => void
  declare reset: () => void
  declare checked: boolean
  declare selected: boolean
  declare form: Element | null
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
  get open(): boolean | undefined {
    return this.tagName === 'DIALOG' || this.tagName === 'DETAILS' ? this.hasAttribute('open') : undefined
  }
  set open(value: boolean) {
    if (this.tagName === 'DIALOG' || this.tagName === 'DETAILS') this.toggleAttribute('open', value)
    else Object.defineProperty(this, 'open', { value, writable: true, enumerable: true, configurable: true })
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
  setAttributeNS(ns: string | null, name: string, value: unknown) {
    const local = name.slice(name.indexOf(':') + 1)
    if (!local || /[\0\t\n\f\r />=]/.test(name)) throw new DOMException('Invalid attribute', 'InvalidCharacterError')
    const key = attributeKey(ns, local)
    if (key !== name) throw new DOMException('Unsupported qualified attribute', 'NamespaceError')
    this.setAttribute(key, value)
  }
  getAttributeNS(ns: string | null, local: string) {
    const key = attributeKey(ns, local)
    return key === null ? null : readAttribute(this, key)
  }
  hasAttributeNS(ns: string | null, local: string) {
    return this.getAttributeNS(ns, local) !== null
  }
  removeAttributeNS(ns: string | null, local: string) {
    const key = attributeKey(ns, local)
    if (key !== null) this.removeAttribute(key)
  }
  toggleAttribute(name: string, force?: boolean) {
    const present = this.hasAttribute(name)
    const next = force === undefined ? !present : !!force
    if (present !== next) {
      if (next) this.setAttribute(name, '')
      else this.removeAttribute(name)
    }
    return next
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
// This evaluator is only used after the host has checked the actual source and script element.
const runInline = eval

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
  if (!module && script.hasAttribute('nomodule')) return
  if (!module && type && !/^(application|text)\/(java|ecma)script$/.test(type)) return
  const external = script.hasAttribute('src')
  const source = external ? script.src : script.textContent
  if (!source && !external) return
  pendingResources.delete(script)
  if (external || module) {
    const kind = !external ? 'module' : module ? 'moduleSrc' : 'src'
    dom('queueScript', script._i, kind, source)
  } else {
    if (bridge('inlineScript', script._i, source, '') !== '1') return
    const previous = inlineScript
    inlineScript = script
    try {
      runInline(source)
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
  #context?: CanvasRenderingContext2D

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
const attached = new WeakSet<Element>()
const internalsKey = Symbol()
class ElementInternals {
  readonly #host: Element
  role: string | null = null
  constructor(key: symbol, host: Element) {
    if (key !== internalsKey) throw TypeError('Illegal constructor')
    this.#host = host
  }
  get shadowRoot() { return shadows.get(this.#host) ?? null }
}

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

const { MutationObserver, observers, observeMutation } = mutationObservers(Node, Element, cache)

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
  ElementInternals,
  NodeFilter: Object.freeze({
    SHOW_ALL: 0xffffffff, SHOW_ELEMENT: 1, SHOW_ATTRIBUTE: 2, SHOW_TEXT: 4, SHOW_CDATA_SECTION: 8,
    SHOW_ENTITY_REFERENCE: 16, SHOW_ENTITY: 32, SHOW_PROCESSING_INSTRUCTION: 64, SHOW_COMMENT: 128,
    SHOW_DOCUMENT: 256, SHOW_DOCUMENT_TYPE: 512, SHOW_DOCUMENT_FRAGMENT: 1024, SHOW_NOTATION: 2048,
    FILTER_ACCEPT: 1, FILTER_REJECT: 2, FILTER_SKIP: 3,
  }),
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
const nodeConstants = {
  DOCUMENT_POSITION_DISCONNECTED: 1, DOCUMENT_POSITION_PRECEDING: 2, DOCUMENT_POSITION_FOLLOWING: 4,
  DOCUMENT_POSITION_CONTAINS: 8, DOCUMENT_POSITION_CONTAINED_BY: 16, DOCUMENT_POSITION_IMPLEMENTATION_SPECIFIC: 32,
  ELEMENT_NODE: 1, TEXT_NODE: 3, COMMENT_NODE: 8, DOCUMENT_NODE: 9, DOCUMENT_FRAGMENT_NODE: 11,
}
Object.assign(Node, nodeConstants)
Object.assign(Node.prototype, nodeConstants)
Object.defineProperties(Element.prototype, {
  shadowRoot: {
    get() {
      const root = shadows.get(this)
      return root?.mode === 'open' ? root : null
    },
  },
})

Object.assign(Element.prototype, {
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

Object.assign(Element.prototype, {
  attachInternals(this: Element) {
    if (!definitions.has(this.localName) || attached.has(this)) {
      throw new DOMException('Expected a custom element without internals', 'NotSupportedError')
    }
    attached.add(this)
    return new ElementInternals(internalsKey, this)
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

export function upgradeDocument() {
  if (definitions.size) visitCustom(document, true)
}

export { dom, document, element, Node, Text, Comment, Element, ShadowRoot }

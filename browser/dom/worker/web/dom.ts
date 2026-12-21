import { Attr, NamedNodeMap, attributeMap, invalidateAttributes } from './attributes'
import { customElementRegistry } from './custom-elements'
import { mutationObservers } from './mutations'
import type { DOMRect } from './layout'
import { dynamicResources } from './resources'
import { CanvasRenderingContext2D } from './canvas'
import { CustomEvent, DOMException, Event, EventTarget, extendPath, type EventPath } from './events'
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
export let mutationVersion = 0

function dom(op: DomOperation, id = 0, a: unknown = '', b: unknown = '') {
  const structural = changesTree.has(op)
  if (structural) roots.delete(document)
  const key = String(a)
  const value = String(b)
  const mutates = structural || op === 'set' || op === 'delete' || op === 'setData'
  if (mutates) mutationVersion++
  if (observers.size && mutates) {
    const notify = observeMutation(op, cache[id], key, value)
    if (notify && op === 'adjacent') {
      const added = bridge('adjacentNodes', id, key, value)
      if (added) notify(nodeList(added))
      return ''
    }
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
  const i = leaf || type === 'v' || type === 's' ? Number(handle.slice(1)) : Number(handle)
  if (i < 0) return null
  if (!cache[i]) {
    if (type === 'v') cache[i] = new HTMLCanvasElement(i)
    else if (type === 's') cache[i] = new SVGElement(i)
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
function nodeList(handles: string) {
  return NodeList.from(handles ? handles.split(',') : [], h => get(h)!) as NodeList<Node>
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

// Only the page knows which detached tree roots belong to shadow hosts.
function treeRoot(node: Node, composed: boolean): Node {
  while (true) {
    const root = get(dom('treeRoot', node._i))!
    if (!composed || !(root instanceof ShadowRoot)) return root
    node = root.host!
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
    const type = this.nodeType
    if (type !== other.nodeType) return false
    return dom('equal', this._i, other._i, type === 9 || type === 11 ? 'children' : '') === '1'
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
    return nodeList(dom('childNodes', this._i))
  }
  get nextElementSibling() {
    return element(dom('nextElement', this._i))
  }
  get previousElementSibling() {
    return element(dom('previousElement', this._i))
  }
  getRootNode(options: { composed?: boolean } = {}): Node {
    return treeRoot(this, !!options.composed)
  }
  get isConnected(): boolean {
    return treeRoot(this, true) === document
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
    if (registry.active && this instanceof Element) registry.visitCustom(this, false)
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

function inserted(parent: Element, child: Node) {
  if (registry.active && child instanceof Element) registry.visitCustom(child, parent.isConnected)
  resources.inserted(parent, child)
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
      const target = registry.constructionTarget(new.target)
      if (typeof target !== 'string') return target
      i = Number(dom('create', 0, target))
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
    return Number(dom('childElementCount', this._i))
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
  get attributes() { return attributeMap(this) }
  getAttributeNode(name: string) { return this.attributes.getNamedItem(name) }
  setAttributeNode(node: Attr) { return this.attributes.setNamedItem(node) }
  removeAttributeNode(node: Attr) {
    if (!(node instanceof Attr)) throw TypeError('Expected Attr')
    if (node.ownerElement !== this) throw new DOMException('Not an attribute of this element', 'NotFoundError')
    return this.attributes.removeNamedItem(node.name)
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
    // Registered elements can run page code on each insertion. Preserve that order.
    const callbacks = deep && registry.active
    const copy = element(dom('clone', this._i, deep && !callbacks ? 'deep' : ''))!
    if (this._fragment) asFragment(copy)
    if (callbacks) {
      const source = this.tagName === 'TEMPLATE' ? this.content as Element : this
      const target = copy.tagName === 'TEMPLATE' ? copy.content as Element : copy
      for (const child of source.childNodes) {
        if (child instanceof Element || child instanceof CharacterData) target.appendChild(child.cloneNode(true))
      }
    }
    return copy
  }
  contains(el: Node | null) {
    return el === this || (el instanceof Node && dom('contains', this._i, el._i) === '1')
  }
  removeChild(el: Node) {
    if (el.parentNode !== this) throw Error('not a child')
    el.remove()
    return el
  }
  replaceChild<T extends Node>(child: Node, old: T): T {
    if (!(child instanceof Node) || !(old instanceof Node)) throw TypeError('Expected Node')
    const fragment = child._fragment ? child : undefined
    const added = fragment ? fragment.childNodes : [child]
    const notify = observers.size && observeReplacement(this, added, old, fragment)
    const op = fragment ? 'replaceFragment' : 'replace'
    const error = bridge(op, this._i, String(child._i), String(old._i))
    if (error) throw new DOMException('Invalid replacement', error)
    if (child === old) return old
    roots.delete(document)
    mutationVersion++
    if (notify) notify()
    if (registry.active && old instanceof Element) registry.visitCustom(old, false)
    for (const node of added) inserted(this, node)
    return old
  }
  insertBefore<T extends Node>(el: T, ref?: Node | null): T {
    if (!ref) return this.appendChild(el)
    if (el._fragment) {
      for (const c of el.childNodes) this.insertBefore(c, ref)
    } else {
      dom('insert', this._i, el._i, ref._i)
      inserted(this, el)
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
    return asFragment(element(dom('template', this._i))!)
  }
  set content(v: string) {
    if (this.tagName !== 'TEMPLATE') this.setAttribute('content', v)
  }
  get innerHTML() {
    return dom('html', this._i)
  }
  set innerHTML(v) {
    const removed = registry.active ? this.children : null
    dom('setHTML', this._i, v)
    if (removed) for (const el of removed) registry.visitCustom(el, false)
    if (registry.active) for (const el of this.children) registry.visitCustom(el, this.isConnected)
  }
  insertAdjacentHTML(position: string, html: string) {
    dom('adjacent', this._i, String(position).toLowerCase(), String(html))
  }
  get textContent() {
    return dom('text', this._i)
  }
  set textContent(v) {
    const removed = registry.active ? this.children : null
    dom('setText', this._i, v ?? '')
    resources.textChanged(this)
    if (removed) for (const el of removed) registry.visitCustom(el, false)
  }
  get innerText() {
    return dom('innerText', this._i)
  }
  set innerText(v) {
    this.textContent = v
  }
  getAttribute(k: string) {
    return readAttribute(this, k)
  }
  setAttribute(k: string, v: unknown) {
    const change = registry.observedChange(this, k)
    invalidateAttributes(this, k)
    dom('set', this._i, k, v)
    attributes[this._i] = undefined
    if (change) change(String(v))
    resources.attributeChanged(this, k)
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
    const change = registry.observedChange(this, k)
    invalidateAttributes(this, k, true)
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
      inserted(this, el)
    }
    return el
  }
}

class Document extends Element {
  createAttribute(name: string) {
    name = String(name)
    if (!name || /[\0\t\n\f\r />=]/.test(name)) throw new DOMException('Invalid attribute', 'InvalidCharacterError')
    return new Attr(name.toLowerCase())
  }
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
        const next = get(dom('walk', this.currentNode._i, root._i, whatToShow | 0))
        if (next) this.currentNode = next
        return next
      },
    }
  }
  createEvent(type: string) {
    switch (String(type).toLowerCase()) {
      case 'event':
      case 'events':
      case 'htmlevents': return new Event('')
      case 'customevent': return new CustomEvent('')
      default: throw new DOMException('Unknown event interface', 'NotSupportedError')
    }
  }
  get scrollingElement() {
    return this.documentElement
  }
  createDocumentFragment() {
    return asFragment(this.createElement('div'))
  }
  get documentElement(): Element | null {
    if (this !== document || this.readyState === 'loading') return element(dom('root', this._i))
    if (!roots.has(this)) roots.set(this, element(dom('root', this._i)))
    return roots.get(this)!
  }
  get currentScript(): Element | null {
    return resources.inlineScript ?? element(dom('current'))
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
    const ctor = registry.get(name)
    const created = ctor ? new ctor() : element(dom('create', 0, tag))!
    resources.track(created, name)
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

// Static SVG has no animation timeline. Both values track the live attribute.
class SVGAnimatedString {
  readonly #owner: Element
  readonly #name: string
  constructor(owner: Element, name: string) {
    if (!(owner instanceof Element)) throw TypeError('Illegal constructor')
    this.#owner = owner
    this.#name = name
  }
  get baseVal() {
    const value = this.#owner.getAttribute(this.#name)
    return value ?? (this.#name === 'href' ? this.#owner.getAttribute('xlink:href') : null) ?? ''
  }
  set baseVal(value: string) {
    this.#owner.setAttribute(this.#name, value)
  }
  get animVal() {
    return this.baseVal
  }
}
class SVGElement extends Element {}
const svgClasses = new WeakMap<Element, SVGAnimatedString>()
const svgLinks = new WeakMap<Element, SVGAnimatedString>()
function animatedString(cache: WeakMap<Element, SVGAnimatedString>, owner: Element, name: string) {
  let value = cache.get(owner)
  if (!value) cache.set(owner, value = new SVGAnimatedString(owner, name))
  return value
}
Object.defineProperties(SVGElement.prototype, {
  className: { get() { return animatedString(svgClasses, this, 'class') } },
  href: {
    get() {
      if (/^(a|use|image|script|pattern|textpath|lineargradient|radialgradient)$/.test(this.localName)) {
        return animatedString(svgLinks, this, 'href')
      }
    },
  },
})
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
function asFragment(element: Element): DocumentFragment {
  Object.setPrototypeOf(element, DocumentFragment.prototype)
  element._fragment = true
  return element
}
class ShadowRoot extends DocumentFragment {
  declare mode: 'open' | 'closed'
}

const { MutationObserver, observers, observeMutation, observeReplacement } = mutationObservers(Node, Element, cache)

const document = new Document(0)
cache[0] = document
const registry = customElementRegistry(Element, ShadowRoot, document)
const resources = dynamicResources(Element, document, cache)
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
  ElementInternals: registry.ElementInternals,
  NodeFilter: Object.freeze({
    SHOW_ALL: 0xffffffff, SHOW_ELEMENT: 1, SHOW_ATTRIBUTE: 2, SHOW_TEXT: 4, SHOW_CDATA_SECTION: 8,
    SHOW_ENTITY_REFERENCE: 16, SHOW_ENTITY: 32, SHOW_PROCESSING_INSTRUCTION: 64, SHOW_COMMENT: 128,
    SHOW_DOCUMENT: 256, SHOW_DOCUMENT_TYPE: 512, SHOW_DOCUMENT_FRAGMENT: 1024, SHOW_NOTATION: 2048,
    FILTER_ACCEPT: 1, FILTER_REJECT: 2, FILTER_SKIP: 3,
  }),
  MutationObserver,
  Document,
  DocumentFragment,
  ShadowRoot,
  customElements: registry.customElements,
  actionTarget: registry.actionTarget,
  registerImports: resources.registerImports,
  scriptEvent: resources.scriptEvent,
  HTMLCanvasElement,
  SVGAnimatedString,
  SVGElement,
  SVGAElement,
  MathMLElement,
  NodeList,
  Attr,
  NamedNodeMap,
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
  if (registry.active) registry.visitCustom(document, true)
}

export { dom, document, element, nodeList, Node, Text, Comment, Element, ShadowRoot }

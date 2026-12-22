import type { Element } from './dom'
import { DOMException } from './events'

// Keep JS identity only for attributes that a script has inspected. Values live in the parser.
const maps = new WeakMap<Element, NamedNodeMap>()
const owners = new WeakMap<Attr, Element>()

export class Attr {
  readonly nodeType = 2
  readonly specified = true
  #value = ''
  readonly #name: string
  constructor(name: string) { this.#name = String(name) }
  get name() { return this.#name }
  get nodeName() { return this.name }
  get localName() { return this.name.slice(this.name.indexOf(':') + 1) }
  get ownerElement() { return owners.get(this) ?? null }
  get value(): string { return this.ownerElement?.getAttribute(this.name) ?? this.#value }
  set value(value: string) {
    const owner = this.ownerElement
    if (owner) owner.setAttribute(this.name, value)
    else this.#value = String(value)
  }
  get nodeValue() { return this.value }
  set nodeValue(value: string) { this.value = value ?? '' }
  get textContent() { return this.value }
  set textContent(value: string) { this.nodeValue = value }
}

type Attributes = { owner: Element, nodes: Map<string, Attr>, names?: string[] }
const state = new WeakMap<NamedNodeMap, Attributes>()

function names(map: NamedNodeMap) {
  const attributes = state.get(map)!
  return attributes.names ??= attributes.owner.getAttributeNames()
}

function attribute(map: NamedNodeMap, spelling: string) {
  const { nodes, owner } = state.get(map)!
  const key = spelling.toLowerCase()
  let node = nodes.get(key)
  if (!node) {
    node = new Attr(spelling)
    nodes.set(key, node)
    owners.set(node, owner)
  }
  return node
}

export class NamedNodeMap {
  get length() { return names(this).length }
  item(index: number) {
    const name = names(this)[index >>> 0]
    return name === undefined ? null : attribute(this, name)
  }
  getNamedItem(key: string) {
    const name = String(key).toLowerCase()
    const { owner, nodes } = state.get(this)!
    const node = nodes.get(name)
    if (node) return node
    if (!owner.hasAttribute(name)) return null
    const spelling = names(this).find(attr => attr.toLowerCase() === name)
    return attribute(this, spelling ?? name)
  }
  setNamedItem(node: Attr) {
    if (!(node instanceof Attr)) throw TypeError('Expected Attr')
    const { owner, nodes } = state.get(this)!
    if (node.ownerElement && node.ownerElement !== owner) throw new DOMException('Attribute in use', 'InUseAttributeError')
    const previous = this.getNamedItem(node.name)
    if (node === previous) return node
    const value = node.value
    if (previous) invalidateAttributes(owner, previous.name, true)
    owners.set(node, owner)
    nodes.set(node.name.toLowerCase(), node)
    owner.setAttribute(node.name, value)
    return previous
  }
  removeNamedItem(name: string) {
    const node = this.getNamedItem(name)
    if (!node) throw new DOMException('Missing attribute', 'NotFoundError')
    state.get(this)!.owner.removeAttribute(node.name)
    return node
  }
  *[Symbol.iterator]() {
    for (let i = 0; i < this.length; i++) yield this.item(i)!
  }
}

export function invalidateAttributes(owner: Element, key: string, remove = false) {
  const view = maps.get(owner)
  if (!view) return
  const attributes = state.get(view)!
  attributes.names = undefined
  if (!remove) return
  const name = String(key).toLowerCase()
  const node = attributes.nodes.get(name)
  if (!node) return
  const value = node.value
  attributes.nodes.delete(name)
  owners.delete(node)
  node.value = value
}

export function attributeMap(owner: Element) {
  const existing = maps.get(owner)
  if (existing) return existing
  const view: NamedNodeMap = new Proxy(new NamedNodeMap(), {
    get(target, key, receiver) {
      if (typeof key !== 'string' || key in target) return Reflect.get(target, key, receiver)
      return (/^(0|[1-9]\d*)$/.test(key) ? view.item(Number(key)) : view.getNamedItem(key)) ?? undefined
    },
  })
  state.set(view, { owner, nodes: new Map() })
  maps.set(owner, view)
  return view
}

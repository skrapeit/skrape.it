import { document, dom, Element, mutationVersion, nodeList } from './dom'
import { DOMException } from './events'

class XPathResult {
  static readonly ANY_TYPE = 0
  static readonly UNORDERED_NODE_ITERATOR_TYPE = 4
  static readonly ORDERED_NODE_ITERATOR_TYPE = 5
  static readonly UNORDERED_NODE_SNAPSHOT_TYPE = 6
  static readonly ORDERED_NODE_SNAPSHOT_TYPE = 7
  static readonly ANY_UNORDERED_NODE_TYPE = 8
  static readonly FIRST_ORDERED_NODE_TYPE = 9
  readonly #version = mutationVersion
  #index = 0
  readonly #nodes
  constructor(handles: string, readonly resultType: number) {
    this.#nodes = nodeList(handles)
  }
  get invalidIteratorState() {
    return this.resultType <= 5 && mutationVersion !== this.#version
  }
  iterateNext() {
    if (this.resultType > 5) throw TypeError('Expected iterator')
    if (this.invalidIteratorState) throw new DOMException('Document changed', 'InvalidStateError')
    return this.#nodes.item(this.#index++)
  }
  get snapshotLength() {
    if (this.resultType !== 6 && this.resultType !== 7) throw TypeError('Expected snapshot')
    return this.#nodes.length
  }
  snapshotItem(index: number) {
    return index < this.snapshotLength ? this.#nodes.item(index) : null
  }
  get singleNodeValue() {
    if (this.resultType < 8) throw TypeError('Expected single node')
    return this.#nodes.item(0)
  }
}

class XPathExpression {
  readonly #path: string
  constructor(source: string) {
    this.#path = String(source).trim()
    if (dom('xpath', 0, this.#path, 'compile') === '?') throw new DOMException('Unsupported XPath', 'SyntaxError')
  }
  evaluate(context: Element, type = 0) {
    if (!(context instanceof Element)) throw TypeError('Expected element or document')
    const kind = type === 0 ? XPathResult.UNORDERED_NODE_ITERATOR_TYPE : type
    if (!Number.isInteger(kind) || kind < 4 || kind > 9) throw TypeError('Unsupported XPath result')
    return new XPathResult(dom('xpath', context._i, this.#path), kind)
  }
}

class XPathEvaluator {
  createExpression(source: string, resolver?: unknown) {
    if (resolver != null) throw new DOMException('XPath namespaces unavailable', 'NotSupportedError')
    return new XPathExpression(source)
  }
  evaluate(source: string, context: Element, resolver?: unknown, type = 0) {
    return this.createExpression(source, resolver).evaluate(context, type)
  }
}
Object.assign(globalThis, { XPathEvaluator, XPathExpression, XPathResult })
Object.assign(document, {
  createExpression: XPathEvaluator.prototype.createExpression,
  evaluate: XPathEvaluator.prototype.evaluate,
})

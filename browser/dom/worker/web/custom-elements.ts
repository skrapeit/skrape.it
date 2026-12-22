import type { Element, ShadowRoot } from './dom'
import { DOMException } from './events'

interface CustomElement extends Element {
  attributeChangedCallback?(name: string, previous: string | null, value: string | null): void
  connectedCallback?(): void
  disconnectedCallback?(): void
}
interface CustomConstructor {
  new(): CustomElement
  observedAttributes?: string[]
}

export function customElementRegistry(
  Element: typeof import('./dom').Element,
  ShadowRoot: typeof import('./dom').ShadowRoot,
  document: typeof import('./dom').document,
) {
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

  function constructionTarget(ctor: Function) {
    if (upgrading) {
      const existing = upgrading
      upgrading = undefined
      return existing
    }
    const tag = customTags.get(ctor)
    if (!tag) throw TypeError('Illegal constructor')
    return tag
  }

  function observedChange(el: CustomElement, key: string) {
    if (!definitions.size) return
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

  Object.defineProperties(Element.prototype, {
    shadowRoot: {
      get() {
        const root = shadows.get(this)
        return root?.mode === 'open' ? root : null
      },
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
  })

  return {
    ElementInternals, customElements, actionTarget,
    constructionTarget, observedChange, visitCustom,
    get active() { return definitions.size > 0 },
    get: customElements.get,
  }
}

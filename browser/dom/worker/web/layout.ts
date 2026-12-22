import { Element, document, dom } from './dom'
import { DOMException } from './events'
import { queueMeasurement } from './timers'

// Expose the link relations the host actually loads. An unsupported hint
// (prefetch, preload, etc.) must leave a page's own loader in control.
function tokenList(element: Element, attribute: 'class' | 'rel') {
  const tokens = () => new Set((element.getAttribute(attribute) ?? '').split(/\s+/).filter(Boolean))
  const save = (items: Set<string>) => {
    if (items.size || element.hasAttribute(attribute)) element.setAttribute(attribute, [...items].join(' '))
  }
  const api = {
    contains: (value: string) => tokens().has(value),
    add: (...values: string[]) => save(new Set([...tokens(), ...values])),
    remove: (...values: string[]) => save(new Set([...tokens()].filter(t => !values.includes(t)))),
    toggle(value: string, on: boolean = !api.contains(value)): boolean {
      if (on !== api.contains(value)) on ? api.add(value) : api.remove(value)
      return on
    },
    replace(from: string, to: string) {
      if (!api.contains(from)) return false
      save(new Set([...tokens()].map(t => t === from ? to : t)))
      return true
    },
    supports(value: string) {
      if (attribute === 'class') throw TypeError('Class names have no supported tokens')
      return element.tagName === 'LINK' && value.toLowerCase() === 'stylesheet'
    },
    [Symbol.iterator]: () => tokens()[Symbol.iterator](),
  }
  return api
}

Object.defineProperties(Element.prototype, {
  classList: {
    get() { return tokenList(this, 'class') },
  },
  relList: {
    get() {
      if (this.tagName === 'LINK' || this.tagName === 'A' || this.tagName === 'AREA') return tokenList(this, 'rel')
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
      const getPropertyValue = (key: string) => dom('inlineStyle', this._i, key)
      const setProperty = (k: string, v: string) => {
        if (
          /^(?:min-|max-)?(?:width|height)$/.test(k) &&
          /^-\d*(?:\.\d+)?(?:px|%|em|rem)$/.test(v) &&
          parseFloat(v) < 0
        )
          return
        // Keep attribute callbacks and mutation records in the page realm.
        const change = dom('editStyle', this._i, k, v ?? '')
        if (change) this.setAttribute('style', change.slice(1))
      }
      return new Proxy(
        {
          setProperty,
          removeProperty: (k: string) => setProperty(k, ''),
          getPropertyValue,
        },
        {
          get: (obj, k) => {
            if (k === 'cssText') return this.getAttribute('style') || ''
            return Reflect.get(obj, k) ?? (typeof k === 'string' ? getPropertyValue(css(k)) : undefined)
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
// The host computes boxes in document coordinates and invalidates them on DOM writes.
export class DOMRect {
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
// The host returns one compact record for all related CSSOM measurements.
function box(el: Element) {
  const raw = dom('box', el._i)
  if (!raw) return null
  const [x, y, width, height, clientWidth, clientHeight, contentWidth, contentHeight, left, top, fixed] =
    raw.split(',').map(Number)
  return {
    x, y, width, height, clientWidth, clientHeight, contentWidth, contentHeight, left, top, fixed,
    rect: new DOMRect(x - (fixed ? 0 : scrollX), y - (fixed ? 0 : scrollY), width, height),
  }
}

type Alignment = 'start' | 'center' | 'end' | 'nearest'
type ScrollOptions = { block?: Alignment; inline?: Alignment; behavior?: 'auto' | 'instant' | 'smooth' }

for (const key of ['scrollTop', 'scrollLeft'] as const) {
  const values = new WeakMap<Element, number>()
  const vertical = key === 'scrollTop'
  Object.defineProperty(Element.prototype, key, {
    get() {
      if (this === document.scrollingElement) return vertical ? scrollY : scrollX
      return values.get(this) ?? 0
    },
    set(value) {
      const number = Number(value)
      const offset = Number.isFinite(number) ? number : 0
      if (this !== document.scrollingElement) values.set(this, offset)
      else if (vertical) scrollTo(scrollX, offset)
      else scrollTo(offset, scrollY)
    },
  })
}

function scrollDelta(start: number, size: number, viewport: number, alignment: Alignment) {
  const end = start + size - viewport
  switch (alignment) {
    case 'start': return start
    case 'center': return (start + end) / 2
    case 'end': return end
    case 'nearest':
      // Visible boxes and oversized boxes spanning both edges stay put.
      if (start < 0 && end < 0) return Math.max(start, end)
      if (start > 0 && end > 0) return Math.min(start, end)
      return 0
    default: throw TypeError('Invalid scroll alignment')
  }
}

Object.defineProperty(Element.prototype, 'scrollHeight', {
  get() { return Math.round(Number(dom('scrollHeight', this._i))) },
})

const measurements = {
  clientWidth: 'clientWidth', clientHeight: 'clientHeight',
  offsetWidth: 'width', offsetHeight: 'height', offsetTop: 'y', offsetLeft: 'x',
  scrollWidth: 'clientWidth',
} as const
for (const [name, field] of Object.entries(measurements)) {
  Object.defineProperty(Element.prototype, name, {
    get(this: Element) {
      return Math.round(box(this)?.[field] ?? 0)
    },
  })
}
Object.assign(Element.prototype, {
  scrollIntoView(this: Element, options: boolean | ScrollOptions = true) {
    const { block = 'start', inline = 'nearest', behavior = 'auto' } =
      typeof options === 'boolean' ? { block: options ? 'start' : 'end' } as const : options ?? {}
    if (!['auto', 'instant', 'smooth'].includes(behavior)) throw TypeError('Invalid scroll behavior')
    const current = box(this)
    if (!current || current.fixed) return
    const { left, top, width, height } = current.rect
    const dx = scrollDelta(left, width, innerWidth, inline)
    const dy = scrollDelta(top, height, innerHeight, block)
    if (!dx && !dy) return
    const root = document.body
    const body = root && box(root)
    const right = Math.max(current.x + width, body ? body.x + body.width : 0)
    const bottom = Math.max(current.y + height, body ? body.y + body.height : 0)
    scrollTo(
      dx ? Math.min(scrollX + dx, right - innerWidth) : scrollX,
      dy ? Math.min(scrollY + dy, bottom - innerHeight) : scrollY,
    )
  },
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
})
abstract class ElementObserver {
  #pending = new Set<Element>()
  #watched = new Set<Element>()
  #cancel: (() => void) | null = null
  protected abstract deliver(): void
  #cancelDelivery() {
    this.#cancel?.()
    this.#cancel = null
  }
  protected targets() {
    this.#cancelDelivery()
    const targets = this.#pending
    this.#pending = new Set<Element>()
    return targets
  }
  observe(target: Element) {
    if (!(target instanceof Element)) throw TypeError('Element required')
    if (this.#watched.has(target)) return
    this.#cancel ??= queueMeasurement(() => {
      this.#cancel = null
      if (this.#pending.size) this.deliver()
    })
    this.#watched.add(target)
    this.#pending.add(target)
  }
  unobserve(target: Element) {
    this.#pending.delete(target)
    this.#watched.delete(target)
    if (!this.#pending.size) this.#cancelDelivery()
  }
  disconnect() {
    this.#watched.clear()
    this.#pending.clear()
    this.#cancelDelivery()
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
    case 'display': return /^(none|block|inline|inline-block|flex|grid)$/.test(token) || variable.test(token)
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

const sheets = new WeakMap<Element, CSSStyleSheet>()
Object.defineProperty(Element.prototype, 'sheet', {
  get() {
    if (this.tagName !== 'STYLE') return
    if (!this.isConnected) return null
    if (!sheets.has(this)) sheets.set(this, new CSSStyleSheet(this))
    return sheets.get(this)
  },
})
class CSSStyleSheet {
  readonly #element: Element
  constructor(readonly ownerNode: Element | null = null) {
    this.#element = ownerNode ?? document.createElement('style')
  }
  get cssRules() {
    const rules = dom('sheetRules', this.#element._i)
    return rules ? rules.split('\0').map(cssText => ({ cssText })) : []
  }
  insertRule(rule: string, index = 0) {
    const error = dom('insertRule', this.#element._i, index >>> 0, rule)
    if (error) throw new DOMException('Cannot insert rule', error)
    return index >>> 0
  }
  deleteRule(index: number) {
    const error = dom('deleteRule', this.#element._i, index >>> 0)
    if (error) throw new DOMException('Cannot delete rule', error)
  }
  replaceSync(text: string) {
    if (this.ownerNode) throw new DOMException('Not a constructed sheet', 'NotAllowedError')
    this.#element.textContent = text
  }
  async replace(text: string) {
    this.replaceSync(text)
    return this
  }
}

function getComputedStyle(el: Element, pseudo?: string | null) {
  if (!(el instanceof Element)) throw TypeError('Expected an element')
  const target = pseudo ? String(pseudo).toLowerCase().replace(/^::?/, '') : ''
  const getPropertyValue = (key: string) =>
    dom('computed', el._i, key.startsWith('--') ? key : key.toLowerCase(), target)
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
Object.assign(window, { CSSStyleSheet, CSS: { supports, escape: escapeIdentifier }, IntersectionObserver, ResizeObserver, DOMRect, getComputedStyle })

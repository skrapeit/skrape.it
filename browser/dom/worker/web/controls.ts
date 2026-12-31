import { Element, document, dom, element } from './dom'
import { call } from './bridge'
import { DOMException, Event, KeyboardEvent } from './events'
import { Blob } from './network'
import { location, maxPairs, URL, URLSearchParams } from './url'

for (const type of ['input', 'change', 'keydown', 'keypress', 'keyup', 'click', 'dblclick', 'submit', 'focus', 'blur']) {
  Reflect.set(Element.prototype, 'on' + type, null)
}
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
    if (success && (this.tagName === 'BUTTON' || this.tagName === 'INPUT') && this.form?.tagName === 'FORM') {
      const type = this.type.toLowerCase()
      if (type === 'reset') this.form.reset()
      else if (type === 'submit' || (!type && this.tagName === 'BUTTON')) submit(this.form, this)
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
})
const selected = new WeakMap<Element, Element | null>()
const fields = new WeakMap<Element, string>()
const checked = new WeakMap<Element, boolean>()

function enabled(option: Element) {
  return !option.disabled && !option.closest('optgroup[disabled]')
}

function selectedIndex(select: Element, options: Element[]) {
  if (selected.has(select)) return options.indexOf(selected.get(select)!)
  if (select.hasAttribute('multiple')) return options.findIndex(option => option.hasAttribute('selected'))
  for (let i = options.length - 1; i >= 0; i--) if (options[i].hasAttribute('selected')) return i
  return Number(select.getAttribute('size')) > 1 ? -1 : options.findIndex(enabled)
}

// No file picker or access to the host filesystem in an isolated page.
class FileList {
  constructor() { throw TypeError('Illegal constructor') }
  get length() { return 0 }
  item() { return null }
  [Symbol.iterator]() { return [][Symbol.iterator]() }
}
const files = new WeakMap<Element, FileList>()

function addOption(this: Element, option: Element, before?: number | Element | null) {
  if (!(option instanceof Element) || !['OPTION', 'OPTGROUP'].includes(option.tagName)) {
    throw TypeError('Expected option or optgroup')
  }
  const reference = typeof before === 'number' ? this.querySelectorAll('option')[before] : before
  if (reference && (reference === this || !this.contains(reference))) {
    throw new DOMException('Not in this select', 'NotFoundError')
  }
  if (option.contains(this)) throw new DOMException('Cannot add ancestor', 'HierarchyRequestError')
  if (reference) reference.parentNode!.insertBefore(option, reference)
  else this.appendChild(option)
}

// The CLI can opt in to an Enter bound to the exact control filled in this document.
let filled: { ticket: string, element: Element, form: Element | null, id: string } | undefined

// A user edit updates the native control before listeners run, bypassing page-defined setters.
function fillControl(el: Element, value: string) {
  if (!el.matches('input,textarea') || el.disabled || el.hasAttribute('readonly') ||
      /^(checkbox|radio|hidden|file|button|submit)$/i.test(el.type)) throw Error('non-text target')
  el.focus()
  fields.set(el, value)
  el.dispatchEvent(new Event('input', { bubbles: true, composed: true }))
  el.dispatchEvent(new Event('change', { bubbles: true }))
}

Object.assign(window, { FileList, fillControl })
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
  files: {
    get() {
      if (this.tagName !== 'INPUT') return
      if (this.type.toLowerCase() !== 'file') return null
      if (!files.has(this)) files.set(this, Object.create(FileList.prototype))
      return files.get(this)
    },
  },
  add: {
    get() {
      if (this.tagName === 'SELECT') return addOption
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
      return list && selectedIndex(this, list)
    },
    set(i) {
      if (this.options) selected.set(this, this.options[Number(i)] ?? null)
    },
  },
  selected: {
    get() {
      const s = this.closest('select')
      if (!s || (s.multiple && !selected.has(s))) return this.hasAttribute('selected')
      return s.options[s.selectedIndex] === this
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
for (const key of ['name', 'media', 'type', 'rel', 'target', 'lang', 'dir', 'alt', 'title', 'htmlFor', 'crossOrigin', 'integrity', 'nonce']) {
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
Object.defineProperty(Element.prototype, 'form', {
  get(this: Element) {
    const id = this.getAttribute('form')
    if (id === null) return this.parentElement?.closest('form') ?? null
    const owner = element(dom('id', this.getRootNode()._i, id))
    return owner?.tagName === 'FORM' ? owner : null
  },
})

function isSubmitter(el: Element) {
  return el.tagName === 'BUTTON' ? !/^(button|reset)$/i.test(el.type)
    : el.tagName === 'INPUT' && /^(submit|image)$/i.test(el.type)
}

function excluded(field: Element, legends: Map<Element, Element | undefined>) {
  if (field.disabled) return true
  const selector = 'datalist,fieldset[disabled]'
  for (let group = field.closest(selector); group; group = group.parentElement?.closest(selector) ?? null) {
    if (group.tagName === 'DATALIST') return true
    // Only the first legend is exempt. Scan a disabled fieldset's children once per snapshot.
    if (!legends.has(group)) legends.set(group, group.children.find(child => child.tagName === 'LEGEND'))
    if (!legends.get(group)?.contains(field)) return true
  }
  return false
}

// A single pass in tree order also includes controls associated by form="id".
function* controls(form: Element, submitter?: Element | null): IterableIterator<[string, string]> {
  const legends = new Map<Element, Element | undefined>()
  const root = form.id ? form.getRootNode() as Element : form
  for (const field of root.querySelectorAll('input,select[name],textarea[name],button[name]')) {
    if (field.form !== form || excluded(field, legends)) continue
    const name = field.getAttribute('name')
    if (field === submitter && field.tagName === 'INPUT' && field.type.toLowerCase() === 'image') {
      const prefix = name ? name + '.' : ''
      yield [prefix + 'x', '0']
      yield [prefix + 'y', '0']
      continue
    }
    if (!name) continue
    if (field === submitter) {
      yield [name, field.value]
    } else if (field.tagName === 'BUTTON') {
      continue
    } else if (field.tagName === 'SELECT') {
      const options = field.querySelectorAll('option')
      if (field.hasAttribute('multiple') && !selected.has(field)) {
        for (const option of options) if (option.hasAttribute('selected') && enabled(option)) yield [name, option.value]
      } else {
        const option = options[selectedIndex(field, options)]
        if (option && enabled(option)) yield [name, option.value]
      }
    } else if (field.tagName === 'INPUT' && /^(checkbox|radio)$/i.test(field.type)) {
      if (field.checked) yield [name, fields.get(field) ?? field.getAttribute('value') ?? 'on']
    } else if (field.tagName !== 'INPUT' || !/^(button|submit|reset|image|file)$/i.test(field.type)) {
      yield [name, field.value]
    }
  }
}

class FormData {
  readonly #params: URLSearchParams
  constructor(form?: Element, submitter: Element | null = null) {
    if (form === undefined) {
      this.#params = new URLSearchParams()
      return
    }
    if (!(form instanceof Element) || form.tagName !== 'FORM') throw TypeError('Expected form')
    if (submitter !== null) {
      if (!(submitter instanceof Element) || !isSubmitter(submitter)) throw TypeError('Expected submit button')
      if (submitter.form !== form) throw new DOMException('Submitter belongs to another form', 'NotFoundError')
    }
    this.#params = new URLSearchParams(controls(form, submitter))
  }
  get [Symbol.toStringTag]() { return 'FormData' }
  get(name: string) { return this.#params.get(String(name)) }
  getAll(name: string) { return this.#params.getAll(name) }
  has(name: string) { return this.#params.has(String(name)) }
  delete(name: string) { this.#params.delete(String(name)) }
  append(name: string, value: unknown) {
    if (arguments.length !== 2 || value instanceof Blob) throw TypeError('Expected a name and a text value')
    const key = String(name), text = String(value)
    if (this.#params.size >= maxPairs) throw RangeError('FormData entry limit')
    this.#params.append(key, text)
  }
  set(name: string, value: unknown) {
    if (arguments.length !== 2 || value instanceof Blob) throw TypeError('Expected a name and a text value')
    const key = String(name), text = String(value)
    if (this.#params.size >= maxPairs && !this.#params.has(key)) throw RangeError('FormData entry limit')
    this.#params.set(key, text)
  }
  keys() { return this.#params.keys() }
  values() { return this.#params.values() }
  entries() { return this.#params.entries() }
  [Symbol.iterator]() { return this.entries() }
  forEach(fn: (value: string, key: string, form: FormData) => void, receiver?: unknown) {
    for (const [key, value] of this) fn.call(receiver, value, key, this)
  }
}

function submit(form: Element, submitter?: Element) {
  const event = new Event('submit', { bubbles: true, cancelable: true })
  Object.assign(event, { submitter: submitter ?? null })
  if (!form.dispatchEvent(event)) return
  if ((form.getAttribute('method') || 'get').toLowerCase() !== 'get') throw Error('unsupported form method')

  const target = new URL(form.getAttribute('action') || location.href, document.baseURI)
  const params = new URLSearchParams()
  for (const [name, value] of controls(form, submitter)) params.append(name, value.replace(/\r\n?|\n/g, '\r\n'))
  target.search = params.toString()
  call('navigate', target.href, 'form')
}

function pressEnter() {
  dispatchEnter()
}

function dispatchEnter(checkTarget?: () => void) {
  checkTarget?.()
  const el = document.activeElement ?? document.body
  if (!el) throw Error('missing target')
  const key = (type: string) => el.dispatchEvent(new KeyboardEvent(type, {
    bubbles: true, cancelable: true, composed: true, key: 'Enter', code: 'Enter', keyCode: 13,
  }))
  if (key('keydown')) {
    checkTarget?.()
    if (key('keypress') && el.tagName !== 'TEXTAREA' && el.form) {
      checkTarget?.()
      submit(el.form)
    }
  }
  key('keyup')
}

// Each host fill gets a fresh ticket. Page calls to fillControl cannot grant Enter on another node.
Object.defineProperties(window, {
  fillForEnter: {
    value(ticket: string, id: string, value: string) {
      const elements = document.querySelectorAll('#' + id)
      if (elements.length !== 1) throw Error('missing target')
      const element = elements[0]
      const target = { ticket, element, form: element.form, id }
      filled = undefined
      fillControl(element, value)
      filled = target
    },
  },
  enterControl: {
    value(ticket: string) {
      const target = filled
      filled = undefined
      dispatchEnter(() => {
        const el = document.activeElement
        if (!target || ticket !== target.ticket || !el || target.element !== el || !el.isConnected ||
            el.disabled || target.form !== el.form || target.id !== el.getAttribute('id')) {
          throw Error('stale fill target')
        }
      })
    },
  },
})

Object.assign(window, { FormData, pressEnter })

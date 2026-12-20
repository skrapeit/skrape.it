import { Element, document } from './dom'
import { call } from './bridge'
import { Event, KeyboardEvent } from './events'
import { location, URL, URLSearchParams } from './url'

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
// A user edit updates the native control before listeners run, bypassing page-defined setters.
Object.assign(window, {
  fillControl(el: Element, value: string) {
    if (!el.matches('input,textarea') || el.disabled || el.hasAttribute('readonly') ||
        /^(checkbox|radio|hidden|file|button|submit)$/i.test(el.type)) throw Error('non-text target')
    el.focus()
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
  get() {
    const id = this.getAttribute('form')
    if (id) return document.getElementById(id)
    for (let p = this.parentElement; p; p = p.parentElement) if (p.tagName === 'FORM') return p
    return null
  },
})

function submit(form: Element, submitter?: Element) {
  const event = new Event('submit', { bubbles: true, cancelable: true })
  Object.assign(event, { submitter: submitter ?? null })
  if (!form.dispatchEvent(event)) return
  if ((form.getAttribute('method') || 'get').toLowerCase() !== 'get') throw Error('unsupported form method')

  const target = new URL(form.getAttribute('action') || location.href, document.baseURI)
  const params = new URLSearchParams()
  for (const field of document.querySelectorAll('input[name],select[name],textarea[name],button[name]')) {
    const name = field.getAttribute('name')
    if (!name || field.disabled || field.form !== form) continue
    if (field === submitter) {
      params.append(name, field.value)
    } else if (field.tagName === 'BUTTON') {
      continue
    } else if (field.tagName === 'SELECT') {
      for (const option of field.querySelectorAll('option')) {
        if (option.selected && !option.disabled && !option.closest('optgroup[disabled]')) params.append(name, option.value)
      }
    } else if (field.tagName === 'INPUT' && /^(checkbox|radio)$/i.test(field.type)) {
      if (field.checked) params.append(name, field.getAttribute('value') ?? 'on')
    } else if (!/^(button|submit|reset|image|file)$/i.test(field.type)) {
      params.append(name, field.value.replace(/\r\n?|\n/g, '\r\n'))
    }
  }
  target.search = params.toString()
  call('navigate', target.href, 'form')
}

function pressEnter() {
  const el = document.activeElement ?? document.body
  if (!el) throw Error('missing target')
  const key = (type: string) => el.dispatchEvent(new KeyboardEvent(type, {
    bubbles: true, cancelable: true, composed: true, key: 'Enter', code: 'Enter', keyCode: 13,
  }))
  if (key('keydown') && key('keypress') && el.tagName !== 'TEXTAREA' && el.form) submit(el.form)
  key('keyup')
}

Object.assign(window, { pressEnter })

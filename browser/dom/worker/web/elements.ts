import { Element, Text, Comment, document, dom, element } from './dom'
import { call } from './bridge'
import { URL, location } from './url'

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
  Template: ['TEMPLATE'],
  Dialog: ['DIALOG'],
  Details: ['DETAILS'],
  Media: ['AUDIO', 'VIDEO'],
  Span: ['SPAN'],
}
for (const [name, tags] of Object.entries(types)) {
  window[`HTML${name}Element`] = class extends Element {
    static [Symbol.hasInstance](node: unknown) {
      return node instanceof Element && tags.includes(node.tagName)
    }
  }
}

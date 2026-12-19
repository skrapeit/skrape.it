import { call } from './bridge'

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

function utf8Width(char: string) {
  const code = char.codePointAt(0)!
  return code < 128 ? 1 : code < 2048 ? 2 : code < 65536 ? 3 : 4
}

// The bridge uses strings. Encode each byte as one code unit for a lossless round trip.
class TextEncoder {
  readonly encoding = 'utf-8'
  encode(value = '') {
    return byteArray(call('encode', String(value)))
  }
  encodeInto(value: string, target: Uint8Array) {
    if (!(target instanceof Uint8Array)) throw TypeError('Expected a Uint8Array')
    const text = String(value)
    let read = text.length
    if (target.length < 3 * text.length) {
      // Never split a UTF-8 sequence or count half of a surrogate pair.
      let size = 0
      read = 0
      for (const char of text) {
        size += utf8Width(char)
        if (size > target.length) break
        read += char.length
      }
    }
    const raw = call('encode', text.slice(0, read))
    for (let i = 0; i < raw.length; i++) target[i] = raw.charCodeAt(i)
    return { read, written: raw.length }
  }
}

// Retain only a valid prefix of an incomplete UTF-8 scalar, at most three bytes.
function utf8Tail(data: string) {
  let i = data.length - 1
  while (i >= 0 && i >= data.length - 3 && (data.charCodeAt(i) & 0xc0) === 0x80) i--
  if (i < 0) return ''
  const lead = data.charCodeAt(i), next = data.charCodeAt(i + 1)
  if (lead < 0xc2 || lead > 0xf4 || data.length - i >= (lead < 0xe0 ? 2 : lead < 0xf0 ? 3 : 4)) return ''
  if ((lead === 0xe0 && next < 0xa0) || (lead === 0xed && next > 0x9f) ||
      (lead === 0xf0 && next < 0x90) || (lead === 0xf4 && next > 0x8f)) return ''
  return data.slice(i)
}

class TextDecoder {
  readonly encoding = 'utf-8'
  #tail = ''
  #started = false
  constructor(label = 'utf-8') {
    if (!/^utf-?8$/i.test(label.trim())) throw RangeError('Only UTF-8 is supported')
  }
  decode(input: ArrayBuffer | ArrayBufferView = new Uint8Array(), options: { stream?: boolean } = {}) {
    const bytes = ArrayBuffer.isView(input)
      ? new Uint8Array(input.buffer, input.byteOffset, input.byteLength)
      : new Uint8Array(input)
    let data = this.#tail
    for (let i = 0; i < bytes.length; i += 1024) data += String.fromCharCode(...bytes.subarray(i, i + 1024))
    this.#tail = options.stream ? utf8Tail(data) : ''
    if (this.#tail) data = data.slice(0, -this.#tail.length)
    const text = call('decode', data)
    const first = !this.#started
    this.#started = !!options.stream && (!first || data.length > 0)
    return first ? text.replace(/^\uFEFF/, '') : text
  }
}

function byteArray(raw: string) {
  const bytes = new Uint8Array(raw.length)
  for (let i = 0; i < bytes.length; i++) bytes[i] = raw.charCodeAt(i)
  return bytes
}

Object.assign(globalThis, { atob, btoa, TextEncoder, TextDecoder })

export { TextEncoder, TextDecoder, utf8Width }

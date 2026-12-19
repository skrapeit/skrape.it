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
class TextDecoder {
  readonly encoding = 'utf-8'
  constructor(label = 'utf-8') {
    if (!/^utf-?8$/i.test(label.trim())) throw RangeError('Only UTF-8 is supported')
  }
  decode(input: ArrayBuffer | ArrayBufferView = new Uint8Array(), options: { stream?: boolean } = {}) {
    if (options.stream) throw TypeError('Streaming decode is unsupported')
    const bytes = ArrayBuffer.isView(input)
      ? new Uint8Array(input.buffer, input.byteOffset, input.byteLength)
      : new Uint8Array(input)
    let data = ''
    for (let i = 0; i < bytes.length; i += 1024) data += String.fromCharCode(...bytes.subarray(i, i + 1024))
    return call('decode', data).replace(/^\uFEFF/, '')
  }
}

function byteArray(raw: string) {
  const bytes = new Uint8Array(raw.length)
  for (let i = 0; i < bytes.length; i++) bytes[i] = raw.charCodeAt(i)
  return bytes
}

Object.assign(globalThis, { atob, btoa, TextEncoder, TextDecoder })

export { TextEncoder, TextDecoder, utf8Width }

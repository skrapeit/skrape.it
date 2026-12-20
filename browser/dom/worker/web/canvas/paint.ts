const named = new Map(Object.entries({
  black: '#000000', white: '#ffffff', red: '#ff0000', green: '#008000', blue: '#0000ff',
  lime: '#00ff00', yellow: '#ffff00', cyan: '#00ffff', magenta: '#ff00ff', transparent: '#00000000',
}))
export function color(input: string) {
  const token = String(input).trim().toLowerCase()
  const value = named.get(token) ?? token
  const rgba = new Uint8ClampedArray(4)
  if (/^#(?:[\da-f]{3,4}|[\da-f]{6}|[\da-f]{8})$/.test(value)) {
    const hex = value.length <= 5 ? value.slice(1).replace(/./g, '$&$&') : value.slice(1)
    for (let i = 0; i < hex.length; i += 2) rgba[i / 2] = parseInt(hex.slice(i, i + 2), 16)
    if (hex.length === 6) rgba[3] = 255
  } else {
    const match = /^rgba?\(\s*(\d+)\s*,\s*(\d+)\s*,\s*(\d+)\s*(?:,\s*(\d*\.?\d+)\s*)?\)$/.exec(value)
    if (!match) return
    rgba.set([+match[1], +match[2], +match[3], 255 * Number(match[4] ?? 1)])
  }
  const [r, g, b, a] = rgba
  const style = a === 255
    ? '#' + [r, g, b].map(n => n.toString(16).padStart(2, '0')).join('')
    : 'rgba(' + [r, g, b, Number((a / 255).toFixed(3))].join(', ') + ')'
  return { style, rgba, word: new Uint32Array(rgba.buffer)[0] }
}

export type Brush = NonNullable<ReturnType<typeof color>> | CanvasGradient
type Transform = { a: number; b: number; c: number; d: number; e: number; f: number }

export class CanvasGradient {
  readonly #stops: { offset: number; rgba: Uint8ClampedArray }[] = []
  constructor(private readonly x0: number, private readonly y0: number,
              private readonly x1: number, private readonly y1: number) {
    if (![x0, y0, x1, y1].every(Number.isFinite)) throw TypeError('Invalid gradient coordinates')
  }
  get style() { return this }
  addColorStop(offset: number, input: string) {
    if (!(offset >= 0 && offset <= 1)) throw RangeError('Invalid color stop')
    const value = color(input)
    if (!value) throw SyntaxError('Unsupported stop color')
    if (this.#stops.length >= 256) throw RangeError('Gradient stop limit exceeded')
    this.#stops.push({ offset: Number(offset), rgba: value.rgba })
    this.#stops.sort((a, b) => a.offset - b.offset)
  }

  // Project device pixel centers into gradient coordinates at paint time.
  sampler(t: Transform) {
    const stops = this.#stops, last = stops.length - 1
    const dx = this.x1 - this.x0, dy = this.y1 - this.y0
    const length2 = dx * dx + dy * dy, det = t.a * t.d - t.b * t.c
    if (last < 0 || !length2 || !det) return
    const x = (t.d * dx - t.b * dy) / (det * length2)
    const y = (t.a * dy - t.c * dx) / (det * length2)
    const start = x * (0.5 - t.e) + y * (0.5 - t.f) - (this.x0 * dx + this.y0 * dy) / length2
    const rgba = new Uint8ClampedArray(4)
    return (column: number, row: number) => {
      const pos = start + x * column + y * row
      if (pos < stops[0].offset) return stops[0].rgba
      if (pos >= stops[last].offset) return stops[last].rgba
      let lo = 0, hi = last
      while (hi > lo + 1) {
        const mid = (hi + lo) >>> 1
        if (stops[mid].offset <= pos) lo = mid
        else hi = mid
      }
      const a = stops[lo], b = stops[hi]
      const f = (pos - a.offset) / (b.offset - a.offset)
      for (let c = 0; c < 4; c++) rgba[c] = a.rgba[c] + (b.rgba[c] - a.rgba[c]) * f
      return rgba
    }
  }
}

// Source-over with unpremultiplied RGBA storage. Skip transparent pixels entirely.
export function blend(dst: Uint8ClampedArray, i: number, src: Uint8ClampedArray, j: number, alpha: number) {
  if (!alpha) return
  const behind = dst[i + 3] * (1 - alpha) / 255
  const opacity = alpha + behind
  for (let c = 0; c < 3; c++) dst[i + c] = (src[j + c] * alpha + dst[i + c] * behind) / opacity
  dst[i + 3] = 255 * opacity
}

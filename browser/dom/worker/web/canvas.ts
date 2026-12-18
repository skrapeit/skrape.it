import { Path, Raster, pixelRect, type Point, type Rect } from './canvas/path'
import { alignments, baselines, defaultFont, drawText, measure, parseFont, type Alignment, type Baseline } from './canvas/text'

// Pixels stay in the page realm. Only the element's attributes cross the DOM bridge.
type CanvasSurface = { readonly width: number; readonly height: number }

const maxPixels = 4 * 1024 * 1024
function sizeError(): never {
  throw Object.assign(new Error('Invalid image size'), { name: 'IndexSizeError' })
}

class ImageData {
  readonly data: Uint8ClampedArray
  readonly width: number
  readonly height: number
  readonly colorSpace = 'srgb'
  constructor(input: Uint8ClampedArray | number, size: number, rows?: number) {
    const supplied = input instanceof Uint8ClampedArray
    const width = (supplied ? size : input) >>> 0
    const height = supplied
      ? rows === undefined ? input.length / (4 * width) : rows >>> 0
      : size >>> 0
    if (!width || !height || !Number.isInteger(height)) sizeError()
    if (width * height > maxPixels) throw RangeError('Canvas pixel limit exceeded')
    if (supplied && input.length !== 4 * width * height) sizeError()
    this.width = width
    this.height = height
    this.data = supplied ? input : new Uint8ClampedArray(width * height * 4)
  }
}

// Integer rectangles with negative extents grow in the opposite direction.
function rect(x: number, y: number, w: number, h: number) {
  x |= 0
  y |= 0
  w |= 0
  h |= 0
  return { x: w < 0 ? x + w : x, y: h < 0 ? y + h : y, w: Math.abs(w), h: Math.abs(h) }
}
function copy(source: ImageData, target: CanvasSurface, dx: number, dy: number,
              region = rect(0, 0, source.width, source.height)) {
  const { width, height } = target
  const left = Math.max(0, region.x, -dx)
  const top = Math.max(0, region.y, -dy)
  const right = Math.min(source.width, region.x + region.w, width - dx)
  const bottom = Math.min(source.height, region.y + region.h, height - dy)
  if (left >= right || top >= bottom) return

  // Clip first. An empty write must not allocate a canvas backing store.
  const image = target instanceof ImageData ? target : new ImageData(width, height)
  if (source.width === width && right - left === width) {
    image.data.set(source.data.subarray(4 * top * width, 4 * bottom * width), 4 * (top + dy) * width)
  } else {
    const bytes = 4 * (right - left)
    for (let row = top; row < bottom; row++) {
      const start = 4 * (row * source.width + left)
      image.data.set(source.data.subarray(start, start + bytes), 4 * ((row + dy) * width + left + dx))
    }
  }
  return image
}

const named = new Map(Object.entries({
  black: '#000000', white: '#ffffff', red: '#ff0000', green: '#008000', blue: '#0000ff',
  lime: '#00ff00', yellow: '#ffff00', cyan: '#00ffff', magenta: '#ff00ff', transparent: '#00000000',
}))
function color(input: string) {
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

function intersect(a: Rect, b: Rect): Rect {
  const x = Math.max(a.x, b.x), y = Math.max(a.y, b.y)
  const w = Math.max(0, Math.min(a.x + a.w, b.x + b.w) - x)
  const h = Math.max(0, Math.min(a.y + a.h, b.y + b.h) - y)
  return { x, y, w, h }
}

const identity = { a: 1, b: 0, c: 0, d: 1, e: 0, f: 0 }
const black = color('black')!
const initial = {
  fill: black, stroke: black, alpha: 1, width: 1, dash: [] as number[],
  transform: identity, clip: undefined as Rect | undefined,
  font: defaultFont, align: 'start' as Alignment, baseline: 'alphabetic' as Baseline,
}

export class CanvasRenderingContext2D {
  readonly canvas: CanvasSurface
  #image?: ImageData
  #pixels?: Uint32Array
  #state = { ...initial }
  #saved: (typeof initial)[] = []
  #path = new Path()

  constructor(canvas: CanvasSurface) { this.canvas = canvas }
  get fillStyle() { return this.#state.fill.style }
  set fillStyle(value: string) { this.#state.fill = color(value) ?? this.#state.fill }
  get globalAlpha() { return this.#state.alpha }
  set globalAlpha(value: number) {
    if (value >= 0 && value <= 1) this.#state.alpha = Number(value)
  }
  save() { this.#saved.push({ ...this.#state }) }
  restore() { this.#state = this.#saved.pop() ?? this.#state }
  reset() {
    this.#image = this.#pixels = undefined
    this.#saved.length = 0
    this.#state = { ...initial }
    this.beginPath()
  }
  resetTransform() { this.#state.transform = identity }
  setTransform(a: number, b: number, c: number, d: number, e: number, f: number) {
    if ([a, b, c, d, e, f].every(Number.isFinite)) this.#state.transform = { a, b, c, d, e, f }
  }
  transform(a: number, b: number, c: number, d: number, e: number, f: number) {
    const t = this.#state.transform
    this.setTransform(t.a * a + t.c * b, t.b * a + t.d * b, t.a * c + t.c * d, t.b * c + t.d * d,
      t.a * e + t.c * f + t.e, t.b * e + t.d * f + t.f)
  }
  translate(x: number, y: number) { this.transform(1, 0, 0, 1, x, y) }
  scale(x: number, y: number) { this.transform(x, 0, 0, y, 0, 0) }
  rotate(angle: number) {
    const quarter = angle / (Math.PI / 2)
    const exact = Number.isInteger(quarter)
    const cos = exact ? Math.round(Math.cos(angle)) : Math.cos(angle)
    const sin = exact ? Math.round(Math.sin(angle)) : Math.sin(angle)
    this.transform(cos, sin, -sin, cos, 0, 0)
  }
  #point(x: number, y: number) {
    const t = this.#state.transform
    return { x: t.a * x + t.c * y + t.e, y: t.b * x + t.d * y + t.f }
  }
  #rect(path: Path, x: number, y: number, w: number, h: number) {
    if (!Number.isFinite(x + y + w + h)) return
    path.move(this.#point(x, y))
    path.line(this.#point(x + w, y))
    path.line(this.#point(x + w, y + h))
    path.line(this.#point(x, y + h))
    path.close()
  }
  beginPath() { this.#path = new Path() }
  closePath() { this.#path.close() }
  moveTo(x: number, y: number) {
    if (Number.isFinite(x + y)) this.#path.move(this.#point(x, y))
  }
  lineTo(x: number, y: number) { this.#path.line(this.#point(x, y)) }
  rect(x: number, y: number, w: number, h: number) { this.#rect(this.#path, x, y, w, h) }
  bezierCurveTo(x1: number, y1: number, x2: number, y2: number, x: number, y: number) {
    if (!Number.isFinite(x1 + y1 + x2 + y2 + x + y)) return
    this.#path.cubic(this.#point(x1, y1), this.#point(x2, y2), this.#point(x, y))
  }
  quadraticCurveTo(cx: number, cy: number, x: number, y: number) {
    if (!Number.isFinite(cx + cy + x + y)) return
    const control = this.#point(cx, cy), end = this.#point(x, y)
    const cubic = (p: Point) => ({ x: (p.x + 2 * control.x) / 3, y: (p.y + 2 * control.y) / 3 })
    this.#path.cubic(cubic(this.#path.current ?? control), cubic(end), end)
  }
  arc(x: number, y: number, radius: number, start: number, end: number, anticlockwise = false) {
    if (!Number.isFinite(x + y + radius + start + end)) return
    if (radius < 0) sizeError()
    const turn = 2 * Math.PI, direction = anticlockwise ? -1 : 1
    const delta = direction * (end - start)
    const sweep = direction * (delta >= turn ? turn : (delta % turn + turn) % turn)
    const count = Math.min(128, Math.max(1, Math.ceil(Math.abs(sweep) * Math.sqrt(radius + 1))))
    for (let i = 0; i <= count; i++) {
      const angle = start + sweep * i / count
      this.lineTo(x + radius * Math.cos(angle), y + radius * Math.sin(angle))
    }
  }
  clip() {
    const area = this.#path.empty ? rect(0, 0, 0, 0) : this.#path.rectangle()
    if (!area) throw TypeError('Only rectangular clips are supported')
    this.#state.clip = this.#state.clip ? intersect(this.#state.clip, area) : area
  }
  #raster() {
    const { width, height } = this.#image ?? this.canvas
    if (width * height > maxPixels) throw RangeError('Canvas pixel limit exceeded')
    const bounds = { x: 0, y: 0, w: width, h: height }
    return new Raster(this.#state.clip ? intersect(this.#state.clip, bounds) : bounds)
  }
  fill(rule = 'nonzero') {
    if (rule !== 'nonzero' && rule !== 'evenodd') throw TypeError('Unknown fill rule')
    this.#fill(this.#path, rule === 'evenodd', false)
  }
  #fill(path: Path, evenOdd: boolean, clear: boolean) {
    if (path.empty) return
    const area = path.rectangle()
    if (area) return this.#paint(area, clear)
    const raster = this.#raster()
    path.fill(raster)
    raster.paint(evenOdd, region => this.#paint(region, clear))
  }
  get strokeStyle() { return this.#state.stroke.style }
  set strokeStyle(value: string) { this.#state.stroke = color(value) ?? this.#state.stroke }
  get lineWidth() { return this.#state.width }
  set lineWidth(value: number) {
    if (Number.isFinite(value) && value > 0) this.#state.width = value
  }
  getLineDash() { return this.#state.dash.slice() }
  setLineDash(input: number[]) {
    const dash = Array.from(input, Number)
    if (dash.some(n => !Number.isFinite(n) || n < 0)) return
    this.#state.dash = dash.length % 2 ? dash.concat(dash) : dash
  }
  stroke() { this.#stroke(this.#path) }
  strokeRect(x: number, y: number, w: number, h: number) {
    const path = new Path()
    this.#rect(path, x, y, w, h)
    this.#stroke(path)
  }
  #stroke(path: Path) {
    const { transform: t, width, dash } = this.#state
    const scale = Math.sqrt(Math.abs(t.a * t.d - t.b * t.c))
    if (!scale || !Number.isFinite(scale) || path.empty) return
    const raster = this.#raster()
    path.stroke(raster, width * scale, dash.some(Boolean) ? dash.map(n => n * scale) : [])
    raster.paint(false, region => this.#paint(region, false, this.#state.stroke))
  }
  get font() { return this.#state.font.css }
  set font(css: string) { this.#state.font = parseFont(String(css)) ?? this.#state.font }
  get textAlign() { return this.#state.align }
  set textAlign(value: Alignment) {
    if (Object.hasOwn(alignments, value)) this.#state.align = value
  }
  get textBaseline() { return this.#state.baseline }
  set textBaseline(value: Baseline) {
    if (Object.hasOwn(baselines, value)) this.#state.baseline = value
  }
  measureText(text: string) {
    return measure(String(text), this.#state.font.size, this.textAlign, this.textBaseline)
  }
  fillText(text: string, x: number, y: number, maxWidth = Infinity) {
    text = String(text)
    if (text.length > 4096) throw RangeError('Canvas label limit exceeded')
    drawText(text, this.#state.font.size, x, y, maxWidth, this.measureText(text),
      (x, y, w, h) => this.fillRect(x, y, w, h))
  }
  #bitmap() {
    return this.#image ??= new ImageData(this.canvas.width, this.canvas.height)
  }
  createImageData(width: number | ImageData, height: number) {
    return width instanceof ImageData
      ? new ImageData(width.width, width.height)
      : new ImageData(Math.abs(width | 0), Math.abs(height | 0))
  }
  getImageData(x: number, y: number, w: number, h: number) {
    const area = rect(x, y, w, h)
    const result = new ImageData(area.w, area.h)
    if (this.#image) copy(this.#image, result, -area.x, -area.y)
    return result
  }
  putImageData(image: ImageData, x: number, y: number, ...dirty: number[]) {
    if (!(image instanceof ImageData) || (dirty.length && dirty.length < 4)) throw TypeError('Invalid image data')
    const region = dirty.length ? rect(dirty[0], dirty[1], dirty[2], dirty[3]) : undefined
    this.#image = copy(image, this.#image ?? this.canvas, x | 0, y | 0, region) ?? this.#image
  }
  clearRect(x: number, y: number, w: number, h: number) {
    if (this.#image) this.#paintRect(x, y, w, h, true)
  }
  fillRect(x: number, y: number, w: number, h: number) {
    this.#paintRect(x, y, w, h, false)
  }
  #paintRect(x: number, y: number, w: number, h: number, clear: boolean) {
    if (!Number.isFinite(x + y + w + h)) return
    const t = this.#state.transform
    if (t.b || t.c) {
      const path = new Path()
      this.#rect(path, x, y, w, h)
      return this.#fill(path, false, clear)
    }
    this.#paint(pixelRect(t.e + x * t.a, t.f + y * t.d, t.e + (x + w) * t.a, t.f + (y + h) * t.d), clear)
  }
  #paint(region: Rect, clear: boolean, style = this.#state.fill) {
    const area = this.#state.clip ? intersect(this.#state.clip, region) : region
    const { width, height } = this.#image ?? this.canvas
    const left = Math.max(0, area.x), top = Math.max(0, area.y)
    const right = Math.min(width, area.x + area.w), bottom = Math.min(height, area.y + area.h)
    if (left >= right || top >= bottom) return
    const { rgba, word } = style
    const alpha = rgba[3] * this.#state.alpha / 255
    if (!clear && !alpha) return
    const { data } = this.#bitmap()
    if (clear || alpha === 1) {
      const pixels = this.#pixels ??= new Uint32Array(data.buffer)
      const value = clear ? 0 : word
      if (right - left === width) {
        pixels.fill(value, top * width, bottom * width)
      } else {
        for (let row = top; row < bottom; row++) pixels.fill(value, row * width + left, row * width + right)
      }
      return
    }
    // Source-over with unpremultiplied RGBA storage.
    for (let row = top; row < bottom; row++) {
      const end = 4 * (row * width + right)
      for (let i = 4 * (row * width + left); i < end; i += 4) {
        const behind = data[i + 3] * (1 - alpha) / 255
        const opacity = alpha + behind
        for (let c = 0; c < 3; c++) data[i + c] = (rgba[c] * alpha + data[i + c] * behind) / opacity
        data[i + 3] = 255 * opacity
      }
    }
  }
}
Object.assign(globalThis, { CanvasRenderingContext2D, ImageData })

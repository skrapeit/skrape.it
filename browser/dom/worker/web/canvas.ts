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

type Rect = ReturnType<typeof rect>
function intersect(a: Rect, b: Rect): Rect {
  const x = Math.max(a.x, b.x), y = Math.max(a.y, b.y)
  const w = Math.max(0, Math.min(a.x + a.w, b.x + b.w) - x)
  const h = Math.max(0, Math.min(a.y + a.h, b.y + b.h) - y)
  return { x, y, w, h }
}

type PathRect = Rect & { winding: number }

// Compose an entire path before blending. In particular, overlapping translucent
// subpaths must only paint each covered pixel once.
function fillBands(path: PathRect[], evenOdd: boolean, paint: (area: Rect) => void) {
  const edges = Array.from(new Set(path.flatMap(r => [r.y, r.y + r.h]))).sort((a, b) => a - b)
  for (let i = 1; i < edges.length; i++) {
    const y = edges[i - 1]
    const crossings: [number, number][] = []
    for (const r of path) {
      if (y >= r.y && y < r.y + r.h) crossings.push([r.x, r.winding], [r.x + r.w, -r.winding])
    }
    crossings.sort(([a], [b]) => a - b)
    let winding = 0, left = 0
    for (const [x, delta] of crossings) {
      if (x > left && (evenOdd ? winding % 2 !== 0 : winding !== 0)) paint({ x: left, y, w: x - left, h: edges[i] - y })
      winding += delta
      left = x
    }
  }
}

const identity = { scaleX: 1, scaleY: 1, x: 0, y: 0 }
const initial = { fill: color('black')!, alpha: 1, transform: identity, clip: undefined as Rect | undefined }
export class CanvasRenderingContext2D {
  readonly canvas: CanvasSurface
  #image?: ImageData
  #state = { ...initial }
  #saved: (typeof initial)[] = []
  #path: PathRect[] = []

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
    this.#image = undefined
    this.#saved.length = 0
    this.#state = { ...initial }
    this.beginPath()
  }
  resetTransform() { this.#state.transform = identity }
  setTransform(scaleX: number, b: number, c: number, scaleY: number, x: number, y: number) {
    if (![scaleX, b, c, scaleY, x, y].every(Number.isFinite)) return
    if (b || c) throw TypeError('Only axis-aligned transforms are supported')
    this.#state.transform = { scaleX, scaleY, x, y }
  }
  #region(x: number, y: number, w: number, h: number) {
    const t = this.#state.transform
    const left = Math.round(t.x + x * t.scaleX), top = Math.round(t.y + y * t.scaleY)
    const right = Math.round(t.x + (x + w) * t.scaleX), bottom = Math.round(t.y + (y + h) * t.scaleY)
    return rect(left, top, right - left, bottom - top)
  }
  beginPath() { this.#path.length = 0 }
  rect(x: number, y: number, w: number, h: number) {
    if (!Number.isFinite(x + y + w + h)) return
    const { scaleX, scaleY } = this.#state.transform
    this.#path.push({ ...this.#region(x, y, w, h), winding: Math.sign(w * scaleX * h * scaleY) })
  }
  clip() {
    if (this.#path.length > 1) throw TypeError('Only rectangular clips are supported')
    const area = this.#path[0] ?? rect(0, 0, 0, 0)
    this.#state.clip = this.#state.clip ? intersect(this.#state.clip, area) : area
  }
  fill(rule = 'nonzero') {
    if (rule !== 'nonzero' && rule !== 'evenodd') throw TypeError('Unknown fill rule')
    if (this.#path.length === 1) this.#paint(this.#path[0], false)
    else if (this.#path.length) fillBands(this.#path, rule === 'evenodd', area => this.#paint(area, false))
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
    if (this.#image && Number.isFinite(x + y + w + h)) this.#paint(this.#region(x, y, w, h), true)
  }
  fillRect(x: number, y: number, w: number, h: number) {
    if (Number.isFinite(x + y + w + h)) this.#paint(this.#region(x, y, w, h), false)
  }
  #paint(region: Rect, clear: boolean) {
    const area = this.#state.clip ? intersect(this.#state.clip, region) : region
    const { width, height } = this.#image ?? this.canvas
    const left = Math.max(0, area.x), top = Math.max(0, area.y)
    const right = Math.min(width, area.x + area.w), bottom = Math.min(height, area.y + area.h)
    if (left >= right || top >= bottom) return
    const { rgba, word } = this.#state.fill
    const alpha = rgba[3] * this.#state.alpha / 255
    if (!clear && !alpha) return
    const { data } = this.#bitmap()
    if (clear || alpha === 1) {
      const pixels = new Uint32Array(data.buffer)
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

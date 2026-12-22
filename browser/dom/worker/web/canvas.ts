import { blend, CanvasGradient, color, type Brush } from './canvas/paint'
import { Path2D } from './canvas/svg'
import { ClipMask, Path, Raster, pixelRect, type Rect } from './canvas/path'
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

function fillRule(rule: string) {
  if (rule !== 'nonzero' && rule !== 'evenodd') throw TypeError('Unknown fill rule')
  return rule === 'evenodd'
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
  fill: black as Brush, stroke: black as Brush, alpha: 1, width: 1, dash: [] as number[],
  transform: identity, mask: undefined as ClipMask | undefined, clip: undefined as Rect | undefined,
  font: defaultFont, align: 'start' as Alignment, baseline: 'alphabetic' as Baseline,
}

export class CanvasRenderingContext2D {
  readonly canvas: CanvasSurface
  #image?: ImageData
  #pixels?: Uint32Array
  // Source-over never decreases opacity. Track one run of solid rows so layered
  // canvases can copy entire spans without a JS loop over every pixel.
  #opaque?: { top: number; bottom: number; right: number }
  #state = { ...initial }
  #saved: (typeof initial)[] = []
  #path = new Path()

  constructor(canvas: CanvasSurface) { this.canvas = canvas }
  createLinearGradient(x0: number, y0: number, x1: number, y1: number) {
    return new CanvasGradient(x0, y0, x1, y1)
  }
  get fillStyle() { return this.#state.fill.style }
  set fillStyle(value: string | CanvasGradient) {
    this.#state.fill = value instanceof CanvasGradient ? value : color(value) ?? this.#state.fill
  }
  get globalAlpha() { return this.#state.alpha }
  set globalAlpha(value: number) {
    if (value >= 0 && value <= 1) this.#state.alpha = Number(value)
  }
  save() { this.#saved.push({ ...this.#state }) }
  restore() { this.#state = this.#saved.pop() ?? this.#state }
  reset() {
    this.#image = this.#pixels = this.#opaque = undefined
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
  roundRect(x: number, y: number, w: number, h: number, radii: number | number[] = 0) {
    const values = Array.isArray(radii) ? radii : [radii]
    if (!values.length || values.length > 4 || values.some(r => r < 0)) throw RangeError('Invalid radii')
    if (!Number.isFinite(x + y + w + h) || !values.every(Number.isFinite)) return
    const [a, b = a, c = a, d = b] = values
    if (!(a || b || c || d)) return this.rect(x, y, w, h)
    const scale = Math.min(1, Math.abs(w) / Math.max(a + b, c + d), Math.abs(h) / Math.max(a + d, b + c))
    const dx = w < 0 ? -1 : 1, dy = h < 0 ? -1 : 1
    this.moveTo(x + dx * a * scale, y)
    const corner = (cx: number, cy: number, radius: number, angle: number) => {
      const r = radius * scale
      if (!r) return this.lineTo(x + dx * cx, y + dy * cy)
      const steps = Math.min(32, Math.ceil(Math.PI / 2 * Math.sqrt(r)))
      for (let i = 0; i <= steps; i++) {
        const theta = (angle + i / steps) * Math.PI / 2
        this.lineTo(x + dx * (cx + r * Math.cos(theta)), y + dy * (cy + r * Math.sin(theta)))
      }
    }
    corner(Math.abs(w) - b * scale, b * scale, b, -1)
    corner(Math.abs(w) - c * scale, Math.abs(h) - c * scale, c, 0)
    corner(d * scale, Math.abs(h) - d * scale, d, 1)
    corner(a * scale, a * scale, a, 2)
    this.closePath()
  }
  bezierCurveTo(x1: number, y1: number, x2: number, y2: number, x: number, y: number) {
    if (!Number.isFinite(x1 + y1 + x2 + y2 + x + y)) return
    this.#path.cubic(this.#point(x1, y1), this.#point(x2, y2), this.#point(x, y))
  }
  quadraticCurveTo(cx: number, cy: number, x: number, y: number) {
    if (!Number.isFinite(cx + cy + x + y)) return
    this.#path.quadratic(this.#point(cx, cy), this.#point(x, y))
  }
  arc(x: number, y: number, radius: number, start: number, end: number, anticlockwise = false) {
    if (!Number.isFinite(x + y + radius + start + end)) return
    if (radius < 0) sizeError()
    const turn = 2 * Math.PI, direction = anticlockwise ? -1 : 1
    const delta = direction * (end - start)
    const sweep = direction * (delta >= turn ? turn : (delta % turn + turn) % turn)
    // Up to 1/8 user unit of chord error before the segment cap. Avoid charging
    // the same point twice for a moveTo immediately followed by a full circle.
    const count = Math.min(128, Math.max(1, Math.ceil(Math.abs(sweep) * Math.max(4 / Math.PI, Math.sqrt(radius)))))
    const first = this.#point(x + radius * Math.cos(start), y + radius * Math.sin(start))
    const previous = this.#path.current
    if (previous?.x !== first.x || previous.y !== first.y) this.#path.line(first)
    for (let i = 1; i <= count; i++) {
      const angle = start + sweep * i / count
      this.lineTo(x + radius * Math.cos(angle), y + radius * Math.sin(angle))
    }
  }
  #resolve(path: Path2D | string) {
    return path instanceof Path2D ? path.mapped(p => this.#point(p.x, p.y)) : this.#path
  }
  clip(path: Path2D | string = 'nonzero', rule = 'nonzero') {
    const evenOdd = fillRule(typeof path === 'string' ? path : rule)
    const shape = this.#resolve(path)
    const area = shape.empty ? rect(0, 0, 0, 0) : shape.rectangle()
    if (area) {
      this.#state.clip = this.#state.clip ? intersect(this.#state.clip, area) : area
    } else {
      const raster = this.#raster()
      shape.fill(raster)
      this.#state.mask = new ClipMask(raster, evenOdd, this.#state.mask)
    }
  }
  #bounds() {
    const { width, height } = this.#image ?? this.canvas
    if (width * height > maxPixels) throw RangeError('Canvas pixel limit exceeded')
    const bounds = { x: 0, y: 0, w: width, h: height }
    return this.#state.clip ? intersect(this.#state.clip, bounds) : bounds
  }
  #raster() { return new Raster(this.#bounds()) }
  fill(path: Path2D | string = 'nonzero', rule = 'nonzero') {
    this.#fill(this.#resolve(path), fillRule(typeof path === 'string' ? path : rule), false)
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
  set strokeStyle(value: string | CanvasGradient) {
    this.#state.stroke = value instanceof CanvasGradient ? value : color(value) ?? this.#state.stroke
  }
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
  stroke(path?: Path2D) { this.#stroke(path ? this.#resolve(path) : this.#path) }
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
    this.#opaque = undefined
    this.#image = copy(image, this.#image ?? this.canvas, x | 0, y | 0, region) ?? this.#image
  }
  // Pixel-aligned canvas copies, including overlapping self-copies. Never load a URL here.
  drawImage(source: CanvasSurface & { getContext(type: string): unknown }, ...args: number[]) {
    const t = this.#state.transform
    if (t.a !== 1 || t.d !== 1 || t.b || t.c || !Number.isInteger(t.e) || !Number.isInteger(t.f)) {
      throw TypeError('Expected an integer translation')
    }
    const from = source.getContext('2d')
    if (!(from instanceof CanvasRenderingContext2D)) throw TypeError('Expected a 2D canvas')
    const image = from.#image
    if (!source.width || !source.height) sizeError()
    const [sx, sy, w, h, dx, dy, dw = w, dh = h] = args.length === 8
      ? args : [0, 0, source.width, source.height, ...args]
    if (![2, 4, 8].includes(args.length) || !args.every(Number.isSafeInteger) || w !== dw || h !== dh) {
      throw TypeError('Only unscaled canvas regions are supported')
    }
    if (!image || !w || !h || !this.globalAlpha) return
    const shiftX = dx + t.e - sx, shiftY = dy + t.f - sy
    const region = pixelRect(sx, sy, sx + w, sy + h)
    const inside = intersect(region, { x: 0, y: 0, w: image.width, h: image.height })
    inside.x += shiftX
    inside.y += shiftY
    const area = intersect(inside, this.#bounds())
    if (!area.w || !area.h) return
    const { data, width } = this.#bitmap()
    const input = from === this ? image.data.slice() : image.data
    const src = new Uint32Array(input.buffer), dst = this.#pixels ??= new Uint32Array(data.buffer)
    const alpha = this.globalAlpha
    const opaque = alpha === 1 ? from.#opaque : undefined
    const copyRows = ({ x, y, w, h }: Rect) => {
      for (let row = y; row < y + h; row++) {
        const sourceRow = row - shiftY
        const sourceX = x - shiftX
        let j = sourceRow * image.width + sourceX, i = row * width + x
        const end = j + w
        if (opaque && sourceRow >= opaque.top && sourceRow < opaque.bottom && sourceX < opaque.right) {
          const count = Math.min(w, opaque.right - sourceX)
          dst.set(src.subarray(j, j + count), i)
          j += count
          i += count
        }
        for (; j < end; i++, j++) {
          const a = input[4 * j + 3]
          if (a === 255 && alpha === 1) dst[i] = src[j]
          else if (a) blend(data, 4 * i, input, 4 * j, a * alpha / 255)
        }
      }
    }
    if (this.#state.mask) this.#state.mask.visit(area, copyRows)
    else copyRows(area)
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
    if (this.#state.mask) {
      this.#state.mask.visit(intersect(region, this.#bounds()), span => this.#write(span, clear, style))
    } else {
      this.#write(this.#state.clip ? intersect(this.#state.clip, region) : region, clear, style)
    }
  }
  #write(area: Rect, clear: boolean, style: Brush) {
    const { width, height } = this.#image ?? this.canvas
    const left = Math.max(0, area.x), top = Math.max(0, area.y)
    const right = Math.min(width, area.x + area.w), bottom = Math.min(height, area.y + area.h)
    if (left >= right || top >= bottom) return
    if (clear) {
      this.#opaque = undefined
      style = black
    }
    if (style instanceof CanvasGradient) {
      const sample = style.sampler(this.#state.transform)
      if (!sample) return
      const { data } = this.#bitmap()
      for (let row = top; row < bottom; row++) {
        for (let col = left; col < right; col++) {
          const pixel = sample(col, row)
          blend(data, 4 * (row * width + col), pixel, 0, pixel[3] * this.globalAlpha / 255)
        }
      }
      return
    }
    const { rgba, word } = style
    const alpha = rgba[3] * this.#state.alpha / 255
    if (!clear && !alpha) return
    const { data } = this.#bitmap()
    if (clear || alpha === 1) {
      const pixels = this.#pixels ??= new Uint32Array(data.buffer)
      const value = clear ? 0 : word
      if (!clear && left === 0) {
        const rows = this.#opaque
        if (!rows || right > rows.right) this.#opaque = { top, bottom, right }
        else if (right === rows.right && top <= rows.bottom && bottom >= rows.top) {
          rows.top = Math.min(rows.top, top)
          rows.bottom = Math.max(rows.bottom, bottom)
        }
      }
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
        blend(data, i, rgba, 0, alpha)
      }
    }
  }
}
Object.assign(globalThis, { CanvasGradient, CanvasRenderingContext2D, ImageData, Path2D })

// Pixels stay in the page realm. Only the element's attributes cross the DOM bridge.
type CanvasSurface = { readonly width: number; readonly height: number }
declare const CanvasRenderingContext2D: new (canvas: CanvasSurface) => { reset(): void }

;(() => {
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

  const black = color('black')!
  class CanvasRenderingContext2D {
    readonly canvas: CanvasSurface
    #image?: ImageData
    #fill = black
    #alpha = 1
    #saved: { fill: typeof black; alpha: number }[] = []

    constructor(canvas: CanvasSurface) { this.canvas = canvas }
    get fillStyle() { return this.#fill.style }
    set fillStyle(value: string) { this.#fill = color(value) ?? this.#fill }
    get globalAlpha() { return this.#alpha }
    set globalAlpha(value: number) {
      if (value >= 0 && value <= 1) this.#alpha = Number(value)
    }
    save() { this.#saved.push({ fill: this.#fill, alpha: this.#alpha }) }
    restore() {
      const state = this.#saved.pop()
      if (state) {
        this.#fill = state.fill
        this.#alpha = state.alpha
      }
    }
    reset() {
      this.#image = undefined
      this.#saved.length = 0
      this.#fill = black
      this.#alpha = 1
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
      if (this.#image) this.#paint(x, y, w, h, true)
    }
    fillRect(x: number, y: number, w: number, h: number) {
      this.#paint(x, y, w, h, false)
    }
    #paint(x: number, y: number, w: number, h: number, clear: boolean) {
      if (!Number.isFinite(x) || !Number.isFinite(y) || !Number.isFinite(w) || !Number.isFinite(h)) return
      const area = rect(x, y, w, h)
      const { width, height } = this.#image ?? this.canvas
      const left = Math.max(0, area.x), top = Math.max(0, area.y)
      const right = Math.min(width, area.x + area.w), bottom = Math.min(height, area.y + area.h)
      if (left >= right || top >= bottom) return
      const { rgba, word } = this.#fill
      const alpha = rgba[3] * this.#alpha / 255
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
})()

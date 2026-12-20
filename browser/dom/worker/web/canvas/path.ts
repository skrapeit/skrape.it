export type Point = { x: number; y: number }
export type Rect = Point & { w: number; h: number }
type Paint = (region: Rect) => void

// An edge through a pixel center includes that pixel on the left or top only.
function pixelEdge(position: number) { return Math.ceil(position - 0.5) }

export function pixelRect(x1: number, y1: number, x2: number, y2: number): Rect {
  const x = pixelEdge(x1), y = pixelEdge(y1)
  const right = pixelEdge(x2), bottom = pixelEdge(y2)
  return { x: Math.min(x, right), y: Math.min(y, bottom), w: Math.abs(right - x), h: Math.abs(bottom - y) }
}

// Paths capture device coordinates at command time, independently of save/restore.
export class Path {
  readonly #contours: Point[][] = []
  #count = 0

  #reserve() {
    if (++this.#count > 8192) throw RangeError('Canvas path limit exceeded')
  }
  get empty() { return this.#contours.length === 0 }
  fill(raster: Raster) {
    for (const points of this.#contours) raster.polygon(points)
  }
  stroke(raster: Raster, width: number, dash: number[]) {
    stroke(raster, this.#contours, width, dash)
  }
  get current() { return this.#contours.at(-1)?.at(-1) }
  move(p: Point) {
    if (!Number.isFinite(p.x) || !Number.isFinite(p.y)) return
    this.#reserve()
    this.#contours.push([p])
  }
  line(p: Point) {
    if (!Number.isFinite(p.x) || !Number.isFinite(p.y)) return
    this.#reserve()
    let points = this.#contours.at(-1)
    if (!points) this.#contours.push(points = [])
    if (points.length > 1 && points.at(-1) === points[0]) this.#contours.push(points = [points[0]])
    points.push(p)
  }
  close() {
    const points = this.#contours.at(-1)
    if (points && points.length > 1 && points.at(-1) !== points[0]) this.line(points[0])
  }
  rectangle() {
    const [points] = this.#contours
    if (this.#contours.length !== 1 || points.length !== 5) return
    const [a, b, c, d, end] = points
    if (a !== end) return
    const horizontal = a.y === b.y && b.x === c.x && c.y === d.y && d.x === a.x
    const vertical = a.x === b.x && b.y === c.y && c.x === d.x && d.y === a.y
    if (horizontal || vertical) return pixelRect(a.x, a.y, c.x, c.y)
  }
  mapped(transform: (p: Point) => Point) {
    const result = new Path()
    for (const points of this.#contours) {
      result.move(transform(points[0]))
      for (let i = 1; i < points.length; i++) {
        if (points[i] === points[0]) result.close()
        else result.line(transform(points[i]))
      }
    }
    return result
  }
  quadratic(control: Point, end: Point) {
    const cubic = (p: Point) => ({ x: (p.x + 2 * control.x) / 3, y: (p.y + 2 * control.y) / 3 })
    this.cubic(cubic(this.current ?? control), cubic(end), end)
  }
  cubic(b: Point, c: Point, end: Point) {
    const a = this.current ?? b
    if (!this.current) this.move(a)
    const length = distance(a, b) + distance(b, c) + distance(c, end)
    const steps = Math.min(96, Math.max(2, Math.ceil(Math.sqrt(length * 2))))
    for (let i = 1; i <= steps; i++) {
      const t = i / steps, u = 1 - t
      const value = (a: number, b: number, c: number, d: number) =>
        u ** 3 * a + 3 * u * u * t * b + 3 * u * t * t * c + t ** 3 * d
      this.line({ x: value(a.x, b.x, c.x, end.x), y: value(a.y, b.y, c.y, end.y) })
    }
  }
}

function distance(a: Point, b: Point) { return Math.hypot(b.x - a.x, b.y - a.y) }

type Edge = { start: number; end: number; x: number; slope: number; direction: number }

// Intersect each scan line at pixel centers. Combining crossings before painting
// keeps translucent overlaps and self-intersections from accumulating opacity.
export class Raster {
  #edges: Edge[] = []
  // Also bound the work of many long edges on a narrow surface.
  #crossings = 0
  constructor(private readonly bounds: Rect) {}

  polygon(points: Point[]) {
    let a = points.at(-1)!
    for (const b of points) {
      if (a.y !== b.y) this.#edge(a, b)
      a = b
    }
  }
  #edge(a: Point, b: Point) {
    const direction = a.y < b.y ? 1 : -1
    const low = direction === 1 ? a : b, high = direction === 1 ? b : a
    const start = Math.max(this.bounds.y, pixelEdge(low.y))
    const end = Math.min(this.bounds.y + this.bounds.h, pixelEdge(high.y))
    if (start >= end) return
    const slope = (high.x - low.x) / (high.y - low.y)
    const x = low.x + (start + 0.5 - low.y) * slope
    if (!Number.isFinite(x)) return
    this.#crossings += end - start
    if (this.#edges.length >= 65536 || this.#crossings > 4_194_304) throw RangeError('Canvas edge limit exceeded')
    this.#edges.push({ start, end, x, slope, direction })
  }
  paint(evenOdd: boolean, paint: Paint) {
    if (!this.bounds.w || !this.bounds.h) return
    const edges = this.#edges.sort((a, b) => a.start - b.start)
    const active: Edge[] = []
    const { x, w } = this.bounds
    let i = 0, y = 0
    while (active.length || i < edges.length) {
      if (!active.length) y = edges[i].start
      while (i < edges.length && edges[i].start === y) active.push(edges[i++])
      active.sort((a, b) => a.x - b.x)
      let winding = 0, left = x, keep = 0
      for (const edge of active) {
        const right = Math.min(x + w, pixelEdge(edge.x))
        if (right > left && (evenOdd ? winding % 2 !== 0 : winding !== 0)) paint({ x: left, y, w: right - left, h: 1 })
        winding += edge.direction
        left = Math.max(x, right)
        edge.x += edge.slope
        if (edge.end > y + 1) active[keep++] = edge
      }
      active.length = keep
      y++
    }
  }
}

// All segment quads and joins wind the same way, including at a change of direction.
function bevelJoin(raster: Raster, from: Point, corner: Point, dx: number, dy: number, radius: number) {
  const length = distance(from, corner)
  if (!length) return
  const ux = (corner.x - from.x) / length, uy = (corner.y - from.y) / length
  const turn = ux * dy - uy * dx
  if (!turn) return
  const r = turn > 0 ? -radius : radius
  const last = { x: corner.x - uy * r, y: corner.y + ux * r }
  const next = { x: corner.x - dy * r, y: corner.y + dx * r }
  raster.polygon(turn > 0 ? [corner, last, next] : [corner, next, last])
}

function stroke(raster: Raster, contours: Point[][], width: number, dash: number[]) {
  const radius = width / 2
  let budget = 16384
  for (const points of contours) {
    let index = 0, remaining = dash[0] ?? Infinity
    let previous: Point | undefined
    const closed = points[0] === points.at(-1)
    for (let i = 1; i < points.length; i++) {
      const a = points[i - 1], b = points[i], length = distance(a, b)
      if (!length || !Number.isFinite(length)) continue
      const dx = (b.x - a.x) / length, dy = (b.y - a.y) / length
      const offset = (t: number, r: number) => ({ x: a.x + dx * t - dy * r, y: a.y + dy * t + dx * r })
      if (!dash.length && (previous || closed)) {
        bevelJoin(raster, previous ?? points[points.length - 2], a, dx, dy, radius)
      }
      previous = a
      let start = 0
      while (start < length) {
        if (--budget < 0) throw RangeError('Canvas stroke limit exceeded')
        // Subtract the chosen step directly. Recomputing it as end - start
        // can leave a tiny nonzero remainder that never advances the dash.
        const available = length - start
        const step = Math.min(available, remaining)
        const end = step === available ? length : start + step
        if (!(index % 2) && end > start) {
          raster.polygon([offset(start, -radius), offset(end, -radius), offset(end, radius), offset(start, radius)])
        }
        remaining -= step
        start = end
        if (!remaining) {
          index = (index + 1) % dash.length
          remaining = dash[index]
        }
      }
    }
  }
}

// Store horizontal intervals only for non-rectangular clips. Once constructed the
// mask is immutable, so save/restore can retain it without copying pixel buffers.
export class ClipMask {
  readonly #rows = new Map<number, number[]>()
  constructor(raster: Raster, evenOdd: boolean, previous?: ClipMask) {
    let count = 0
    const add = ({ x, y, w }: Rect) => {
      if (++count > 65536) throw RangeError('Clip span limit exceeded')
      const row = this.#rows.get(y)
      if (row) row.push(x, x + w)
      else this.#rows.set(y, [x, x + w])
    }
    raster.paint(evenOdd, region => previous ? previous.visit(region, add) : add(region))
  }

  visit(region: Rect, paint: Paint) {
    if (!region.w || !region.h || !this.#rows.size) return
    for (let y = region.y; y < region.y + region.h; y++) {
      const row = this.#rows.get(y)
      if (!row) continue
      const end = region.x + region.w
      let lo = 0, hi = row.length / 2
      while (lo < hi) {
        const mid = (lo + hi) >>> 1
        if (row[2 * mid + 1] <= region.x) lo = mid + 1
        else hi = mid
      }
      for (let i = 2 * lo; i < row.length && row[i] < end; i += 2) {
        const x = Math.max(row[i], region.x)
        paint({ x, y, w: Math.min(row[i + 1], end) - x, h: 1 })
      }
    }
  }
}

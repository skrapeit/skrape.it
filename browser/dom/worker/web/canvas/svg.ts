import { Path, type Point } from './path'

// Keep user-space contours separate from the context's current device-space path.
export class Path2D {
  readonly #path: Path
  constructor(source: string | Path2D = '') {
    this.#path = source instanceof Path2D ? source.#path.mapped(p => p) : parse(String(source))
  }
  moveTo(x: number, y: number) { this.#path.move({ x, y }) }
  lineTo(x: number, y: number) { this.#path.line({ x, y }) }
  bezierCurveTo(x1: number, y1: number, x2: number, y2: number, x: number, y: number) {
    if (!Number.isFinite(x1 + y1 + x2 + y2 + x + y)) return
    this.#path.cubic({ x: x1, y: y1 }, { x: x2, y: y2 }, { x, y })
  }
  quadraticCurveTo(cx: number, cy: number, x: number, y: number) {
    if (!Number.isFinite(cx + cy + x + y)) return
    this.#path.quadratic({ x: cx, y: cy }, { x, y })
  }
  closePath() { this.#path.close() }
  rect(x: number, y: number, w: number, h: number) {
    this.moveTo(x, y)
    this.lineTo(x + w, y)
    this.lineTo(x + w, y + h)
    this.lineTo(x, y + h)
    this.closePath()
  }
  mapped(transform: (point: Point) => Point) { return this.#path.mapped(transform) }
}

function parse(data: string) {
  if (data.length > 65536) throw RangeError('SVG path limit exceeded')
  const path = new Path()
  // Adjacent signs, decimal points and the two single-digit arc flags are legal separators.
  const digits = /[+-]?(?:\d+\.?\d*|\.\d+)(?:[eE][+-]?\d+)?/y
  let i = 0, command = ''
  let cubic: Point | undefined, quadratic: Point | undefined
  function spaces() {
    while (i < data.length && /\s/.test(data[i])) i++
  }
  function number(flag = false) {
    spaces()
    if (data[i] === ',') { i++; spaces() }
    if (flag && (data[i] === '0' || data[i] === '1')) return +data[i++]
    digits.lastIndex = i
    const token = digits.exec(data)
    if (flag || !token || !Number.isFinite(+token[0])) throw TypeError('Invalid SVG coordinate')
    i = digits.lastIndex
    return +token[0]
  }
  for (;;) {
    spaces()
    if (i === data.length) return path
    if (/[a-zA-Z]/.test(data[i])) command = data[i++]
    const kind = command.toUpperCase()
    if (path.empty && kind !== 'M') throw TypeError('Expected SVG moveto')
    const start = path.current ?? { x: 0, y: 0 }
    const relative = kind !== command
    const x = () => number() + (relative ? start.x : 0)
    const y = () => number() + (relative ? start.y : 0)
    const point = () => ({ x: x(), y: y() })
    const reflect = (control = start) => ({ x: start.x * 2 - control.x, y: start.y * 2 - control.y })
    switch (kind) {
      case 'M': path.move(point()); command = relative ? 'l' : 'L'; break
      case 'L': path.line(point()); break
      case 'H': path.line({ x: x(), y: start.y }); break
      case 'V': path.line({ x: start.x, y: y() }); break
      case 'Z': path.close(); command = ''; break
      case 'C':
      case 'S': {
        const first = kind === 'C' ? point() : reflect(cubic)
        cubic = point()
        path.cubic(first, cubic, point())
        break
      }
      case 'Q':
      case 'T':
        quadratic = kind === 'Q' ? point() : reflect(quadratic)
        path.quadratic(quadratic, point())
        break
      case 'A': arc(path, start, Math.abs(number()), Math.abs(number()), number(), number(true), number(true), point()); break
      default: throw TypeError('Invalid SVG command')
    }
    if (kind !== 'C' && kind !== 'S') cubic = undefined
    if (kind !== 'Q' && kind !== 'T') quadratic = undefined
  }
}

// SVG endpoint to center conversion in the unit circle of the rotated ellipse.
// https://www.w3.org/TR/SVG/implnote.html#ArcConversionEndpointToCenter
function arc(path: Path, a: Point, rx: number, ry: number, degrees: number, large: number, sweep: number, b: Point) {
  if (a.x === b.x && a.y === b.y) return
  if (!rx || !ry) return path.line(b)
  const angle = degrees % 360 * Math.PI / 180
  const cos = Math.cos(angle), sin = Math.sin(angle)
  const dx = (a.x - b.x) / 2, dy = (a.y - b.y) / 2
  const x = (cos * dx + sin * dy) / rx, y = (cos * dy - sin * dx) / ry
  const length = Math.hypot(x, y)
  if (!Number.isFinite(length) || !length) throw RangeError('Invalid arc radii')
  const scale = Math.max(1, length)
  const h = (large === sweep ? -1 : 1) * Math.sqrt(Math.max(0, 1 - length * length)) / length
  const cx = y * h, cy = -x * h
  const start = Math.atan2(y / scale - cy, x / scale - cx)
  let delta = Math.atan2(-y / scale - cy, -x / scale - cx) - start
  if (sweep && delta < 0) delta += Math.PI * 2
  if (!sweep && delta > 0) delta -= Math.PI * 2
  const count = Math.min(128, Math.max(2, Math.ceil(Math.abs(delta) * Math.sqrt(scale * Math.max(rx, ry) + 1))))
  for (let j = 1; j < count; j++) {
    const t = start + delta * j / count
    const u = (cx + Math.cos(t)) * rx * scale, v = (cy + Math.sin(t)) * ry * scale
    path.line({ x: a.x - dx + cos * u - sin * v, y: a.y - dy + sin * u + cos * v })
  }
  path.line(b)
}

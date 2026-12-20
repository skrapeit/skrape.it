import { report } from './bridge'

type Timer = { fn: ((...args: unknown[]) => void) | string; at: number; args: unknown[]; period: number; level: number }
// Polyfills can replace Promise and implement their own queue in terms of
// queueMicrotask. Capture the host scheduling primitive before page scripts run.
const ready = Promise.resolve()
// Native then still consults the receiver's species on every call. A polyfill
// can replace Promise.prototype.constructor and schedule its own settlements
// via queueMicrotask. Use the intrinsic fallback on this private promise.
Object.defineProperty(ready, 'constructor', { value: undefined })
const dispatch = ready.then.bind(ready)
export function queueMicrotask(fn: () => void) {
  if (typeof fn !== 'function') throw TypeError('Expected a callback')
  dispatch(() => {
    try {
      fn()
    } catch (error) {
      report(error)
    }
  })
}

const jobs = new Map<number, Timer>()
let now = 0,
  id = 0,
  nesting = 0
// Actions advance virtual time without sleeping. Keep wall-clock reads in step with timers.
const wallTime = Date.now
Date.now = () => wallTime() + now
// HTML timer nesting applies across timeout and interval callbacks, never to sibling timers.
function timerDelay(delay: number, level: number) {
  return level > 5 ? Math.max(4, delay) : delay
}
function schedule(fn: Timer['fn'], ms: number, args: unknown[], interval = false, level = nesting + 1) {
  if (jobs.size >= 512) throw RangeError('timer budget exceeded')
  const delay = Math.max(0, +ms || 0)
  const period = interval ? Math.max(1, delay) : 0
  jobs.set(++id, { fn, at: now + timerDelay(delay, nesting), args, period, level })
  return id
}

// Use one timer per rendering step. Snapshot the handles, so callbacks can cancel
// each other and new registrations always wait for the next turn.
class CallbackBatch {
  readonly #pending = new Map<number, (timestamp: number) => void>()
  readonly #delay
  #timer = 0
  delivered = 0

  constructor(delay?: number) {
    this.#delay = delay
  }
  get size() { return this.#pending.size }
  add(callback: (timestamp: number) => void) {
    if (typeof callback !== 'function') throw TypeError('Expected a callback')
    if (this.size + this.delivered >= 256) throw RangeError('render callback budget exceeded')
    if (this.#delay !== undefined && !jobs.has(this.#timer)) {
      this.#timer = schedule(() => this.flush(), this.#delay, [], false, 0)
    }
    this.#pending.set(++id, callback)
    return id
  }
  cancel(key: number) {
    if (this.#pending.delete(key) && !this.size) jobs.delete(this.#timer)
  }
  flush() {
    const timestamp = now
    for (const key of Array.from(this.#pending.keys())) {
      const callback = this.#pending.get(key)
      if (!callback) continue
      this.#pending.delete(key)
      if (this.#delay !== undefined) this.delivered++
      try {
        callback.call(globalThis, timestamp)
      } catch (error) {
        report(error)
      }
    }
  }
}

const measurements = new CallbackBatch(0)
let frames = new CallbackBatch(16)

export function queueMeasurement(callback: () => void) {
  const key = measurements.add(callback)
  return () => measurements.cancel(key)
}

function drainTasks(duration: number) {
  try {
    runTimers(duration)
  } finally {
    frames.delivered = measurements.delivered = 0
  }
}

function runTimers(duration: number) {
  const until = now + duration
  for (let i = 0; i < 256; i++) {
    let nearest: Timer | null = null,
      index = 0
    for (const [k, v] of jobs)
      if (v.at <= until && (!nearest || v.at < nearest.at)) {
        index = k
        nearest = v
      }
    if (!nearest) {
      now = until
      return
    }
    now = nearest.at
    const previous = nesting
    nesting = nearest.level
    if (nearest.period) {
      nearest.at += timerDelay(nearest.period, nesting)
      nearest.level++
    } else jobs.delete(index)
    try {
      if (typeof nearest.fn === 'function') nearest.fn.apply(globalThis, nearest.args)
      else (0, eval)(String(nearest.fn))
    } catch (e) {
      report(e)
    } finally {
      nesting = previous
    }
  }
  throw RangeError('timer execution budget exceeded')
}

function useFrameClock() {
  const origin = wallTime()
  Date.now = () => origin + now
  frames = new CallbackBatch()
  Object.assign(globalThis, {
    advanceFrame(elapsed: number) {
      drainTasks(elapsed)
      frames.flush()
    },
    hasFrameWork: () => frames.size > 0 || jobs.size > 0,
  })
}

Object.assign(globalThis, {
  useFrameClock,
  setTimeout: (fn: Timer['fn'], delay: number, ...args: unknown[]) => schedule(fn, delay, args),
  clearTimeout: (key: number) => {
    jobs.delete(key)
  },
  setInterval: (fn: Timer['fn'], delay: number, ...args: unknown[]) => schedule(fn, delay, args, true),
  clearInterval: (key: number) => {
    jobs.delete(key)
  },
  requestAnimationFrame: (fn: (time: number) => void) => frames.add(fn),
  cancelAnimationFrame: (key: number) => frames.cancel(key),
  performance: { now: () => now },
  queueMicrotask,
  drainTasks,
})

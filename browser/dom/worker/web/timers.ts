import { report } from './bridge'

type Timer = { fn: ((...args: unknown[]) => void) | string; at: number; args: unknown[]; period: number }
// Polyfills can replace Promise and implement their own queue in terms of
// queueMicrotask. Capture the host scheduling primitive before page scripts run.
const ready = Promise.resolve()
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
  id = 0
// Actions advance virtual time without sleeping. Keep wall-clock reads in step with timers.
const wallTime = Date.now
Date.now = () => wallTime() + now
function schedule(fn: Timer['fn'], ms: number, args: unknown[], period = 0) {
  if (jobs.size >= 512) throw RangeError('timer budget exceeded')
  const delay = Math.max(0, +ms || 0)
  jobs.set(++id, { fn, at: now + delay, args, period })
  return id
}
function drainTasks(duration: number) {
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
    if (nearest.period) nearest.at += nearest.period
    else jobs.delete(index)
    try {
      if (typeof nearest.fn === 'function') nearest.fn.apply(globalThis, nearest.args)
      else (0, eval)(String(nearest.fn))
    } catch (e) {
      report(e)
    }
  }
  throw RangeError('timer execution budget exceeded')
}

// Snapshot handles so an earlier callback can cancel a later one in the same frame.
function useFrameClock() {
  const origin = wallTime()
  Date.now = () => origin + now
  const pending = new Map<number, (time: number) => void>()
  Object.assign(globalThis, {
    requestAnimationFrame(fn: (time: number) => void) {
      if (typeof fn !== 'function') throw TypeError('Expected animation callback')
      if (pending.size >= 256) throw RangeError('animation callback budget exceeded')
      pending.set(++id, fn)
      return id
    },
    cancelAnimationFrame(key: number) {
      pending.delete(key)
    },
    advanceFrame(elapsed: number) {
      drainTasks(elapsed)
      const timestamp = now
      for (const key of Array.from(pending.keys())) {
        const callback = pending.get(key)
        if (!callback) continue
        pending.delete(key)
        try {
          callback.call(globalThis, timestamp)
        } catch (e) {
          report(e)
        }
      }
    },
    hasFrameWork: () => pending.size > 0 || jobs.size > 0,
  })
}

Object.assign(globalThis, {
  useFrameClock,
  setTimeout: (fn: Timer['fn'], delay: number, ...args: unknown[]) => schedule(fn, delay, args),
  clearTimeout: (key: number) => {
    jobs.delete(key)
  },
  setInterval: (fn: Timer['fn'], delay: number, ...args: unknown[]) => schedule(fn, delay, args, Math.max(1, +delay || 0)),
  clearInterval: (key: number) => {
    jobs.delete(key)
  },
  requestAnimationFrame: (fn: (time: number) => void) => schedule(() => fn(now), 16, []),
  cancelAnimationFrame: (key: number) => {
    jobs.delete(key)
  },
  performance: { now: () => now },
  queueMicrotask,
  drainTasks,
})

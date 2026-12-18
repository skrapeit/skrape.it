import { report } from './bridge'

type Timer = { fn: ((...args: unknown[]) => void) | string; at: number; args: unknown[]; period: number }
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

Object.assign(globalThis, {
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
  queueMicrotask: (fn: () => void) => Promise.resolve().then(fn),
  drainTasks,
})

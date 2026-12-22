// Install one self-contained page environment. Only these side effects reach the page.
import './web/dom'
import './web/timers'
import './web/window'
import './web/clone'
import './web/numbers'
import './web/dates'
import './web/elements'
import './web/controls'
import './web/network'
import './web/streams'
import './web/wasm'
import './web/layout'
import './web/xpath'

// This hook is called by the host before the first script subject to a string-code restriction.
const constructors = [Function, (async () => {}).constructor, (function* () {}).constructor, (async function* () {}).constructor]
function denied(): never {
  throw new EvalError('Code generation blocked by Content Security Policy')
}
Object.defineProperty(globalThis, 'restrictCodeGeneration', {
  value() {
    Object.defineProperty(globalThis, 'eval', { value: denied, writable: false, configurable: false })
    Object.defineProperty(globalThis, 'Function', { value: denied, writable: false, configurable: false })
    for (const ctor of constructors) {
      Object.defineProperty(ctor.prototype, 'constructor', { value: denied, writable: false, configurable: false })
    }
  },
})

import type { Node } from './dom'
import { queueMicrotask } from './timers'

type MutationType = 'attributes' | 'childList' | 'characterData'
interface ObserverOptions {
  attributes?: boolean
  childList?: boolean
  characterData?: boolean
  subtree?: boolean
  attributeFilter?: string[]
  attributeOldValue?: boolean
  characterDataOldValue?: boolean
}
interface MutationRecord {
  target: Node
  type: MutationType
  attributeName: string | null
  oldValue: string | null
  addedNodes: Node[]
  removedNodes: Node[]
}

// Observe the page's actual constructors and handles without importing a live document.
export function mutationObservers(
  Node: typeof import('./dom').Node,
  Element: typeof import('./dom').Element,
  cache: readonly Node[],
) {
  const observers = new Set<MutationObserver>()
  class MutationObserver {
    readonly targets = new Map<Node, ObserverOptions>()
    readonly callback: (records: MutationRecord[], observer: MutationObserver) => void
    #records: MutationRecord[] = []
    constructor(callback: MutationObserver['callback']) {
      if (typeof callback !== 'function') throw TypeError('Expected observer callback')
      this.callback = callback
    }
    observe(target: Node, options: ObserverOptions) {
      if (!(target instanceof Node)) throw TypeError('Expected Node')
      const flags = { ...options }
      if (flags.attributeFilter || flags.attributeOldValue !== undefined) flags.attributes ??= true
      if (flags.characterDataOldValue !== undefined) flags.characterData ??= true
      if (!flags.attributes && (flags.attributeFilter || flags.attributeOldValue)) throw TypeError('Attributes disabled')
      if (!flags.characterData && flags.characterDataOldValue) throw TypeError('Character data disabled')
      if (!flags.attributes && !flags.childList && !flags.characterData) throw TypeError('No mutation types')
      this.targets.set(target, flags)
      observers.add(this)
    }
    disconnect() {
      observers.delete(this)
      this.targets.clear()
      this.#records.length = 0
    }
    takeRecords() {
      return this.#records.splice(0)
    }
    enqueue(record: MutationRecord) {
      if (this.#records.push(record) === 1) {
        queueMicrotask(() => {
          const records = this.takeRecords()
          if (records.length) this.callback(records, this)
        })
      }
    }
  }

  function recipients(target: Node, type: MutationType, name: string | null = null) {
    const matches = new Map<MutationObserver, boolean>()
    let needsOldValue = false
    for (const observer of observers) {
      for (const [root, options] of observer.targets) {
        if (!options[type] || (name && options.attributeFilter && !options.attributeFilter.includes(name))) continue
        if (root !== target && !(options.subtree && root instanceof Element && root.contains(target))) continue
        const old = type === 'attributes' ? options.attributeOldValue :
          type === 'characterData' && options.characterDataOldValue
        if (old) needsOldValue = true
        matches.set(observer, !!old || !!matches.get(observer))
      }
    }
    if (!matches.size) return
    const old = !needsOldValue ? null : name && target instanceof Element ? target.getAttribute(name) : target.nodeValue
    return (addedNodes: Node[] = [], removedNodes: Node[] = []) => {
      for (const [observer, keepOld] of matches) {
        observer.enqueue({ target, type, attributeName: name, oldValue: keepOld ? old : null, addedNodes, removedNodes })
      }
    }
  }

  // Capture interest before the write, but only enqueue after the bridge succeeds.
  function observeMutation(op: DomOperation, node: Node, key: string, value: string) {
    if (op === 'setData') return recipients(node, 'characterData')
    if (op === 'set' || op === 'delete') {
      if (op === 'delete' && node instanceof Element && !node.hasAttribute(key)) return
      return recipients(node, 'attributes', key.toLowerCase())
    }
    if (op === 'remove') {
      const parent = node.parentNode
      const notify = parent && recipients(parent, 'childList')
      if (notify) return () => notify([], [node])
      return
    }
    // Moving one node has constant cost even when a framework appends thousands of siblings.
    if (op === 'insert' || op === 'append') {
      if (op === 'insert' && key === value) return
      const child = cache[Number(key)]
      const previous = child.parentNode
      const remove = previous && recipients(previous, 'childList')
      const add = recipients(node, 'childList')
      if (remove || add) return () => {
        remove?.([], [child])
        add?.([child], [])
      }
      return
    }
    const outside = op === 'adjacent' && (key === 'beforebegin' || key === 'afterend')
    const target = outside ? node.parentNode : node
    if (!target) return
    const notify = recipients(target, 'childList')
    // The parser already has the exact insertion list, including text and comment nodes.
    if (!notify || op === 'adjacent') return notify
    const previous = target.childNodes
    return () => {
      const current = target.childNodes
      if (current.length || previous.length) notify(current, previous)
    }
  }

  function observeReplacement(parent: Node, added: Node[], removed: Node, fragment?: Node) {
    const source = fragment ?? added[0]?.parentNode
    const detach = source && added.length ? recipients(source, 'childList') : undefined
    const replace = recipients(parent, 'childList')
    return () => {
      detach?.([], added)
      replace?.(added, [removed])
    }
  }

  return { MutationObserver, observers, observeMutation, observeReplacement }
}

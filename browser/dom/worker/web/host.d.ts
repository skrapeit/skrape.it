// Only the embedded engine and this synchronous host function exist at startup.
type DomOperation =
  | 'create' | 'createNS' | 'namespace' | 'template' | 'clone' | 'newText' | 'newComment' | 'parseDoc' | 'newDoc'
  | 'walk' | 'equal' | 'position' | 'treeRoot' | 'contains'
  | 'parent' | 'previous' | 'next' | 'firstNode' | 'lastNode' | 'childNodes'
  | 'previousElement' | 'nextElement' | 'childElementCount'
  | 'base' | 'data' | 'setData' | 'remove' | 'root' | 'last' | 'children' | 'attrs'
  | 'insert' | 'append' | 'replace' | 'replaceFragment' | 'tag' | 'id' | 'closest' | 'matches' | 'xpath' | 'first' | 'all'
  | 'set' | 'delete' | 'attribute' | 'html' | 'adjacent' | 'adjacentNodes' | 'setHTML' | 'text' | 'innerText' | 'setText'
  | 'current' | 'queueScript' | 'write' | 'inlineStyle' | 'editStyle' | 'computed' | 'scrollHeight' | 'box' | 'stylesheet'
  | 'sheetRules' | 'insertRule' | 'deleteRule'
type PageOperation =
  | 'cssEscape' | 'cssSupports' | 'cssCondition'
  | 'atob' | 'btoa' | 'encode' | 'decode' | 'inlineScript' | 'moduleMap' | 'moduleScope'
  | 'viewport' | 'matchMedia' | 'randomUUID' | 'blobId' | 'resolve' | 'urlParts' | 'url' | 'error' | 'blocked' | 'cookies' | 'setCookie' | 'navigate'
declare function bridge(op: 'net', node: 0, url: string, value: string): string | Uint8Array
declare function bridge(op: DomOperation | PageOperation, node: number, argument: string, value: string): string

declare const window: typeof globalThis & {
  scrollX: number
  scrollY: number
  pageXOffset: number
  pageYOffset: number
  dispatchEvent(event: { type: string }): boolean
  endOfPage(): void
  scroll: typeof scrollTo
  scrollBy(x: number, y: number): void
  history: {
    state: unknown
    length: number
    go(delta?: number): void
    back(): void
    forward(): void
    replaceState(state: unknown, title: string, url?: string): void
    pushState(state: unknown, title: string, url?: string): void
  }
  [name: `HTML${string}Element`]: Function
  Worker: new (url: string) => { postMessage(value: unknown): void; terminate(): void }
}
declare const navigator: { userAgent: string; vendor: string; appVersion: string }
declare const origin: string
declare const innerWidth: number, innerHeight: number, scrollX: number, scrollY: number
declare const performance: { now(): number }
declare function reportError(reason: unknown): void
declare function setTimeout(fn: () => void, delay: number): number
declare function clearTimeout(timer: number): void
declare function requestAnimationFrame(fn: (time: number) => void): number
declare function scrollTo(x: number, y: number): void

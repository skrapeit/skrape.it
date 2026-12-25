import { call } from './bridge'
import type { Element, Node } from './dom'
import { Event } from './events'

export function dynamicResources(
  Element: typeof import('./dom').Element,
  document: typeof import('./dom').document,
  cache: readonly Node[],
) {
  // Only explicitly created scripts and stylesheet links can start requests.
  const dynamicLinks = new WeakSet<Element>()
  const queuedLinks = new WeakSet<Element>()
  const pendingResources = new Set<Element>()
  const resourceContainers = new WeakSet<Element>()
  let inlineScript: Element | undefined
  // This evaluator is only used after the host has checked the actual source and script element.
  const runInline = eval

  function track(element: Element, name: string) {
    if (name === 'script' || name === 'link') pendingResources.add(element)
    if (name === 'link') dynamicLinks.add(element)
  }

  function attributeChanged(element: Element, name: string) {
    if (dynamicLinks.has(element) && /^(rel|href)$/i.test(name)) pendingResources.add(element)
    if (pendingResources.has(element) && /^(src|rel|href)$/i.test(name)) startResource(element)
  }

  function textChanged(element: Element) {
    if (pendingResources.has(element)) startResource(element)
  }

  function inserted(parent: Element, child: Node) {
    if (!pendingResources.size) return
    if (pendingResources.has(parent)) startResource(parent)
    if (!(child instanceof Element)) return
    // A framework may keep detached scripts for feature detection. Don't walk them
    // on every unrelated DOM insertion. Only mark branches containing new scripts.
    if (!pendingResources.has(child) && !resourceContainers.has(child)) return
    if (!parent.isConnected) {
      for (let node: Element | null = parent; node && !resourceContainers.has(node); node = node.parentElement) {
        resourceContainers.add(node)
      }
      return
    }
    if (pendingResources.has(child)) startResource(child)
    if (resourceContainers.delete(child)) {
      for (const el of child.querySelectorAll('script,link')) if (pendingResources.has(el)) startResource(el)
    }
  }

  function startResource(element: Element) {
    if (!element.isConnected) return
    if (element.tagName !== 'LINK') return startScript(element)
    startStylesheet(element)
  }

  function startStylesheet(link: Element) {
    const active = () => link.isConnected && /(^|\s)stylesheet(\s|$)/i.test(link.getAttribute('rel') || '')
    if (!active() || !link.getAttribute('href')) return
    pendingResources.delete(link)
    if (queuedLinks.has(link)) return
    queuedLinks.add(link)
    setTimeout(() => {
      queuedLinks.delete(link)
      if (!active() || !link.getAttribute('href')) return
      const loaded = bridge('stylesheet', link._i, String(link.href), '') === '1'
      link.dispatchEvent(new Event(loaded ? 'load' : 'error'))
    }, 0)
  }

  function startScript(script: Element) {
    const type = script.type.toLowerCase().split(';', 1)[0].trim()
    const module = type === 'module'
    if (!module && script.hasAttribute('nomodule')) return
    if (!module && type && !/^(application|text)\/(java|ecma)script$/.test(type)) return
    const external = script.hasAttribute('src')
    const source = external ? script.src : script.textContent
    if (!source && !external) return
    pendingResources.delete(script)
    if (external || module) {
      const kind = !external ? 'module' : module ? 'moduleSrc' : 'src'
      bridge('queueScript', script._i, kind, String(source))
    } else {
      if (bridge('inlineScript', script._i, source, '') !== '1') return
      const previous = inlineScript
      inlineScript = script
      try {
        runInline(source)
      } catch (error) {
        reportError(error)
      } finally {
        inlineScript = previous
      }
    }
  }

  function scriptEvent(handle: number, type: string) {
    cache[handle].dispatchEvent(new Event(type))
  }

  function registerImports() {
    const { imports, scopes } = JSON.parse(document.currentScript!.textContent)
    const base = document.baseURI
    function register(scope: string, entries: unknown) {
      if (!entries || typeof entries !== 'object' || Array.isArray(entries)) return
      call('moduleScope', scope, base)
      for (const [key, path] of Object.entries(entries)) {
        if (key) call('moduleMap', key, typeof path === 'string' ? path : '')
      }
    }
    register('', imports)
    if (scopes && typeof scopes === 'object' && !Array.isArray(scopes)) {
      for (const [scope, entries] of Object.entries(scopes)) register(scope || base, entries)
    }
  }

  return {
    track, inserted, attributeChanged, textChanged,
    get inlineScript() { return inlineScript },
    scriptEvent, registerImports,
  }
}

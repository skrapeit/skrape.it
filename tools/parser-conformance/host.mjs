// Trusted WPT scripts only. A per-script snapshot and ordered mutation log suffice
// for these fixtures. No shared global state, layout, events or live collections.
import { readFileSync } from 'node:fs'
import { runInNewContext } from 'node:vm'

const [source, snapshot] = JSON.parse(readFileSync(0, 'utf8'))
const encode = value => Buffer.from(String(value)).toString('base64')
const elements = snapshot.map(([tag, id], index) => ({
  tag, index,
  get id() { return id },
  set id(value) { this.setAttribute('id', value) },
  setAttribute(name, value) {
    if (name === 'id') id = String(value)
    console.log('attr', index, encode(name), encode(value))
  },
  remove() { console.log('remove', index) }
}))
const document = {
  documentElement: elements[0],
  getElementById: id => elements.find(el => el.id === id) ?? null,
  getElementsByTagName: name => elements.filter(el => el.tag === name),
  querySelector(name) {
    if (!/^[a-z]+$/.test(name)) throw new Error('Only tag selectors supported')
    return this.getElementsByTagName(name)[0] ?? null
  },
  appendChild(el) { console.log('append', el.index); return el },
  write(...strings) { console.log('write', encode(strings.join(''))) }
}
runInNewContext(source, { document }, { timeout: 500 })

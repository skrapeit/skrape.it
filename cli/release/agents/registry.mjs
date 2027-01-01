import assert from 'node:assert/strict'
import { once } from 'node:events'
import { createHash } from 'node:crypto'
import { readFileSync } from 'node:fs'
import { createServer } from 'node:http'
import { isAbsolute, join } from 'node:path'
import { checksum, stage, version } from './sandbox.mjs'

// A stable loopback URL lets another OS consume the same integrity-pinned lockfile.
export const registry = 'http://127.0.0.1:4873/'
export const launcher = '@skrapeit/cli'
export const baseline = version + '-rehearsal.0'

export const listing = JSON.parse(readFileSync(join(stage, 'server.json')))

// Only bind the reviewed local job. Never execute arbitrary arguments from registry metadata.
export function jobCommand(server, job, plan, parameters = []) {
  assert.ok(isAbsolute(job))
  assert.equal(server.name, 'io.github.skrapeit/skrape')
  assert.equal(server.remotes, undefined)
  assert.equal(server.packages.length, 1)
  const [entry] = server.packages
  assert.equal(entry.registryType, 'npm')
  assert.equal(entry.identifier, launcher)
  assert.equal(entry.version, version)
  assert.equal(entry.runtimeHint, 'npx')
  assert.deepEqual(entry.transport, { type: 'stdio' })
  assert.equal(entry.runtimeArguments, undefined)
  assert.equal(entry.environmentVariables, undefined)
  const [mode, input, actions, param] = entry.packageArguments
  assert.deepEqual(entry.packageArguments.map(({ description, valueHint, ...arg }) => arg), [
    { type: 'positional', value: 'mcp' },
    { type: 'named', name: '--job', format: 'filepath', isRequired: true },
    { type: 'named', name: '--plan', format: 'filepath' },
    { type: 'named', name: '--param', format: 'string', isRepeated: true },
  ])
  const args = [entry.runtimeHint, '--yes', entry.identifier + '@' + entry.version, mode.value, input.name, job]
  if (plan !== undefined) {
    assert.ok(isAbsolute(plan))
    args.push(actions.name, plan)
  }
  for (const value of parameters) {
    assert.ok(plan)
    assert.match(value, /^[A-Za-z][A-Za-z0-9._-]{0,63}=/)
    args.push(param.name, value)
  }
  return args
}

export async function servePackages(t, run) {
  const files = new Map()
  const sums = readFileSync(join(stage, 'SHA256SUMS'), 'utf8')
  for (const id of ['darwin-arm64', 'linux-x64', 'launcher']) {
    const name = id === 'launcher' ? launcher : launcher + '-' + id
    const versions = {}
    for (const [folder, release] of [['baseline', baseline], ['npm', version]]) {
      const file = `${folder}/${id}.tgz`
      const path = join(stage, file)
      const bytes = readFileSync(path)
      assert.ok(sums.includes(`${checksum(bytes)}  ${file}\n`))
      const manifest = JSON.parse(await run('tar', ['-xOzf', path, 'package/package.json']))
      assert.equal(manifest.name, name)
      assert.equal(manifest.version, release)
      assert.equal(manifest.private, folder === 'baseline' ? true : undefined)
      assert.equal(manifest.scripts, undefined)
      const tarball = `${id}-${release}.tgz`
      const integrity = 'sha512-' + createHash('sha512').update(bytes).digest('base64')
      versions[release] = { ...manifest, dist: { tarball: registry + tarball, integrity } }
      files.set(tarball, bytes)
    }
    const time = { [version]: '2025-01-02T00:00:00Z', [baseline]: '2025-01-01T00:00:00Z' }
    files.set(name, JSON.stringify({ name, 'dist-tags': { latest: version }, versions, time }))
  }
  const server = createServer((request, response) => {
    const path = request.url.slice(1).split('?')[0].replace(/%2f/ig, '/')
    const body = files.get(path)
    if (request.method !== 'GET' || !body) return response.writeHead(404).end()
    response.setHeader('content-type', Buffer.isBuffer(body) ? 'application/octet-stream' : 'application/json')
    response.end(body)
  })
  server.listen(4873, '127.0.0.1')
  await once(server, 'listening')
  t.after(() => server.close())
}

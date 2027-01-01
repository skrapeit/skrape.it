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
export function jobCommand(server, job) {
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
  const [mode, input] = entry.packageArguments
  assert.equal(entry.packageArguments.length, 2)
  assert.deepEqual(mode, { type: 'positional', value: 'mcp' })
  assert.equal(input.type, 'named')
  assert.equal(input.name, '--job')
  assert.equal(input.format, 'filepath')
  assert.equal(input.isRequired, true)
  assert.equal(input.value, undefined)
  assert.equal(input.default, undefined)
  return [entry.runtimeHint, '--yes', entry.identifier + '@' + entry.version, mode.value, input.name, job]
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

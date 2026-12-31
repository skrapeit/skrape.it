// Read only the three tarballs that passed qualification. Never run a package script.
import assert from 'node:assert/strict'
import { execFileSync } from 'node:child_process'
import { createHash } from 'node:crypto'
import { lstatSync, readFileSync, readdirSync } from 'node:fs'
import { join, resolve } from 'node:path'

const registry = 'https://registry.npmjs.org/'
const launcher = '@skrapeit/cli'
const targets = ['darwin-arm64', 'linux-x64']
const pinnedVersion = JSON.parse(readFileSync(new URL('release.json', import.meta.url))).version
const integrity = bytes => 'sha512-' + createHash('sha512').update(bytes).digest('base64')
const options = ['--registry=' + registry, '--ignore-scripts', '--access=public', '--tag=latest']

export function candidates(root, version) {
  assert.equal(version, pinnedVersion, 'Requested version must match the verified CLI release')
  assert.match(version, /^\d+\.\d+\.\d+$/)
  const folder = join(root, 'npm')
  const ids = [...targets, 'launcher']
  assert.ok(lstatSync(folder).isDirectory())
  assert.deepEqual(readdirSync(folder).sort(), ids.map(id => id + '.tgz').sort())
  const sums = readFileSync(join(root, 'SHA256SUMS'), 'utf8').trimEnd().split('\n')
  return ids.map(id => {
    const file = join(folder, id + '.tgz')
    assert.ok(lstatSync(file).isFile())
    const bytes = readFileSync(file)
    const digest = createHash('sha256').update(bytes).digest('hex')
    assert.ok(sums.includes(digest + '  npm/' + id + '.tgz'), 'Unexpected digest for ' + id)
    const pkg = JSON.parse(execFileSync('tar', ['-xOzf', file, 'package/package.json']))
    const name = id === 'launcher' ? launcher : launcher + '-' + id
    assert.equal(pkg.name, name)
    assert.equal(pkg.version, version)
    assert.equal(pkg.private, undefined)
    assert.equal(pkg.scripts, undefined)
    assert.equal(pkg.publishConfig, undefined)
    assert.equal(pkg.repository.url, 'git+https://github.com/skrapeit/skrape.it.git')
    if (id === 'launcher') {
      assert.deepEqual(pkg.bin, { skrape: 'skrape.cjs' })
      assert.deepEqual(pkg.optionalDependencies, Object.fromEntries(targets.map(t => [launcher + '-' + t, version])))
    } else {
      const [os, cpu] = id.split('-')
      assert.deepEqual(pkg.os, [os])
      assert.deepEqual(pkg.cpu, [cpu])
      assert.deepEqual(pkg.libc, os === 'linux' ? ['glibc'] : undefined)
    }
    return { file, name, version, integrity: integrity(bytes) }
  })
}

async function published(pkg) {
  const url = registry + pkg.name.replace('/', '%2f') + '/' + pkg.version
  const get = url => fetch(url, { signal: AbortSignal.timeout(30000), redirect: 'error' })
  const response = await get(url)
  if (response.status === 404) return null
  assert.ok(response.ok, 'npm lookup failed for ' + pkg.name + ' (' + response.status + ')')
  const remote = await response.json()
  assert.equal(remote.name, pkg.name)
  assert.equal(remote.version, pkg.version)
  assert.equal(remote.dist.integrity, pkg.integrity)
  assert.equal(new URL(remote.dist.tarball).origin, new URL(registry).origin)
  const tarball = await get(remote.dist.tarball)
  assert.ok(tarball.ok)
  return integrity(new Uint8Array(await tarball.arrayBuffer()))
}

function stage(pkg, dryRun) {
  const args = ['stage', 'publish', pkg.file, ...options]
  if (dryRun) args.push('--dry-run')
  execFileSync('npm', args, { stdio: 'inherit' })
}

export async function publish(packages, mode, lookup = published, submit = stage) {
  assert.ok(['rehearse', 'platforms', 'launcher', 'verify'].includes(mode), 'Unknown release step')
  if (mode === 'rehearse') {
    for (const pkg of packages) await submit(pkg, true)
    return
  }
  const missing = []
  for (const pkg of packages) {
    const actual = await lookup(pkg)
    if (actual === null) missing.push(pkg)
    else assert.equal(actual, pkg.integrity, 'Remote bytes differ for ' + pkg.name)
  }
  if (mode === 'verify') {
    assert.deepEqual(missing.map(p => p.name), [], 'Missing public packages')
    return
  }
  const platforms = missing.filter(p => p.name !== launcher)
  if (mode === 'launcher') assert.equal(platforms.length, 0, 'Approve and verify both platform packages first')
  const pending = mode === 'platforms' ? platforms : missing
  for (const pkg of pending) await submit(pkg, false)
}

if (import.meta.main) {
  const [mode, directory, version = pinnedVersion] = process.argv.slice(2)
  const packages = candidates(resolve(directory), version)
  for (const pkg of packages) console.log(pkg.name + '@' + version, pkg.integrity)
  await publish(packages, mode)
}

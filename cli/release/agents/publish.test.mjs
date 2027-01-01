import assert from 'node:assert/strict'
import { copyFileSync, cpSync, writeFileSync } from 'node:fs'
import { join } from 'node:path'
import test from 'node:test'
import { candidates, publish } from './publish.mjs'
import { sandbox, stage, version } from './sandbox.mjs'

test('only the exact three candidate archives can enter npm staging', t => {
  const { cwd } = sandbox(t)
  const local = join(cwd, 'npm')
  cpSync(join(stage, 'npm'), local, { recursive: true })
  copyFileSync(join(stage, 'SHA256SUMS'), join(cwd, 'SHA256SUMS'))
  assert.equal(candidates(cwd, version).length, 3)
  assert.throws(() => candidates(cwd, '9.9.9'))
  writeFileSync(join(local, 'launcher.tgz'), 'changed')
  assert.throws(() => candidates(cwd, version), /digest/)
  copyFileSync(join(stage, 'baseline/launcher.tgz'), join(local, 'launcher.tgz'))
  assert.throws(() => candidates(cwd, version), /digest/)
  writeFileSync(join(local, 'extra.tgz'), '')
  assert.throws(() => candidates(cwd, version))
})

function registryFixture() {
  const packages = candidates(stage, version)
  const [mac, linux, cli] = packages
  const available = new Map()
  const sent = []
  const run = mode => publish(packages, mode, pkg => available.get(pkg) ?? null,
    (pkg, dryRun) => sent.push([pkg.name, dryRun]))
  return { mac, linux, cli, available, sent, run }
}

test('rehearsal verifies published tarballs and dry-runs only missing versions', async () => {
  const { mac, linux, cli, available, sent, run } = registryFixture()
  await run('rehearse')
  assert.deepEqual(sent.splice(0), [mac, linux, cli].map(pkg => [pkg.name, true]))
  available.set(linux, 'modified')
  await assert.rejects(run('rehearse'), /Remote bytes differ/)
  assert.deepEqual(sent, [])
  available.set(linux, linux.integrity)
  available.set(mac, mac.integrity)
  await run('rehearse')
  assert.deepEqual(sent.splice(0), [[cli.name, true]])
  available.set(cli, cli.integrity)
  await run('rehearse')
  assert.deepEqual(sent, [])
})

test('staging requires platform approval before launcher', async () => {
  const { mac, linux, cli, available, sent, run } = registryFixture()
  await assert.rejects(run('live'))
  await assert.rejects(run('verify'))
  await assert.rejects(run('launcher'), /Approve/)
  assert.deepEqual(sent, [])
  available.set(linux, 'modified')
  await assert.rejects(run('platforms'), /Remote bytes differ/)
  assert.deepEqual(sent, [])
  available.set(linux, linux.integrity)
  await run('platforms')
  assert.deepEqual(sent.splice(0), [[mac.name, false]])
  available.set(mac, mac.integrity)
  await run('launcher')
  assert.deepEqual(sent.splice(0), [[cli.name, false]])
  available.set(cli, cli.integrity)
  await run('verify')
  await run('launcher')
  assert.deepEqual(sent, [])
})

import assert from 'node:assert/strict'
import { spawn } from 'node:child_process'
import { once } from 'node:events'
import { appendFileSync, copyFileSync, cpSync, existsSync, linkSync, mkdirSync, readFileSync, realpathSync, rmSync, writeFileSync } from 'node:fs'
import { createRequire } from 'node:module'
import { dirname, join } from 'node:path'
import { createInterface } from 'node:readline'
import test from 'node:test'
import { documents, mcp } from './mcp.mjs'
import { baseline, launcher, registry, servePackages } from './registry.mjs'
import { checksum, platform, sandbox, stage, version } from './sandbox.mjs'

const native = launcher + '-' + platform
const expected = 'skrape version ' + version
const spec = launcher + '@' + version

async function exercise({ cwd, run }, command) {
  const page = join(cwd, "price with spaces $ ' ;.html")
  writeFileSync(page, '<h1>€499</h1>')
  assert.equal(await run(command, ['--version']), expected)
  const result = await run(command, ['extract', page, '--css', 'h1', '--one'])
  assert.deepEqual(JSON.parse(result).results[0].rows, [{ value: '€499' }])
  await run(command, ['extract', '-', '--css', 'h1'], { input: '<p>none</p>', code: 3 })
  await run(command, ['capabilities', '--require', 'session'])
}

async function termination({ cwd, env }, command, payload) {
  const child = spawn(command, ['session', join(payload, 'shop-b.html'), '--jsonl',
    '--plan', join(payload, 'shop-b.json'), '--recipe', join(payload, 'shop-b-recipe.json'),
    '--param', 'region=DE', '--seconds', '10'], { cwd, env, timeout: 15000 })
  const reader = createInterface({ input: child.stdout })
  const exit = once(child, 'close')
  try {
    child.stdin.write('{"op":"open"}\n')
    const [frame] = await once(reader, 'line', { signal: AbortSignal.timeout(8000) })
    assert.equal(JSON.parse(frame).revision, 0)
    child.kill('SIGTERM')
    const [code, signal] = await exit
    assert.ok(code === 143 || signal === 'SIGTERM')
  } finally {
    reader.close()
    if (child.exitCode === null && !child.signalCode) child.kill()
  }
}

test('published native payloads through a private registry', async t => {
  const server = sandbox(t)
  await servePackages(t, server.run)
  for (const manager of ['npm', 'pnpm']) await t.test(manager, async t => {
    const host = sandbox(t)
    const { cwd, env, run } = host
    env.npm_config_registry = registry
    writeFileSync(join(cwd, '.npmrc'), 'registry=' + registry + '\nignore-scripts=true\n')
    const npm = manager === 'npm'
    // pnpm's ordinary bin is a shell stub when dependency scripts are disabled.
    const tool = npm ? 'npm' : join(import.meta.dirname, 'node_modules/@pnpm/exe.' + platform, 'pnpm')
    const lock = npm ? 'package-lock.json' : 'pnpm-lock.yaml'
    const bin = join(cwd, 'node_modules/.bin/skrape')
    const pkg = join(cwd, 'node_modules', launcher)
    const manifest = join(cwd, 'package.json')
    writeFileSync(manifest, JSON.stringify({ name: 'consumer', private: true }))
    const install = async release => {
      const action = npm ? 'install' : existsSync(pkg) ? 'update' : 'add'
      await run(tool, [action, '--save-exact', launcher + '@' + release])
      assert.equal(JSON.parse(readFileSync(join(pkg, 'package.json'))).version, release)
    }
    const clean = () => run(tool, npm ? ['ci'] : ['install', '--frozen-lockfile'])
    const incoming = process.env.CLI_LOCK_INPUT
    if (incoming) {
      copyFileSync(join(incoming, lock), join(cwd, lock))
      copyFileSync(join(incoming, manager + '.json'), manifest)
      await clean()
      await exercise(host, bin)
    }
    await install(baseline)
    await install(version)
    const locked = readFileSync(join(cwd, lock), 'utf8')
    for (const target of ['darwin-arm64', 'linux-x64']) assert.ok(locked.includes(launcher + '-' + target))
    if (process.env.CLI_LOCK_OUTPUT) {
      const output = process.env.CLI_LOCK_OUTPUT
      mkdirSync(output, { recursive: true })
      copyFileSync(join(cwd, lock), join(output, lock))
      copyFileSync(manifest, join(output, manager + '.json'))
    }
    rmSync(join(cwd, 'node_modules'), { recursive: true })
    await clean()
    await exercise(host, bin)
    assert.equal(readFileSync(join(cwd, lock), 'utf8'), locked)
    for (const [platform, arch] of [['win32', 'x64'], ['darwin', 'x64'], ['linux', 'arm64'], ['linux', 'x64']]) {
      const mock = `Object.defineProperties(process, { platform: { value: '${platform}' }, arch: { value: '${arch}' } })
        process.report.getReport = () => ({ header: {} })
        require('./node_modules/@skrapeit/cli/skrape.cjs')`
      await run(process.execPath, ['-e', mock], { code: 2, diagnostic: /supports Apple Silicon/ })
    }
    const metadata = createRequire(realpathSync(join(pkg, 'package.json'))).resolve(native + '/package.json')
    const payload = join(dirname(metadata), 'payload')
    const targets = JSON.parse(readFileSync(join(pkg, 'targets.json')))
    assert.equal(checksum(readFileSync(join(payload, 'skrape'))), targets[platform].sha256)
    await mcp(host, bin, ['mcp', '--document', 'shop=' + join(payload, 'page.html')],
      ['inspect_page', 'extract_rows', 'explain_result'], call =>
        documents(call, JSON.parse(readFileSync(join(payload, 'offer.json')))))
    // pnpm can hard-link package files to its shared store. Jobs must be private copies.
    const shops = join(cwd, 'shops')
    cpSync(join(payload, 'shops'), shops, { recursive: true })
    const job = join(shops, 'job.json')
    const alias = join(cwd, 'linked-job.json')
    linkSync(job, alias)
    await run(bin, ['run', job], { code: 2, diagnostic: /"code":"DENIED"/ })
    rmSync(alias)
    const first = await run(bin, ['run', job, '--save', 'offers', '--save-inputs'])
    await termination(host, bin, payload)
    await install(baseline)
    await exercise(host, bin)
    await install(version)
    assert.equal(await run(bin, ['replay', 'offers', '--offline']), first)
    const unavailable = { code: 2, diagnostic: /matching native package/ }
    // Never edit a hard-linked file in pnpm's content-addressed store.
    if (npm) {
      const original = readFileSync(metadata)
      writeFileSync(metadata, JSON.stringify({ ...JSON.parse(original), version: '0.0.0' }))
      await run(bin, ['--version'], unavailable)
      writeFileSync(metadata, original)
      appendFileSync(join(payload, 'skrape'), 'changed')
      await run(bin, ['--version'], unavailable)
    }
    rmSync(join(cwd, 'node_modules'), { recursive: true })
    await run(tool, npm ? ['ci', '--omit=optional'] : ['install', '--frozen-lockfile', '--no-optional'])
    await run(bin, ['--version'], unavailable)
    await run(tool, ['uninstall', launcher])
    assert.ok(!existsSync(bin) && !existsSync(pkg))
    assert.ok(existsSync(join(cwd, 'offers')))
  })
  await t.test('cold npx without a project or global install', async t => {
    const { run, env, cwd } = sandbox(t)
    const start = performance.now()
    env.npm_config_registry = registry
    assert.equal(await run('npx', ['--yes', spec, '--version']), expected)
    assert.ok(!existsSync(join(cwd, 'node_modules')))
    const server = JSON.parse(readFileSync(join(stage, 'server.json')))
    const [entry] = server.packages
    assert.equal(entry.identifier + '@' + entry.version, spec)
    assert.equal(entry.transport.type, 'stdio')
    const manifest = JSON.parse(await run('tar', ['-xOzf', join(stage, 'npm/launcher.tgz'), 'package/package.json']))
    assert.equal(manifest.mcpName, server.name)
    await run('tar', ['-xzf', join(stage, 'npm', platform + '.tgz')])
    const job = join(cwd, 'package/payload/shops/job.json')
    const args = entry.packageArguments.map(arg => arg.value || arg.name)
    assert.deepEqual(args, ['mcp', '--job'])
    await mcp({ cwd, env }, 'npx', ['--offline', '--yes', spec, ...args, job],
      ['run_job', 'explain_result'], async call => {
        const result = await call('run_job', { job: 'nova-x1', jobVersion: 1 })
        const offers = result.structuredContent.refresh.results
        assert.equal(offers.length, 4)
        assert.equal(offers[1].rows[0].region, 'DE')
        console.log('Cold local npx cache to first verified job (ms)', Math.round(performance.now() - start))
      })
  })
})

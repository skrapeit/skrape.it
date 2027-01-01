// Installed-client checks. Never start a model turn or write to a user's configuration.
import assert from 'node:assert/strict'
import { cpSync, mkdirSync, readFileSync, rmSync, writeFileSync } from 'node:fs'
import { join } from 'node:path'
import { stripVTControlCharacters } from 'node:util'
import test from 'node:test'
import { connect, documents, namedPages, savedOffers, session } from './mcp.mjs'
import { jobCommand, listing, registry, servePackages } from './registry.mjs'
import { platform, sandbox, stage } from './sandbox.mjs'

async function setup(t) {
  const host = sandbox(t)
  const { cwd, run, env } = host
  Object.assign(env, {
    CODEX_HOME: join(cwd, 'codex'), OPENCODE_DISABLE_AUTOUPDATE: 'true', OPENCODE_DISABLE_MODELS_FETCH: 'true',
  })
  mkdirSync(env.CODEX_HOME)
  const skills = join(cwd, '.agents/skills')
  cpSync(join(import.meta.dirname, '../../../skills'), skills, { recursive: true })
  await run('tar', ['-xzf', join(stage, 'npm', platform + '.tgz')])
  const payload = join(cwd, 'package/payload')
  const command = join(payload, 'skrape')
  await servePackages(t, run)
  env.npm_config_registry = registry
  // Populate the isolated npm cache before starting the host, which may filter env vars.
  const [runner, yes, spec, ...job] = jobCommand(listing, join(payload, 'shops/job.json'))
  await run(runner, [yes, spec, '--version'])
  const page = join(payload, 'shop-b.html')
  const rules = ['--recipe', join(payload, 'shop-b-recipe.json'), '--plan', join(payload, 'shop-b.json'), '--param', 'region=DE']
  const servers = {
    jobs: [runner, '--offline', '--cache', env.npm_config_cache, '--registry', registry, yes, spec, ...job],
    offers: [command, 'mcp', '--document', 'shop=' + join(payload, 'page.html')],
    quote: [command, 'session', page, '--mcp', ...rules],
    pages: [command, 'shell', '--mcp', '--page', 'A=' + page, '--page', 'B=' + page, ...rules],
  }
  return { ...host, skills, servers, recipe: JSON.parse(readFileSync(join(payload, 'offer.json'))) }
}

function discovery(skills, present, client) {
  if (present && process.env.CLI_CATALOG_DIR) {
    const catalog = skills.filter(s => ['skrape-cli', 'skrapeit'].includes(s.name))
      .map(({ name, description }) => ({ name, description }))
    writeFileSync(join(process.env.CLI_CATALOG_DIR, client + '.json'), JSON.stringify(catalog), { flag: 'wx' })
  }
  const enabled = skills.filter(s => s.enabled !== false)
  for (const name of ['skrape-cli', 'skrapeit']) {
    const matches = enabled.filter(s => s.name === name)
    assert.equal(matches.length, present ? 1 : 0, name)
    if (present) assert.ok(matches[0].description?.length > 0)
  }
}

test('OpenCode discovers both skills and connects to job, document and session servers', async t => {
  const { cwd, run, skills, servers } = await setup(t)
  // Use the locked platform package directly. The generic bin needs a postinstall script.
  const opencode = join(import.meta.dirname, 'node_modules/opencode-' + platform, 'bin/opencode')
  console.log('OpenCode', await run(opencode, ['--version']))
  const config = join(cwd, 'opencode.json')
  const mcp = Object.fromEntries(Object.entries(servers).map(([id, command]) =>
    [id, { type: 'local', command }]))
  writeFileSync(config, JSON.stringify({ mcp }))
  discovery(JSON.parse(await run(opencode, ['debug', 'skill'])), true, 'opencode')
  const list = async () => stripVTControlCharacters(await run(opencode, ['mcp', 'list']))
  const connected = await list()
  for (const name of Object.keys(servers)) assert.ok(connected.includes(name + ' connected'), connected)
  rmSync(config)
  rmSync(skills, { recursive: true })
  discovery(JSON.parse(await run(opencode, ['debug', 'skill'])), false)
  assert.doesNotMatch(await list(), /offers|quote|jobs|pages/)
})

test('Codex discovers both skills and runs local jobs, documents and independent pages without a model', async t => {
  const start = performance.now()
  const host = await setup(t)
  const { cwd, env, run, skills, servers, recipe } = host
  console.log(await run('codex', ['--version']))
  const config = join(env.CODEX_HOME, 'config.toml')
  const toml = Object.entries(servers).map(([id, [command, ...args]]) =>
    `[mcp_servers.${id}]\ncommand = ${JSON.stringify(command)}\nargs = ${JSON.stringify(args)}\n`).join('')
  writeFileSync(config, toml)
  async function check(installed) {
    await connect(host, 'codex', ['app-server'], async request => {
      await request('initialize', { clientInfo: { name: 'skrape_tests', version: '1' },
        capabilities: { experimentalApi: true } })
      await request('initialized', {}, true)
      const discovered = await request('skills/list', { cwds: [cwd], forceReload: true })
      discovery(discovered.data[0].skills, installed, 'codex')
      const result = await request('mcpServerStatus/list', {})
      const names = result.data.map(s => s.name)
      for (const name of Object.keys(servers)) assert.equal(names.includes(name), installed, JSON.stringify(names))
      if (!installed) return
      const { thread } = await request('thread/start', { cwd, ephemeral: true, sandbox: 'read-only', approvalPolicy: 'never' })
      const call = server => (tool, args) => request('mcpServer/tool/call', { threadId: thread.id, server, tool, arguments: args })
      await documents(call('offers'), recipe)
      console.log('Installed Codex client to first verified evidence (ms)', Math.round(performance.now() - start))
      await session(call('quote'))
      await namedPages(call('pages'))
      await savedOffers(call('jobs'))
    })
  }
  await check(true)
  rmSync(config)
  rmSync(skills, { recursive: true })
  await check(false)
})

import assert from 'node:assert/strict'
import { readFileSync, writeFileSync } from 'node:fs'
import { join } from 'node:path'
import test from 'node:test'
import { setTimeout as delay } from 'node:timers/promises'
import { mcp, namedPages, savedOffers } from './mcp.mjs'
import { jobCommand, launcher, listing } from './registry.mjs'
import { platform, sandbox, stage, version } from './sandbox.mjs'

test('listing requires one local job and accepts only explicit plan inputs', () => {
  const file = '/reviewed inputs/job.json'
  assert.deepEqual(jobCommand(listing, file), ['npx', '--yes', launcher + '@' + version, 'mcp', '--job', file])
  assert.throws(() => jobCommand(listing, 'job.json'))
  const plan = '/reviewed inputs/plan.json'
  assert.deepEqual(jobCommand(listing, file, plan, ['region=DE', 'name=a b']),
    [...jobCommand(listing, file), '--plan', plan, '--param', 'region=DE', '--param', 'name=a b'])
  assert.throws(() => jobCommand(listing, file, 'plan.json'))
  assert.throws(() => jobCommand(listing, file, undefined, ['region=DE']))
  assert.throws(() => jobCommand(listing, file, plan, ['--allow-network']))
  const args = listing.packages[0].packageArguments
  for (const change of [
    { version: 'latest' },
    { packageArguments: args.map(arg => arg.name === '--plan' ? { ...arg, default: plan } : arg) },
    { packageArguments: args.map(arg => arg.name === '--param' ? { ...arg, value: 'region=DE' } : arg) },
    { runtimeArguments: [{ type: 'positional', value: '--shell' }] },
    { packageArguments: [...listing.packages[0].packageArguments, { type: 'named', name: '--allow-network' }] },
  ]) {
    const changed = { ...listing, packages: [{ ...listing.packages[0], ...change }] }
    assert.throws(() => jobCommand(changed, file))
  }
})

async function publicListing(lookup = fetch) {
  const name = encodeURIComponent(listing.name)
  const url = 'https://registry.modelcontextprotocol.io/v0.1/servers/' + name + '/versions/' + encodeURIComponent(listing.version)
  for (let attempt = 0; ; attempt++) {
    const response = await lookup(url, { redirect: 'error', signal: AbortSignal.timeout(10000) })
    if (response.status === 404 && attempt < 6) {
      await delay(5000)
      continue
    }
    assert.equal(response.status, 200)
    const { server, _meta } = await response.json()
    assert.equal(_meta?.['io.modelcontextprotocol.registry/official']?.status, 'active', 'registry status')
    for (const key of ['name', 'version', 'description', 'title', 'icons', 'websiteUrl', 'packages', 'repository']) {
      assert.deepEqual(server[key], listing[key], key)
    }
    return server
  }
}

test('read-back checks the approved listing version even when latest differs', async () => {
  const expected = 'https://registry.modelcontextprotocol.io/v0.1/servers/io.github.skrapeit%2Fskrape/versions/'
  const read = (server, status = 'active') => publicListing(async url => {
    assert.equal(url, expected + listing.version)
    return Response.json({ server, _meta: { 'io.modelcontextprotocol.registry/official': { status, isLatest: false } } })
  })
  assert.deepEqual(await read(listing), listing)
  await assert.rejects(read(listing, 'deleted'), /registry status/)
  await assert.rejects(publicListing(async () => Response.json({ server: listing })), /registry status/)
  await assert.rejects(read({ ...listing, version: 'latest' }), /version/)
  await assert.rejects(read({ ...listing, packages: [] }), /packages/)
  await assert.rejects(publicListing(async () => new Response(null, { status: 403 })), /403/)
})

async function examples(host) {
  await host.run('tar', ['-xzf', join(stage, 'npm', platform + '.tgz')])
  const dir = join(host.cwd, 'package/payload')
  const job = join(dir, 'phone.json')
  const plan = join(dir, 'shop-b.json')
  const rules = ['--recipe', join(dir, 'shop-b-recipe.json'), '--plan', plan, '--param', 'region=DE']
  writeFileSync(job, JSON.stringify({ jobVersion: 1, id: 'phone',
    sources: [{ id: 'shop', file: 'shop-b.html', recipe: 'shop-b-recipe.json' }] }))
  return { dir, job, plan, rules }
}

test('live jobs and sessions require a separate host grant and restrict the agent to named inputs', async t => {
  const host = sandbox(t)
  const { dir, job, plan, rules } = await examples(host)
  const bin = join(dir, 'skrape')
  const file = join(dir, 'public.json')
  const url = 'https://shop.example.org/product'
  const jobArgs = ['mcp', '--job', job, '--sources', file]
  const pages = ['shell', '--mcp', '--url', 'A=' + url, ...rules]
  const denied = { code: 2, diagnostic: /DENIED/ }
  await host.run(bin, pages, denied)
  for (const shop of [{ url }, { url, plan: JSON.parse(readFileSync(plan)), parameters: { region: 'DE' } }]) {
    writeFileSync(file, JSON.stringify({ grantVersion: 1, job: 'phone', maxCalls: 1,
      maxAgeSeconds: 60, sources: { shop } }))
    await host.run(bin, jobArgs, denied)
    await mcp(host, bin, [...jobArgs, '--allow-network'], ['run_job', 'explain_result'], async (call, tools) => {
      assert.equal(tools.find(t => t.name === 'run_job').annotations.openWorldHint, true)
      const result = await call('run_job', { job: 'phone', jobVersion: 1, url: 'https://other.example/' })
      assert.ok(result.isError)
    })
  }
  await mcp(host, bin, [...pages, '--allow-network'], ['browser_session'], async (call, [tool]) => {
    assert.equal(tool.annotations.openWorldHint, true)
    const result = await call('browser_session', { op: 'open', name: 'B' })
    assert.equal(result.structuredContent.error.code, 'DENIED')
  })
})

// Public network checks run only in the manual registry workflow.
if (process.env.MCP_PUBLIC_NPM === 'true' || process.env.MCP_PUBLIC_LISTING === 'true') {
  test('the published package runs the approved job from a clean npm cache', async t => {
    const host = sandbox(t)
    const server = process.env.MCP_PUBLIC_LISTING === 'true' ? await publicListing() : listing
    const { dir, job, plan, rules } = await examples(host)
    const [command, ...args] = jobCommand(server, join(dir, 'shops/job.json'))
    await mcp(host, command, args, ['run_job', 'explain_result'], savedOffers)
    host.env.npm_config_offline = 'true'
    const [runner, yes, spec, ...planned] = jobCommand(server, job, plan, ['region=DE'])
    await mcp(host, runner, [yes, spec, ...planned], ['run_job', 'explain_result'], async call => {
      const result = await call('run_job', { job: 'phone', jobVersion: 1 })
      const { summary, results } = result.structuredContent.refresh
      assert.equal(summary.requests, 0)
      assert.deepEqual(results[0].rows, [{ sku: 'BLACK-256-X1', region: 'DE', cents: 48900 }])
    })
    const page = join(dir, 'shop-b.html')
    await mcp(host, runner, [yes, spec, 'shell', '--mcp', '--page', 'A=' + page, '--page', 'B=' + page,
      ...rules], ['browser_session'], namedPages)
  })
}

import assert from 'node:assert/strict'
import { join } from 'node:path'
import test from 'node:test'
import { setTimeout as delay } from 'node:timers/promises'
import { mcp, savedOffers } from './mcp.mjs'
import { jobCommand, launcher, listing } from './registry.mjs'
import { platform, sandbox, stage, version } from './sandbox.mjs'

test('listing requests exactly one local file and pins the npm release', () => {
  const file = '/reviewed inputs/job.json'
  assert.deepEqual(jobCommand(listing, file), ['npx', '--yes', launcher + '@' + version, 'mcp', '--job', file])
  assert.throws(() => jobCommand(listing, 'job.json'))
  for (const change of [
    { version: 'latest' },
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
    const { server } = await response.json()
    for (const key of ['name', 'version', 'description', 'title', 'icons', 'websiteUrl', 'packages', 'repository']) {
      assert.deepEqual(server[key], listing[key], key)
    }
    return server
  }
}

test('read-back checks the approved listing version even when latest differs', async () => {
  const expected = 'https://registry.modelcontextprotocol.io/v0.1/servers/io.github.skrapeit%2Fskrape/versions/'
  const read = server => publicListing(async url => {
    assert.equal(url, expected + listing.version)
    return Response.json({ server })
  })
  assert.deepEqual(await read(listing), listing)
  await assert.rejects(read({ ...listing, version: 'latest' }), /version/)
  await assert.rejects(read({ ...listing, packages: [] }), /packages/)
  await assert.rejects(publicListing(async () => new Response(null, { status: 403 })), /403/)
})

// Public network checks run only in the manual registry workflow.
if (process.env.MCP_PUBLIC_NPM === 'true' || process.env.MCP_PUBLIC_LISTING === 'true') {
  test('the published package runs the approved job from a clean npm cache', async t => {
    const host = sandbox(t)
    const server = process.env.MCP_PUBLIC_LISTING === 'true' ? await publicListing() : listing
    await host.run('tar', ['-xzf', join(stage, 'npm', platform + '.tgz'), 'package/payload/shops'])
    const [command, ...args] = jobCommand(server, join(host.cwd, 'package/payload/shops/job.json'))
    await mcp(host, command, args, ['run_job', 'explain_result'], savedOffers)
  })
}

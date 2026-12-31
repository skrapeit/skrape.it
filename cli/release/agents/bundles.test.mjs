import assert from 'node:assert/strict'
import { copyFileSync, existsSync, readFileSync, rmSync, statSync, writeFileSync } from 'node:fs'
import { join } from 'node:path'
import test from 'node:test'
import { extractSignatureBlock, signMcpbFile, validateManifest } from '@anthropic-ai/mcpb/node'
import { checksum, platform, sandbox, stage, version } from './sandbox.mjs'
import { mcp, session } from './mcp.mjs'

test('sign the native MCPB with a disposable test identity and check the detached signature', async t => {
  const { cwd, run } = sandbox(t)
  const file = join(cwd, 'demo.mcpb')
  copyFileSync(join(stage, 'bundles', platform + '.mcpb'), file)
  const key = join(cwd, 'key.pem')
  const cert = join(cwd, 'test.pem')
  await run('openssl', ['req', '-new', '-x509', '-newkey', 'rsa:2048', '-nodes', '-days', '1',
    '-subj', '/CN=skrape local rehearsal', '-keyout', key, '-out', cert])
  const original = readFileSync(file)
  signMcpbFile(file, cert, key)
  rmSync(key)
  const { originalContent, pkcs7Signature } = extractSignatureBlock(readFileSync(file))
  assert.ok(originalContent.equals(original))
  writeFileSync(join(cwd, 'signature.der'), pkcs7Signature)
  writeFileSync(join(cwd, 'content.zip'), originalContent)
  const args = ['cms', '-verify', '-binary', '-inform', 'DER', '-in', 'signature.der',
    '-CAfile', cert, '-content', 'content.zip', '-out', 'verified.zip']
  await run('openssl', args)
  assert.ok(readFileSync(join(cwd, 'verified.zip')).equals(original))
  writeFileSync(join(cwd, 'content.zip'), 'changed')
  await assert.rejects(run('openssl', args), /verification failure/i)
})

test('installed MCPB uses exactly the reviewed worker and rejects stale revisions', async t => {
  const host = sandbox(t)
  const folder = join(host.cwd, 'installed bundle')
  const name = 'bundles/' + platform + '.mcpb'
  const bundle = join(stage, name)
  assert.ok(readFileSync(join(stage, 'SHA256SUMS'), 'utf8').includes(checksum(readFileSync(bundle)) + '  ' + name))
  await host.run('mcpb', ['unpack', bundle, folder])
  const file = join(folder, 'manifest.json')
  assert.ok(validateManifest(file))
  const manifest = JSON.parse(readFileSync(file))
  assert.equal(manifest.version, version)
  assert.deepEqual(manifest.compatibility.platforms, [process.platform])
  const config = manifest.server.mcp_config
  const [command, ...args] = [config.command, ...config.args].map(s => s.replace('${__dirname}', folder))
  assert.equal(command, join(folder, 'server/skrape'))
  assert.ok(!args.includes('--allow-network'))
  assert.ok(statSync(command).mode & 0o111)
  const targets = JSON.parse(await host.run('tar', ['-xOzf', join(stage, 'npm/launcher.tgz'), 'package/targets.json']))
  assert.equal(checksum(readFileSync(command)), targets[platform].sha256)
  await mcp(host, command, args, ['browser_session'], session)
  rmSync(folder, { recursive: true })
  assert.ok(!existsSync(command))
})

import assert from 'node:assert/strict'
import { spawn } from 'node:child_process'
import { createHash } from 'node:crypto'
import { mkdtempSync, readFileSync, rmSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join, resolve } from 'node:path'

export const stage = resolve(process.env.CLI_AGENT_DIR || join(import.meta.dirname, '../../build/agents'))
export const platform = process.platform + '-' + process.arch
export const version = JSON.parse(readFileSync(join(import.meta.dirname, 'release.json'))).version
export const checksum = bytes => createHash('sha256').update(bytes).digest('hex')

export function sandbox(t) {
  const cwd = mkdtempSync(join(tmpdir(), 'skrape agent '))
  t.after(() => rmSync(cwd, { recursive: true, force: true }))
  const env = {
    PATH: process.env.PATH, HOME: cwd, TMPDIR: tmpdir(), LANG: 'en_US.UTF-8', CI: 'true',
    XDG_CONFIG_HOME: join(cwd, 'config'), XDG_CACHE_HOME: join(cwd, 'cache'),
    XDG_DATA_HOME: join(cwd, 'data'), XDG_STATE_HOME: join(cwd, 'state'),
    npm_config_ignore_scripts: 'true', npm_config_audit: 'false', npm_config_fund: 'false',
    npm_config_userconfig: join(cwd, '.npmrc'), npm_config_cache: join(cwd, 'npm-cache'),
    npm_config_fetch_retries: '0', npm_config_update_notifier: 'false',
  }
  async function run(command, args, { input = '', code = 0, diagnostic, directory = cwd } = {}) {
    const child = spawn(command, args, { cwd: directory, env, timeout: 60000 })
    let stdout = '', stderr = ''
    child.stdout.on('data', data => { stdout += data })
    child.stderr.on('data', data => { stderr += data })
    const exit = new Promise((resolve, reject) => {
      child.once('error', reject)
      child.once('close', resolve)
    })
    child.stdin.end(input)
    const result = await exit
    assert.equal(result, code, `${command} ${args[0]}: ${stderr.slice(-900)} ${stdout.slice(-400)}`)
    if (diagnostic) assert.match(stderr, diagnostic)
    return stdout.trim()
  }
  return { cwd, env, run }
}

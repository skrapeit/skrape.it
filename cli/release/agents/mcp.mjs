import assert from 'node:assert/strict'
import { spawn } from 'node:child_process'
import { once } from 'node:events'
import { createInterface } from 'node:readline'

export async function connect(host, command, args, exercise) {
  const child = spawn(command, args, { cwd: host.cwd, env: host.env, timeout: 45000 })
  const exit = once(child, 'close')
  const responses = createInterface({ input: child.stdout })[Symbol.asyncIterator]()
  let id = 0
  async function request(method, params, notify = false) {
    const frame = { jsonrpc: '2.0', method, params }
    if (!notify) frame.id = ++id
    child.stdin.write(JSON.stringify(frame) + '\n')
    if (notify) return
    let message
    do {
      const response = await responses.next()
      assert.ok(!response.done, 'server closed before ' + method)
      message = JSON.parse(response.value)
    } while (message.id === undefined && message.method)
    assert.equal(message.id, frame.id)
    assert.equal(message.error, undefined)
    return message.result
  }
  try {
    await exercise(request)
    child.stdin.end()
    assert.deepEqual(await exit, [0, null])
  } finally {
    if (child.exitCode === null && !child.signalCode) child.kill()
  }
}

export async function mcp(host, command, args, tools, exercise) {
  await connect(host, command, args, async request => {
    const init = await request('initialize', { protocolVersion: '2025-11-25', capabilities: {},
      clientInfo: { name: 'skrape-qualification', version: '1' } })
    assert.equal(init.protocolVersion, '2025-11-25')
    await request('notifications/initialized', {}, true)
    const list = await request('tools/list', {})
    assert.deepEqual(list.tools.map(t => t.name).sort(), tools.toSorted())
    await exercise((name, args) => request('tools/call', { name, arguments: args }), list.tools)
  })
}

export async function documents(call, recipe) {
  const inspect = await call('inspect_page', { document: 'shop' })
  assert.equal(inspect.structuredContent.inspection.untrusted, true)
  const denied = await call('inspect_page', { document: 'not-bound' })
  assert.equal(denied.isError, true)
  assert.equal(denied.structuredContent.error.code, 'DENIED')
  const { report } = (await call('extract_rows', { document: 'shop', recipe })).structuredContent
  const row = report.results[0]
  assert.deepEqual(row.rows, [{ variant: 'NX1-256-BK', cents: 49900 }])
  const proof = await call('explain_result', { run: report.summary.run })
  assert.ok(row.evidence.length > 0)
  assert.deepEqual(proof.structuredContent.explanation.evidence, row.evidence)
}

export async function savedOffers(call) {
  const result = await call('run_job', { job: 'nova-x1', jobVersion: 1 })
  const { results, summary } = result.structuredContent.refresh
  assert.equal(results.length, 4)
  assert.equal(results[1].rows[0].region, 'DE')
  const proof = await call('explain_result', { run: summary.run, source: 'D' })
  assert.ok(proof.structuredContent.explanation)
  const denied = await call('run_job', { job: 'not-approved', jobVersion: 1 })
  assert.equal(denied.isError, true)
}

export async function session(call) {
  await exercisePage(call)
}

async function exercisePage(call, name) {
  const handle = {}
  const invoke = (op, args = {}) => call('browser_session', { op, ...handle, ...args })
  async function step(op, args) {
    const result = await invoke(op, args)
    assert.ok(!result.isError, JSON.stringify(result.structuredContent))
    const { observation } = result.structuredContent
    handle.session = observation.session
    handle.ifRevision = observation.revision
    return observation
  }
  await step('open', name ? { name } : {})
  assert.equal((await step('inspect')).actions[0].matched, 1)
  await step('act', { step: 1 })
  assert.equal((await invoke('inspect', { ifRevision: 0 })).isError, true)
  for (let i = 2; i <= 5; i++) await step('act', { step: i })
  assert.deepEqual((await step('extract')).rows, [{ sku: 'BLACK-256-X1', region: 'DE', cents: 48900 }])
  assert.equal((await step('close')).closed, true)
}

export async function namedPages(call) {
  const invoke = args => call('browser_session', args)
  const list = async () => (await invoke({ op: 'sessions' })).structuredContent.observation
  assert.deepEqual((await list()).available, ['A', 'B'])
  assert.equal((await invoke({ op: 'open', name: 'C' })).structuredContent.error.code, 'DENIED')
  const { observation } = (await invoke({ op: 'open', name: 'B' })).structuredContent
  const page = { session: observation.session, ifRevision: observation.revision }
  await exercisePage(call, 'A')
  assert.deepEqual((await list()).sessions, { B: { session: page.session, revision: page.ifRevision } })
  const read = await invoke({ ...page, op: 'extract' })
  assert.equal(read.structuredContent.observation.rows[0].cents, 39900)
  assert.equal((await invoke({ ...page, op: 'close' })).structuredContent.observation.closed, true)
  assert.deepEqual((await list()).sessions, {})
}

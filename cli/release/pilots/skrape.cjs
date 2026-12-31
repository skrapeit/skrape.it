#!/usr/bin/env node
'use strict'

const { spawn } = require('node:child_process')
const { createHash } = require('node:crypto')
const { readFileSync, lstatSync } = require('node:fs')
const { dirname, join } = require('node:path')
const target = require('./targets.json')[process.platform + '-' + process.arch]

function launch() {
  const metadata = require.resolve(target.name + '/package.json')
  const pkg = JSON.parse(readFileSync(metadata, 'utf8'))
  const binary = join(dirname(metadata), 'payload', 'skrape')
  if (!lstatSync(binary).isFile() || pkg.name !== target.name || pkg.version !== require('./package.json').version ||
      createHash('sha256').update(readFileSync(binary)).digest('hex') !== target.sha256) {
    throw Error('Wrong native payload.')
  }
  const child = spawn(binary, process.argv.slice(2), { stdio: 'inherit' })
  const signals = ['SIGINT', 'SIGTERM', 'SIGHUP']
  const forward = signal => child.kill(signal)
  for (const signal of signals) process.on(signal, forward)
  child.once('error', unavailable)
  child.once('exit', (code, signal) => {
    for (const name of signals) process.off(name, forward)
    if (signal) process.kill(process.pid, signal)
    else process.exitCode = code
  })
}

function unavailable() {
  console.error('skrape needs its matching native package. Reinstall the pinned version with optional dependencies enabled.')
  process.exitCode = 2
}

if (!target || (process.platform === 'linux' && !process.report.getReport().header.glibcVersionRuntime)) {
  console.error('skrape supports Apple Silicon macOS and x86-64 glibc Linux.')
  process.exitCode = 2
} else {
  try {
    launch()
  } catch {
    unavailable()
  }
}

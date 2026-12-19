export const call = (op: PageOperation, a: unknown = '', b: unknown = '') => bridge(op, 0, String(a), String(b))

export const report = (error: unknown) => {
  const stack = error instanceof Error ? error.stack : ''
  call('error', (String(error) + ' ' + (stack || '')).slice(0, 1000))
}

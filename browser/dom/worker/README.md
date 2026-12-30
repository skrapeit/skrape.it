# Profile a single DOM worker

The JVM host can start the native worker with `--profile` or
`--extended --profile`. The latter retains the extended QuickJS limits.
After isolation and before creating QuickJS, the worker sends the existing
`skrape-dom/1` handshake. The host then supplies one document. On success
the worker writes the ordinary `done` fields followed by one separate
length-prefixed ASCII field of at most 128 bytes.

```text
v1 <initNanos> <parseNanos> <scriptNanos> <serializeNanos> <parentNanos>
```

The five values are nonnegative decimal nanoseconds for this document.
The [clock](src/commonMain/kotlin/WorkerProfile.kt) uses `TimeSource.Monotonic`
and charges each interval to the innermost active stage. For example, an
inline script pauses the parser timer. A cookie request from that script
pauses the script timer until the parent replies.

| Field | Worker interval |
| --- | --- |
| `initNanos` | Construct the QuickJS factory and page host. Include opening and bootstrapping a realm only if needed. |
| `parseNanos` | Set up the parser and build the document, including script discovery, source preparation during parsing and stylesheet handling. |
| `scriptNanos` | Execute realm evaluations, including inline, external and deferred scripts, actions, event delivery, timer drains, promise jobs, DOM calls and reading the final URL. |
| `serializeNanos` | Build snapshot fields, including light DOM serialization and any requested layout or preview. |
| `parentNanos` | From encoding a resource, cookie or policy message for the pipe through reading the last byte of the reply. Host transport can overlap this interval. |

These are elapsed times. They exclude process startup, the handshake,
initial document and action input, work between stages, realm teardown
and writing the final fields. The sum need not equal end-to-end time.
The timing field contains no page data or diagnostics. A failed render
produces no timing field. Ordinary runs and desktop sessions keep their
existing protocols. Interactive and animated sessions cannot request timing.

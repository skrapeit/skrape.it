# Use an existing rendered page

Keep a browser optional. Let the host obtain a public HTML snapshot once.
Pass an approved UTF-8 document to the offline binary through stdin or a
local file. No browser, script execution or network connection is involved
in extraction. Never pass a browser profile, tokens, private form values or
an unreviewed full page to a model.

```sh
skrape extract - --css 'main .now' --attr data-eur-cents --type uint < rendered.html
```

A plain pipe cannot tell the CLI whether an upstream tool exited early.
Buffer the capture within the host's limits. Check the producer's exit
status, expected readiness marker and completion before starting the CLI.
For a verified handoff, write a separate JSON file as in the
[executable adapter](check.py). Hash the exact bytes you will pass, including
any final newline.

```json
{
  "handoffVersion": 1,
  "kind": "supplied",
  "renderer": "moli",
  "rendererVersion": "1.1.34",
  "finalUrl": null,
  "capturedAt": null,
  "status": null,
  "complete": true,
  "upstreamExit": 0,
  "sha256": "<64 lowercase hex characters from the supplied UTF-8 bytes>"
}
```

```sh
skrape extract rendered.html --handoff capture.json --css 'main .now' \
  --attr data-eur-cents --type uint --save received --save-inputs
skrape replay received --offline
```

Use a new private directory for each run. Saving full HTML is opt-in.
All ten properties are required. Use JSON null for an unavailable renderer,
version, final URL, HTTP status or capture time. If known, use the public
final HTTP(S) URL with a path, the integer status 200 and an ISO instant
such as `2026-01-02T10:00:00Z`. The URL becomes the base for relative links.
Omit credentials, query, fragment and path parameters. Use null if a final
URL is private. The CLI rejects extra keys, incomplete input, a failed
producer, a mismatched digest and attempts to combine handoff with
navigation, a renderer or a different base. An integrity check binds the
host's statements to the supplied bytes. It cannot certify their truth.
The same limits apply as for local extraction, including 1,048,576 bytes of
HTML. Check the source status and summary before using rows.

## Reproduce the browser checks

Run the following from the repository root with the
[CLI installed](../../docs/cli/first-job.md#install). Supply an explicit path
to each browser you want to test. No browser is installed, bundled or
downloaded by this harness. Each invocation verifies the selected version,
serves a synthetic HTML document on loopback and requests rendered HTML
after `#ready` appears. The fixture accepts no external destinations.
Obscura's private-network flag is scoped to this disposable process and
the local test URL. Never enable it for untrusted pages.

```sh
python3 cli/handoff/check.py "$(command -v skrape)" moli "$MOLI"
python3 cli/handoff/check.py "$(command -v skrape)" lightpanda "$LIGHTPANDA"
python3 cli/handoff/check.py "$(command -v skrape)" obscura "$OBSCURA"
```

| Browser | Tested host | Result with the supplied fixture |
|---|---|---|
| [Moli 1.1.34](https://github.com/lexmount/moli) | macOS ARM64 | 3/3 |
| [Lightpanda 1.0.8](https://lightpanda.io/docs/run-locally/commands) | macOS ARM64 | 3/3 |
| [Obscura 0.3.0](https://github.com/h4ckf0r0day/obscura/releases/tag/v0.3.0) | macOS ARM64 | 3/3 |

Each row covers 49900, 52900 and 47900 cents in separate runs. Each run
counts one document navigation. The raw page has only a 999-cent case
outside the offer. It fails the required field. A timer inserts the phone
price. The adapter checks both the inserted marker and the closing document
tags. It rejects a truncated dump even if it includes the price and the
browser exited successfully. These checks are specific to this fixture.
The harness stops the server before parsing the captured HTML,
then verifies both stdin extraction and saved replay. The test was run
with browser access restricted to loopback. The harness itself does not
install OS policies. Lightpanda uses the system PEM file on macOS and
the harness disables telemetry.

This scenario follows the [community report for Moli 1.1.37](https://github.com/skrapeit/skrape.it/issues/417#issuecomment-8145349534).
These fixtures and measurements are independent. The HTML dump alone
does not establish the final navigation URL, status or time. No claim is
made for other systems, layout, frames, shadow trees or retained session
state. Use an existing host integration if those are needed.

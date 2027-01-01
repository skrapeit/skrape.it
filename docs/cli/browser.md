# Read an interactive page with the CLI

Use a plan when you know which actions should happen before reading the page.
A plan is a saved sequence of steps such as click and wait. The extraction rule
then reads the changed HTML. For decisions between steps, use [sessions](sessions.md).

| You have | Use | Check |
| --- | --- | --- |
| HTML from a file, response or tab | `skrape extract` from a file or stdin | Is the target row present? |
| A public URL | `skrape extract --url URL --allow-network` | Is the initial response enough? |
| A price that changes after a click | `skrape extract --engine dom` with a [plan](../../cli/dom/README.md#run-a-plan-on-one-offline-document) | Does the updated row match the selected variant? |
| A decision that depends on the previous result | [`skrape session` or `skrape shell`](sessions.md) | Are the page handle and revision current? |
| A page requiring browser layout, a signed-in tab or an unsupported API | [Hand over a capture](../../cli/handoff/README.md) | Who supplied it, and is it complete? |

## Try a scripted shop offline

[Install the CLI](first-job.md#install).
The page starts with a 39900-cent offer for the wrong phone. The plan enters
a region, submits it, selects the black phone and waits for its quote.

With Homebrew, copy the sample files into an empty working directory.
With the Linux archive, skip this step and work in the extracted directory.

```sh
cp "$(brew --prefix skrape)"/libexec/shop-b* .
```

Run the plan and extract the updated offer.

```sh
skrape extract shop-b.html --engine dom --recipe shop-b-recipe.json \
  --plan shop-b.json --param region=DE
```

Check the whole row. It should contain `BLACK-256-X1`, `DE` and `48900`.
Waiting for the first price element would also accept the stale offer.

## Isolation and limits

The executable carries its own worker. It starts a separate process and
needs writable, executable temporary space and OS isolation. No Chromium
installation is required. If the probe fails, check `dom.reason` in
`skrape capabilities`. Static extraction still works.

A [live session](../../cli/dom/session.md) keeps the JavaScript state until
close, exit or timeout. [Replay](../../cli/README.md#save-and-verify-a-run)
uses a saved snapshot and never repeats the actions. For pixel layout,
graphics and unsupported browser APIs, use [Chromium](../2.0/browser.md#when-to-use-chromium).

[Supported DOM APIs](../../browser/dom/reference.md) · [Native host design](../decisions/0007-native-dom-worker.md)

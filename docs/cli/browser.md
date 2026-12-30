# Choose how to read a page

| You have | Use | Check |
| --- | --- | --- |
| HTML from a file, response or tab | `extract` from a file or stdin | Is the target row present? |
| A public URL | `extract --url URL --allow-network` | Is the initial response enough? |
| A price that changes after a click | `extract --engine dom` with a [plan](../../cli/dom/README.md#run-a-plan-on-one-offline-document) | Does the updated row match the selected variant? |
| A decision that depends on the previous result | [`session` or `shell`](../../cli/dom/session.md) | Are the page handle and revision current? |
| A page requiring browser layout, a signed-in tab or an unsupported API | [Hand over a capture](../../cli/handoff/README.md) | Who supplied it, and is it complete? |

## Try a scripted shop offline

Use the [combined build](../../cli/README.md#build-and-try-it) from the repository root.
The page starts with a 39900-cent offer for the wrong phone. The plan enters
a region, submits it, selects the black phone and waits for its quote.

```sh
"$binary" capabilities --require dom
"$binary" extract cli/dom/shop-b.html --engine dom \
  --recipe cli/dom/shop-b-recipe.json --plan cli/dom/shop-b.json --param region=DE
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

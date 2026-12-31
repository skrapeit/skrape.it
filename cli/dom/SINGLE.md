# skrape · HTTP and DOM preview

Install with Homebrew on Apple Silicon or glibc Linux x64.

```sh
brew install skrape-it/tap/skrape
```

For the exercises, copy the samples to a new directory.

```sh
cp -R "$(brew --prefix skrape)/libexec" demo && cd demo
```

With the Linux archive, [verify and extract the package](https://docs.skrape.it/distribution#linux-archive)
and follow the `PATH` step. Run the examples in the extracted directory.

The executable can also run on its own.
HTTP needs a loopback socket and HTTPS needs the system CA file. Linux
x64 requires glibc, zlib, libcrypt and compiler runtimes. See the
[host requirements](https://github.com/skrapeit/skrape.it/blob/master/cli/http/README.md#limits-and-connection-policy).
Keep the license notices if you redistribute the package.

```sh
skrape capabilities --json
skrape extract shop-b.html --css '#offer' --attr data-eur-cents
skrape extract shop-b.html --engine dom --recipe shop-b-recipe.json \
  --plan shop-b.json --param region=DE
```

The static price is 39900 cents for the wrong variant. The plan enters
a region, submits it, selects the black phone, waits for the quote and
checks the variant and region. Expect `BLACK-256-X1`, `DE` and 48900 cents.

## Compare four saved offers

```sh
skrape capabilities --require session
skrape run shops/job.json --save offers --save-inputs
skrape explain offers --source D
skrape replay offers --offline
```

Shop A has a confirmed total of €499. Shop B costs €501.90 with delivery.
Exclude C because the model differs. D has two possible prices. Check both
before claiming an overall winner. Use a new directory for each run.

## Keep the same page open

```sh
printf '%s\n' 'act 1' 'act 2' 'act 3' 'act 4' 'act 5' extract close |
  skrape session shop-b.html --recipe shop-b-recipe.json --plan shop-b.json --param region=DE
```

Omit the pipe for the interactive prompt. Use `inspect` to see the available
steps. Use `--jsonl` or `--mcp` for an agent. The session ends on close,
EOF or timeout (five minutes idle, thirty minutes total by default).
The worker runs in an isolated child process.
It needs private, executable temporary space and the OS sandbox. If
`dom.reason` differs from `READY`, use a saved capture for static extraction.

## Drive two sessions from one terminal

In the same directory, run

```sh
skrape shell --page A=shop-b.html --page B=shop-b.html \
  --recipe shop-b-recipe.json --plan shop-b.json --param region=DE
```

Try `open A`, `open B`, `sessions`, `use A`, `act 1`, `@B status`, `close A`
and `quit`. With `--jsonl` or `--mcp`, open by name and supply the handle
and revision on every page command.

For separate processes, run `python3 two_sessions.py "$(command -v skrape)"`.
Only the example needs Python. Both processes read the same local page. The first selects a
phone for 48900 cents while the second still sees 39900. After the first
closes, the second makes its own selection. No network access is required.

## Read a public URL

Only grant a public origin you are authorized to read. Set `page` to that URL.

```sh
skrape extract --url "$page" --allow-network --css h1
```

HTTP is opt-in. The host checks robots rules and limits destinations and
requests. With `--engine dom`, page scripts can initiate same-origin GETs.
Use a plan and recipe reviewed for that page. Avoid secrets and actions
with side effects. Keep the executable and saved runs together for replay.

## If a renderer fails

Stop sessions and disable the affected MCP registration. Use a known-good
version with saved local HTML and no network grant. Never disable the sandbox.
For a suspected vulnerability, contact the [maintainer](https://github.com/christian-draeger)
privately at the email on the profile. Include the CLI version, platform,
archive SHA-256, error code and a synthetic reproducer. Omit real pages,
URLs, cookies, tokens, saved runs and raw logs.

[HTTP limits](https://github.com/skrapeit/skrape.it/blob/master/cli/http/README.md) ·
[Session protocol](https://github.com/skrapeit/skrape.it/blob/master/cli/dom/session.md) ·
[MCP](https://github.com/skrapeit/skrape.it/blob/master/cli/mcp/README.md)

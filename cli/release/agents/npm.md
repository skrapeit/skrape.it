# skrape

Extract HTML with CSS selectors, run scripted pages and serve a local MCP client.
The Developer Preview runs the native CLI on Apple Silicon macOS and x86-64
glibc Linux. Use Node.js 22.14 or newer and keep optional dependencies
enabled. No Java installation, postinstall script or browser download is required.

Run once with `npx @skrapeit/cli --help` or install with
`npm install --global @skrapeit/cli` to use the commands below.

```sh
printf '<h1>Offer</h1>' | skrape extract - --css h1 --one
skrape capabilities --require session
```

An unavailable sandbox disables DOM operations. Keep OS protections enabled.
Use `skrape mcp --job /absolute/path/to/job.json` only with a reviewed manifest.
[CLI guide](https://docs.skrape.it/clistart) · [Local MCP](https://docs.skrape.it/localmcp)

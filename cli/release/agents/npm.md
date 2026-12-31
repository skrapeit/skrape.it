# skrape

Extract HTML with CSS selectors, run scripted pages and serve a local MCP client.
This candidate wraps the native CLI for Apple Silicon macOS and x86-64 glibc Linux.
It needs the matching optional platform package. No postinstall download is required.

```sh
printf '<h1>Offer</h1>' | skrape extract - --css h1 --one
skrape capabilities --require session
```

An unavailable sandbox disables DOM operations. Keep OS protections enabled.
Use `skrape mcp --job /absolute/path/to/job.json` only with a reviewed manifest.
[CLI guide](https://docs.skrape.it/clistart) · [Local MCP](https://docs.skrape.it/localmcp)

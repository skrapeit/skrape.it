# What is skrape{it}?

skrape{it} turns information on a web page into data you can use in a program,
a test or an AI assistant. You choose the parts that matter and how many matches
to expect. If the page changes, you can tell what broke.

Use it when the information you need lives in HTML or XML. If a service already
provides a suitable data API, start there.

## Choose a client

| I want to… | Start here | What comes back |
| --- | --- | --- |
| Use data in my app or check a web response | [Kotlin library](install.md) | Strings, lists, your own types or a test failure |
| Extract from a file or URL in a script | [First CLI command](../cli/first-job.md) | JSON rows, diagnostics and an exit status |
| Let an assistant use a reviewed rule | [Local MCP server for agents](../cli/local-mcp.md) | Tool results with evidence the assistant can inspect |

**New to scraping?** [Learn what a selector does](basics.md).
**Ready to try it?** [Extract one value](first-value.md) without contacting a website.

## Decide if you need a browser

1. **Already have the HTML?** [Parse it directly](parse.md). This also works for a saved copy of a browser tab.
2. **Have a URL?** [Fetch the response](fetch.md). Check whether it contains the data.
3. **Does a script create the data?** [Run domBrowser](../../browser/dom/README.md) or [choose another engine](browser.md). Read the page after the change.

A browser is an optional way to obtain a page. You can use one from Kotlin,
the CLI or MCP. A saved page lets you test your rule without repeating a click.

## Go further

- [Learn the Kotlin DSL](dsl.md) and [reuse extractors](extractors.md).
- [Explore CLI commands](../cli/README.md) or [keep a browser session open](../cli/sessions.md).
- [Compare tools](architecture.md#if-you-already-use-other-tools) and [inspect measurements](performance.md).
- [Browse worked examples](recipes.md) or [check packages and targets](https://docs.skrape.it/platforms).

The local tools work without a skrape{it} account. The Kotlin library and CLI
ship separately. The [release notes](../releases/2.0.0.md) cover Kotlin and the
[distribution guide](../cli/distribution.md) covers the CLI and its MCP server.

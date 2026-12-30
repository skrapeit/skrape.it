# Extract the same facts again tomorrow

A price comparison needs more than four numbers. Which product, variant and
region did each price describe? Can another person check the result after
the page changes?

With skrape{it}, save the extraction rule beside a sample page. Run the same
job from a shell or through local MCP. Inspect a disputed value by its source
and field. With permission, retain the input too and repeat the check offline.

| Task | Start here |
| --- | --- |
| Read one field or compare four offers | [First job](first-job.md) |
| Capture a page already open in a browser | [Browser handoff](../../cli/handoff/README.md) |
| Select a variant and wait for the quote | [domBrowser](browser.md) |
| Let an agent work on specific inputs | [MCP configuration](local-mcp.md) · [Agent workflow](agent-workflow.md) |
| Build, upgrade or remove a binary | [Distribution](distribution.md) |
| Embed extraction in a Kotlin application | [Client comparison](../2.0/clients.md) |

The [CLI](../../cli/README.md) and MCP share one Kotlin evaluator. Both use
the library’s HTML parser. A job describes observations. The caller decides
whether a particular quote qualifies, including how to handle two prices
or an unknown delivery fee. [See the four-shop policy](../../cli/examples/four-shops/README.md).

[What works today and what remains before release](roadmap.md)

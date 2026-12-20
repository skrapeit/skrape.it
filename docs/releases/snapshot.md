# skrape{it} 2.0.0-SNAPSHOT

The latest [development build](https://github.com/skrapeit/skrape.it/actions/workflows/build.yml)
includes the built-in HTML parser and skrape{it} Browser. Use the [snapshot repository](../2.0/install.md)
and keep all `it.skrape` artifacts at the same version.

## What you can use today

- [Parse HTML and XML](../../html-parser/README.md) with Kotlin and `skrapeit-dsl` alone.
  The parser and DSL cover 17 targets, including Wasm and desktop Native.
  [Review HTML recovery](../2.0/migration.md#html-recovery-and-xml-character-conversion) if you relied on earlier tree shapes.
- [Run JavaScript with skrape{it} Browser](../../browser/dom/README.md). The JVM artifact includes
  the browser for supported Linux and macOS hosts. [Try a click offline](../2.0/recipes/javascript.md)
  without installing Chromium or starting a service.
- [Share extractors](../2.0/extractors.md) between saved HTML, HTTP and browsers.
  Choose your own [fetcher or renderer](../2.0/custom.md) without rewriting selectors.
- Review [Kotlin compiler and API changes](../2.0/migration.md) before upgrading, including
  the new `OPTIONS` method and binary responses for WebAssembly and other resources.

[Previous release candidate](2.0.0.md) · [1.x archive](https://github.com/skrapeit/skrapeit-docs)

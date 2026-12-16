---
name: skrapeit
description: Use the skrape{it} Kotlin library to parse HTML or XML, extract data with CSS selectors, write HTML assertions in Kotlin tests, choose a browser backend, or migrate from skrape{it} 1.x to 2.x.
license: MIT
---

# Use skrape{it} in a Kotlin project

1. Read the consumer's Gradle version catalog, build file or Maven POM. Determine the
   resolved skrape{it} version, target and source set. Keep every skrape{it} module on
   the same version. Follow the [1.x archive](https://github.com/skrapeit/skrapeit-docs)
   for 1.x, the [2.0 migration guide](https://docs.skrape.it/migration) for an upgrade,
   and [Installation](https://docs.skrape.it/install) for new dependencies. Check the
   release status before choosing a stable version, preview or snapshot.
2. Choose the smallest entry point for the input. [Parse strings](https://docs.skrape.it/parse)
   for local HTML or XML. Use the shared [suspending HTTP API](https://docs.skrape.it/fetch)
   for fetched markup. Choose an [optional browser engine](https://docs.skrape.it/browser)
   when the page requires JavaScript. For framework tests, use the matching
   [Ktor](https://docs.skrape.it/ktor) or [MockMvc](https://docs.skrape.it/mockmvc) integration.
3. In 2.x, make required and optional matches explicit. `findFirst` reports a missing
   required element, `findFirstOrNull` returns null, and `findAll` returns an empty list.
   From 2.0.0-rc.2, [extract a Kotlin object](https://docs.skrape.it/extractors) with
   `extract { ... }` or share an `extractor` across documents, HTTP and browsers. For rc.1,
   return the value from `response { htmlDocument { ... } }` in the HTTP DSL.
   Use `skrapeBlocking` only for blocking JVM callers. The browser DSL has its own entry points.
4. Compile or run the smallest consumer test you changed. Use a fixed HTML fixture
   or a loopback HTTP fixture and assert the resulting values. The
   [runnable quickstart](https://docs.skrape.it/start) and
   [published consumers](https://github.com/skrapeit/skrape.it/tree/master/examples/published-kmp)
   show complete setups and imports.

Use [Cloud](https://docs.skrape.it/cloud) if the task explicitly calls for a hosted renderer,
extraction endpoint or scheduled feed. Local parsing and Kotlin tests run with the library alone.

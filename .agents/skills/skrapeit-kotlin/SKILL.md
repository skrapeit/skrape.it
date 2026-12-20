---
name: skrapeit-kotlin
description: Write, refactor and review idiomatic Kotlin in the skrape{it} library and its tests. Use for Kotlin Multiplatform implementation, DSL design, coroutine behavior and public API compatibility in this repository.
license: MIT
---

# Kotlin for skrape{it} maintainers

Start with a caller, the implementation and the closest test. Identify what the caller
can observe, including failure modes and how often a callback or request runs. Preserve
that behavior during refactoring. For new behavior, show the intended call in a test.

## Write idiomatic Kotlin

- Follow the surrounding code and [Kotlin conventions](https://kotlinlang.org/docs/coding-conventions.html).
  Check the [version catalog](../../../gradle/libs.versions.toml) and module settings
  before using a new language feature or library API.
- Prefer `val` and narrow the scope of mutation. Keep mutable builders private where
  possible. If callers need a snapshot, check for shared mutable collections behind
  read-only types and shallow copies.
- Use expression bodies for simple transformations. Prefer named locals and early
  returns when nested scope functions obscure the receiver, side effects or exit path.
  Use exhaustive `when` expressions for closed sets of outcomes.
- Model absence explicitly. In [selector lookups](../../../html-parser/src/commonMain/kotlin/it/skrape/selects/CssSelectable.kt),
  `findFirstOrNull` skips the callback on a miss. Invalid CSS and callback failures
  still propagate. Replacing the lookup with `runCatching { … }.getOrNull()` loses that distinction.

## Design from the call site

- Keep helpers private or internal. For public declarations, spell out visibility
  and result types. Document observable behavior, defaults and failures in KDoc.
- Keep shared logic in `commonMain`. Isolate platform APIs in the appropriate source
  set or adapter. Check the existing module boundaries before adding an abstraction.
- For DSL changes, check which receiver is in scope under `@SkrapeItDsl`. Exercise
  nested calls, named arguments, trailing lambdas and type inference as relevant.
  Check for ambiguous overloads with the [consumer imports](../../../examples/published-kmp/src/commonTest/kotlin/it/skrape/consumer/PublishedImportsTest.kt).
- Keep coroutine work scoped to its owner. Propagate cancellation and release owned
  resources on every exit. When modifying [Scraper](../../../fetcher/base/src/commonMain/kotlin/it/skrape/fetcher/Scraper.kt),
  preserve its cached outcome even on failure or cancellation. A second reader must
  not silently repeat a POST. Only `scrape()` explicitly retries it.

## Choose the coroutine test boundary

- Use a regular `fun` for synchronous tests. This includes tests where a Strikt
  `expectThrows` block handles the only suspending call.
- For real HTTP, browser or process I/O on the JVM, use `org.junit.jupiter.api.Test`
  and a block-bodied `suspend fun`. JUnit Jupiter 6 also supports suspending lifecycle
  methods. Use an instance method with `@TestInstance(PER_CLASS)` for a suspending
  `@BeforeAll`. Use `coroutineScope` where children need `launch` or `async`.
- In `commonTest` use `kotlin.test.Test` and return `runTest { … }` directly for
  suspending tests. Use `runTest` on the JVM for controlled scheduling or virtual
  time. A virtual timeout can expire while a real worker is still running.
- Keep `runBlocking` at synchronous boundaries such as a Jupiter dynamic test's
  executable or an AndroidJUnit4 device test with real I/O. Android host tests run
  on Jupiter. Check test discovery and counts after changing a runner.

## Verify the change

- Test the observable result and the relevant edge case. Use fixed markup, a fake
  fetcher or a local server. For concurrent behavior, coordinate with signals as in
  [ScraperTest](../../../fetcher/base/src/commonTest/kotlin/it/skrape/fetcher/ScraperTest.kt).
- Follow the [HTML testing guide](../../../CONTRIBUTE.md#choosing-html-fixtures-and-assertions).
  In browser tests, parse a snapshot once and assert selected nodes or attributes.
  Use named values for unrelated observations. Keep exact input for parser edge
  cases and independent expectations for parser, matcher and serialization tests.
  Use test-only `kotlinx.html` for repeated markup and `LocalPage.visitScript`
  for a single classic script in domBrowser.
- Use `kotlin.test` in `commonTest` and on non-JVM targets, and Strikt for JVM and
  Android assertions. Run affected module tests and use `./gradlew check` for broader
  verification, including [Detekt](../../../config/detekt/detekt.yml).
- For published API changes, follow [CONTRIBUTE.md](../../../CONTRIBUTE.md#reviewing-public-api-changes).
  Run `./gradlew checkKotlinAbi` and check source compatibility separately with
  published consumers. A parameter rename can break named calls even when the ABI
  check passes. Review migration impact before updating any baseline.

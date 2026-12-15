# Evaluate skrape{it} with coding agents

Run each task in a fresh checkout of its consumer project. Give agents the same time and
tools when comparing the documentation, a Context7 connection or the official Skill. Record
dependency resolution, compilation, expected values and the selected API generation.

| Task | Setup and expected result |
| --- | --- |
| Test a local HTML document | Start from the [JVM quickstart](quickstart). Extract a required heading, handle an absent author and keep the link. The existing CI harness expects `News by Anonymous` and `/news`. |
| Extract from an HTTP response | Use the [published consumer](../../examples/published-kmp). Return an immutable result from the suspending DSL, check the selected values and count one HTTP request. The fixture and assertions are in [PublishedLibraryTest](../../examples/published-kmp/src/commonTest/kotlin/it/skrape/consumer/PublishedLibraryTest.kt). |
| Upgrade a 1.x caller | Start with the [1.2.1 examples](https://github.com/skrapeit/skrape.it/tree/1.2.1). Apply the [migration guide](migration.md), then run the equivalent 2.0 [browser case](../../examples/published-kmp/src/jvmTest/kotlin/it/skrape/consumer/PublishedBrowserTest.kt). The code uses the new dependency and explicit browser backend and returns the expected title. |

A successful response compiles for the named target and passes assertions against the fixture.
Score one pass per task that satisfies all criteria. Record which source and version the
agent used so an incorrect result can be reproduced.

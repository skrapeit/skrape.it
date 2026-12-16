# Working on skrape{it}

- Use [skrapeit-kotlin](.agents/skills/skrapeit-kotlin/SKILL.md) when writing,
  refactoring or reviewing Kotlin in the library and its tests.
- Follow [CONTRIBUTE.md](CONTRIBUTE.md) for JDK 25, Gradle and the target matrix. Run the
  affected module tests and use `./gradlew check` for broader verification.
- Keep shared implementation and portable tests in `commonMain` and `commonTest`.
  Put JVM-only tests in `jvmTest`. Use the published consumer examples to check
  dependency coordinates, imports and platform behavior.
- For public API changes, follow the ABI and migration checks in [CONTRIBUTE.md](CONTRIBUTE.md).
  Update the 2.0 guides with the implementation and keep the 1.x archive link in migration docs.
- The [Agent Skill](skills/skrapeit/SKILL.md) describes workflows for users of the library.

Use Context7 MCP to look up current library, framework, SDK, API, CLI and cloud service
documentation. Resolve the library ID first, then query one concept at a time with the
relevant version. Prefer the project's source and tests when changing existing skrape{it} behavior.

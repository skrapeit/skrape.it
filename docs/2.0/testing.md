# JVM test integrations

For markup you already have, run [assertions](parse.md) directly on a string.
For a route under test, let the framework handle the request and apply the same selectors to its response.
Add the integration alongside `skrapeit` from the [snapshot repository](install.md).

| Integration | Test dependency | Use |
| --- | --- | --- |
| [Ktor](../../extension/ktor/README.md) | `it.skrape:skrapeit-extension-ktor:2.0.0-SNAPSHOT` | Parse a client response in `testApplication` with `expectHtml`. |
| [Spring MockMvc](../../extension/mock-mvc/README.md) | `it.skrape:skrapeit-extension-mock-mvc:2.0.0-SNAPSHOT` | Assert HTML in a MockMvc test with `andExpectHtml`. |

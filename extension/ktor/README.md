# skrape{it} Ktor extension

Parse HTML from a Ktor client response in JVM tests. The extension works with the client
supplied by Ktor's `testApplication`.

[Test a cinema schedule](../../docs/2.0/recipes/webtests.md) · [Configure the snapshot repository](../../docs/2.0/install.md) and keep all modules on the same version.

```kotlin
dependencies {
    testImplementation("it.skrape:skrapeit:2.0.0-SNAPSHOT")
    testImplementation("it.skrape:skrapeit-extension-ktor:2.0.0-SNAPSHOT")
    testImplementation("io.ktor:ktor-server-test-host:3.6.2")
}
```

Use the same Ktor version for your other Ktor dependencies. Maven users can use the JVM aggregate
`it.skrape:skrapeit-jvm` with the same extension artifact.

```kotlin
import io.ktor.client.request.get
import io.ktor.server.testing.testApplication
import it.skrape.ktor.expectHtml
import it.skrape.matchers.toBe
import it.skrape.matchers.toBeNotPresent

fun assertHomePage() = testApplication {
    application { module() }
    client.get("/").expectHtml {
        titleText toBe "Welcome"
        "main h1" { findFirst { text toBe "Home" } }
        findAll(".error").toBeNotPresent
    }
}
```

Replace `module()` with the application module that installs your routes. `expectHtml` is a
suspending extension on `HttpResponse` and returns the parsed `Doc`. Use
`findFirstOrNull(".subtitle") { text }` for optional content. This replaces the
`relaxed` parameter. See [required and optional elements](../../docs/2.0/parse.md#required-and-optional-elements).

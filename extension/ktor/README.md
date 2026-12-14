# skrape{it} Ktor extension

Parse HTML from a Ktor client response in JVM tests. The extension works with the client
supplied by Ktor's `testApplication`.

```kotlin
dependencies {
    testImplementation("it.skrape:skrapeit:2.0.0")
    testImplementation("it.skrape:skrapeit-extension-ktor:2.0.0")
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

fun assertHomePage() = testApplication {
    application { module() }
    client.get("/").expectHtml {
        titleText toBe "Welcome"
        "main h1" { findFirst { text toBe "Home" } }
    }
}
```

Replace `module()` with the application module that installs your routes. `expectHtml` is a
suspending extension on `HttpResponse` and returns the parsed `Doc`.
See the [main library guide](../../README.md) for parsing and selector examples.

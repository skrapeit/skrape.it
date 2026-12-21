# skrape{it} MockMvc extension

Use skrape{it}'s HTML assertions in Spring MockMvc tests on the JVM.
The integration uses Spring Framework 7.1 and Jakarta Servlet 6.1.

[Test a cinema schedule](../../docs/2.0/recipes/webtests.md) · [Configure the snapshot repository](../../docs/2.0/install.md) and keep all modules on the same version.

```kotlin
dependencies {
    testImplementation("it.skrape:skrapeit:2.0.0-SNAPSHOT")
    testImplementation("it.skrape:skrapeit-extension-mock-mvc:2.0.0-SNAPSHOT")
}
```

Add the dependencies alongside your Spring test setup. Maven users can use the JVM aggregate
`it.skrape:skrapeit-jvm` with the same extension artifact.

```kotlin
import it.skrape.matchers.toBe
import it.skrape.matchers.toBeNotPresent
import it.skrape.mockmvc.andExpectHtml
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get

fun assertHomePage(mockMvc: MockMvc) {
    mockMvc.perform(get("/")).andExpectHtml {
        titleText toBe "Welcome"
        "main h1" { findFirst { text toBe "Home" } }
        findAll(".error").toBeNotPresent
    }
}
```

`andExpectHtml` returns the original `ResultActions` so you can keep chaining MockMvc checks.
Use `findFirstOrNull(".subtitle") { text }` for optional content. This replaces the
`relaxed` parameter. See [required and optional elements](../../docs/2.0/parse.md#required-and-optional-elements).

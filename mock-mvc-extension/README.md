# skrape{it} MockMvc extension

Use skrape{it}'s HTML assertions in Spring MockMvc tests on the JVM. The extension's current
The integration uses Spring Framework 7.1 and Jakarta Servlet 6.1.

```kotlin
dependencies {
    testImplementation("it.skrape:skrapeit:2.0.0")
    testImplementation("it.skrape:skrapeit-mock-mvc-extension:2.0.0")
}
```

Add the dependencies alongside your Spring test setup. Maven users can use the JVM aggregate
`it.skrape:skrapeit-jvm` with the same extension artifact.

```kotlin
import it.skrape.matchers.toBe
import it.skrape.mockmvc.andExpectHtml
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get

fun assertHomePage(mockMvc: MockMvc) {
    mockMvc.perform(get("/")).andExpectHtml {
        titleText toBe "Welcome"
        "main h1" { findFirst { text toBe "Home" } }
    }
}
```

`andExpectHtml` returns the original `ResultActions` so you can keep chaining MockMvc checks.
See the [main library guide](../README.md) for parsing and selector examples.

# Test HTML responses in Spring Boot and Ktor

Test the visible content of a response inside your existing server test suite.

**Example.** A release can return HTTP 200 and still show an empty listing. Tomorrow’s page should offer the 18:30 show and hide sold-out
times from the available list.

## Start with the HTML contract

Run this as `Main.kt` in the [JVM quickstart](../README.md). Removing the `sold-out`
class makes the check fail because the second time becomes available.

```kotlin
import it.skrape.core.htmlDocument
import it.skrape.matchers.toBe
import it.skrape.selects.CssSelectable
import it.skrape.selects.html5.time

fun CssSelectable.checkSchedule() {
    "#shows[data-day=tomorrow] li:not(.sold-out)" {
        time { findSingle { text toBe "18:30" } }
    }
}

fun main() {
    htmlDocument("""
        <ul id="shows" data-day="tomorrow">
          <li><time>18:30</time></li>
          <li class="sold-out"><time>21:00</time></li>
        </ul>
    """) { checkSchedule() }
}
```

## Check a Ktor route

Keep `checkSchedule` in your test code. Add the [Ktor test dependencies](../../../extension/ktor/README.md).
Use the application module that installs your server-rendered schedule route.

```kotlin
import io.ktor.client.request.get
import io.ktor.server.testing.testApplication
import it.skrape.ktor.expectHtml

fun checkKtor() = testApplication {
    application { module() }
    client.get("/shows/tomorrow").expectHtml { checkSchedule() }
}
```

## Check a Spring MVC route

Add the [MockMvc integration](../../../extension/mock-mvc/README.md). Pass the `MockMvc`
instance from your Spring test to this helper.

```kotlin
import it.skrape.mockmvc.andExpectHtml
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get

fun checkSpring(mockMvc: MockMvc) {
    mockMvc.perform(get("/shows/tomorrow")).andExpectHtml { checkSchedule() }
}
```

Both helpers check the HTML sent by the server. If the page builds the listing in JavaScript,
[test the interaction in a browser](javascript.md) and check the resulting page instead.

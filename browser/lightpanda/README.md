# Lightpanda browser backend

Use the optional JVM artifact with Java 17 or newer.

```kotlin
dependencies {
    implementation("it.skrape:skrapeit-lightpanda:2.0.0")
}
```

```kotlin
import it.skrape.browser.lightpanda.LightpandaBackend
import java.nio.file.Path

val browser = LightpandaBackend(Path.of("/opt/lightpanda"))
```

Pass `browser` to `skrape(browser) { ... }` or `skrapeBlocking(browser) { ... }`.
Both entry points use the [same Actions DSL as CDP](../cdp/README.md).

Provide the Lightpanda executable for your platform. The runtime tests use version
1.0.7. Download it during packaging, verify its published checksum, and copy it into
your app distribution or Linux image. Configure the adapter with the deployed path.
Lightpanda supplies binaries for Linux and macOS on x86-64 and ARM64.
[Release binaries and checksums](https://github.com/lightpanda-io/browser/releases/expanded_assets/1.0.7)
· [Upstream licensing](https://github.com/lightpanda-io/browser/blob/1.0.7/LICENSING.md)

- Each call starts a separate Lightpanda process with telemetry disabled. The adapter closes
  that process when the call completes, times out or is cancelled.
- Rendering with zero actions or one selector wait returns HTTP status and headers. Interactive
  calls use the Lightpanda script runner and return the final HTML and URL.
- Selector actions target the top-level document. Lightpanda works for ordinary DOM and form
  workflows. Check your target pages for platform features such as WebGL and shadow DOM.
  [Website comparison](../../examples/browser-poc/README.md#live-website-comparison)

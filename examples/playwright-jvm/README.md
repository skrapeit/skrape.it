# Playwright JVM consumer and Linux runtime

This independent application uses the published `skrapeit-browser-playwright` and `skrapeit-browser-remote`
coordinates. It reads the title of a URL, serves render requests and runs a loopback smoke test.
The test submits one form, checks navigation metadata in `response`, then reads the same
snapshot with `extract { "#result" { text } }`.

From the skrape.it repository root, stage the Maven publications and package the application.

```sh
./gradlew -p browser/dom/worker bundleWorkers
./gradlew publishToMavenLocal -Dmaven.repo.local="$PWD/build/maven-smoke-test"
./gradlew -p examples/playwright-jvm installDist
```

The example resolves `2.0.0-SNAPSHOT` from that staging repository. Use `-PskrapeitVersion`
and `-PskrapeitRepository` to target a different staged release. On a JVM host, the example
prepares Chromium the first time it renders. For offline use, point it at a
[prepared Chromium cache](../../browser/playwright/README.md#provision-chromium).

```sh
examples/playwright-jvm/build/install/playwright-jvm/bin/playwright-jvm https://example.org/
```

## Docker

Build the image from the packaged application. The image installs the exact Chromium Headless
Shell selected by the application's Playwright dependency and the Linux libraries it needs.
It runs as an unprivileged user with Chromium sandboxing enabled.

```sh
docker build --tag skrape-playwright examples/playwright-jvm
./gradlew -p examples/playwright-jvm prepareSeccomp
seccomp="$PWD/examples/playwright-jvm/build/playwright-seccomp.json"
docker run --rm --init --network none --shm-size=256m \
  --security-opt "seccomp=$seccomp" skrape-playwright --smoke
```

The Gradle task prepares a pinned Docker baseline with the namespace operations Chromium needs
for sandboxing. The smoke check selects the renderer's `loopback` proxy profile.
Playwright opens `http://origin.test/page` and submits a form while external networking
is disabled. A local HTTP server verifies the proxy requests for both navigations.
To render a site from the container, pass its HTTP(S) URL
and use the container's normal network. [Playwright's Chromium sandbox setup](https://playwright.dev/java/docs/docker#crawling-and-scraping)

## Remote renderer

Set `SKRAPE_RENDER_TOKEN` to a secret and specify the initial origins in
`SKRAPE_RENDER_ORIGINS` as a comma-separated list. The executable's `--serve` mode listens
on port 8080 and binds to loopback by default. In Docker, bind inside the container and publish
the port to host loopback.

```sh
docker run --rm --init --shm-size=256m --security-opt "seccomp=$seccomp" \
  -e SKRAPE_RENDER_TOKEN -e SKRAPE_RENDER_ORIGINS=https://www.wikipedia.org \
  -e SKRAPE_RENDER_HOST=0.0.0.0 -p 127.0.0.1:8080:8080 skrape-playwright --serve
```

Use `RemoteBackend("http://127.0.0.1:8080/render", token)` from the client. The
[Remote module documentation](../../browser/remote/README.md) describes the client API,
private deployment and browser integration.

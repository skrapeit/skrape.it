plugins {
    id("kotlin-library-convention")
}

dependencies {
    api(projects.browser)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.playwright)
    testImplementation(projects.testUtils)
}

val runBrowserTests: Provider<Boolean> =
    providers.gradleProperty("playwrightTests").map(String::toBoolean).orElse(false)
tasks.test {
    useJUnitPlatform {
        if (!runBrowserTests.get()) excludeTags("playwright-runtime")
    }
}

tasks.register<JavaExec>("installChromium") {
    group = "browser"
    description = "Install the Chromium Headless Shell version used by this Playwright backend."
    classpath(sourceSets.main.map { it.runtimeClasspath })
    mainClass.set("com.microsoft.playwright.CLI")
    args("install", "--only-shell", "chromium")
}

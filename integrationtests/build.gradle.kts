plugins {
    id("kotlin-jvm-convention")
}

dependencies {
    testImplementation(libs.jetbrains.annotations)
    testImplementation(libs.kotlinx.html)
    testImplementation(projects.testUtils)
    testImplementation(rootProject)
    testImplementation(projects.browser.cdp)
    testImplementation(projects.browser.htmlunit)
    testImplementation(projects.browser.lightpanda)
    testImplementation(projects.browser.moli)
    testImplementation(libs.kotlinx.coroutines.core)
}

val runNativeBrowserTests: Provider<Boolean> =
    providers.gradleProperty("nativeBrowserTests").map(String::toBoolean).orElse(false)
val runMoliTests: Provider<Boolean> =
    providers.gradleProperty("moliTests").map(String::toBoolean).orElse(false)
tasks.test {
    useJUnitPlatform {
        if (!runNativeBrowserTests.get()) excludeTags("native-browser-runtime")
        if (!runMoliTests.get()) excludeTags("moli-runtime")
    }
}

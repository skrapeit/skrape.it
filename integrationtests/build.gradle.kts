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
    testImplementation(projects.browser.remote)
    testImplementation(libs.kotlinx.coroutines.core)
}

val runNativeBrowserTests: Provider<Boolean> =
    providers.gradleProperty("nativeBrowserTests").map(String::toBoolean).orElse(false)
val runBloodBrowserTests: Provider<Boolean> =
    providers.gradleProperty("bloodBrowserTests").map(String::toBoolean).orElse(false)
val runMoliTests: Provider<Boolean> =
    providers.gradleProperty("moliTests").map(String::toBoolean).orElse(false)
tasks.test {
    if (runBloodBrowserTests.get()) {
        val executable = providers.environmentVariable("SKRAPE_BLOOD").orNull
        require(!executable.isNullOrBlank()) { "Set SKRAPE_BLOOD to the Blood Browser executable" }
        inputs.file(executable)
    }
    useJUnitPlatform {
        if (!runNativeBrowserTests.get()) excludeTags("native-browser-runtime")
        if (!runBloodBrowserTests.get()) excludeTags("blood-browser-runtime")
        if (!runMoliTests.get()) excludeTags("moli-runtime")
    }
}

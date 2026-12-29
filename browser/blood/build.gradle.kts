plugins {
    id("kotlin-library-convention")
}

dependencies {
    api(projects.browser)
    implementation(projects.browser.cdp)
    implementation(libs.kotlinx.coroutines.core)
}

val bloodRuntime = providers.gradleProperty("bloodBrowserTests").map(String::toBoolean).orElse(false)
tasks.test {
    useJUnitPlatform {
        if (!bloodRuntime.get()) excludeTags("blood-managed-runtime")
    }
}

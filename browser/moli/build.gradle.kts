plugins {
    id("kotlin-library-convention")
}

dependencies {
    api(projects.browser)
    implementation(projects.browser.cdp)
    implementation(libs.commons.compress)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)
}

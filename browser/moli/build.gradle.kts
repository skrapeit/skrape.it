plugins {
    id("skrapeit.kotlin-library")
}

dependencies {
    api(projects.browser)
    implementation(libs.commons.compress)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)
}

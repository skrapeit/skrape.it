plugins {
    id("kotlin-library-convention")
}

dependencies {
    api(projects.browser)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)
}

kotlin.sourceSets.main { kotlin.srcDir("protocol") }

plugins {
    id("skrapeit.kotlin-library")
}

dependencies {
    api(projects.browser)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.htmlunit)

    testImplementation(projects.testUtils)
}

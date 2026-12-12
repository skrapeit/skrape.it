plugins {
    id("kotlin-library-convention")
}

dependencies {
    api(projects.fetcher.baseFetcher)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.htmlunit)
    api(libs.logback.classic)
    api(libs.log4j.over.slf4j)

    testImplementation(projects.testUtils)
}

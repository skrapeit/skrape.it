plugins {
    id("kotlin-jvm-convention")
}

dependencies {
    testImplementation(libs.jetbrains.annotations)
    testImplementation(projects.testUtils)
    testImplementation(projects.htmlParser)
    testImplementation(projects.assertions)
    testImplementation(projects.fetcher.baseFetcher)
    testImplementation(projects.browser.htmlunit)
    testImplementation(projects.fetcher.asyncFetcher)
    testImplementation(libs.kotlinx.coroutines.core)
}

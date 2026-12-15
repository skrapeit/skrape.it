plugins {
    id("kotlin-jvm-convention")
}

dependencies {
    compileOnly(projects.htmlParser)
    compileOnly(projects.browser)
    compileOnly(libs.kotlinx.coroutines.core)
    compileOnly(libs.junit.jupiter)
    compileOnly(libs.strikt.core)

    api(libs.wiremock)
    implementation(libs.okhttp.tls)

    implementation(libs.testcontainers)
    implementation(libs.testcontainers.junit.jupiter)

    testImplementation(libs.rest.assured.kotlin.extensions)
}

plugins {
    id("skrapeit.kotlin-library")
}

dependencies {
    api(projects.htmlParser)
    api(libs.ktor.client.core)
    testImplementation(libs.ktor.server.test.host)
}

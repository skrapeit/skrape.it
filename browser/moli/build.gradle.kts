plugins {
    id("kotlin-library-convention")
}

dependencies {
    api(projects.browser)
    implementation(projects.browser.cdp)
    implementation(libs.commons.compress)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)
    testImplementation(kotlin("test"))
}

// Run the embedded engine contracts on CI without downloading any mobile binaries.
kotlin.sourceSets {
    main { kotlin.srcDir("src/shared/kotlin") }
    test {
        kotlin.srcDirs("src/embeddedMain/kotlin", "../cdp/protocol")
        kotlin.srcDir("src/commonTest/kotlin")
    }
}

plugins {
    id("kotlin-multiplatform-library-convention")
    id("standalone-parser-targets")
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(projects.htmlParser)
        }
    }
}

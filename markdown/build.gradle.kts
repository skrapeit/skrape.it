plugins {
    id("skrapeit.kotlin-multiplatform")
    id("standalone-parser-targets")
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(projects.htmlParser)
        }
    }
}

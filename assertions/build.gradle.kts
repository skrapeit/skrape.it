plugins {
    id("skrapeit.kotlin-multiplatform")
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(projects.htmlParser)
            api(projects.dsl)
            api(projects.fetcher.base)
        }
    }
}

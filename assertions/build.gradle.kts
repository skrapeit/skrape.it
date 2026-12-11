plugins {
    id("kotlin-multiplatform-library-convention")
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(projects.htmlParser)
            api(projects.dsl)
            api(projects.fetcher.baseFetcher)
        }
    }
}

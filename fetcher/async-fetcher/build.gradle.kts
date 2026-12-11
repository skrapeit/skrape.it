plugins {
    id("kotlin-multiplatform-library-convention")
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(projects.fetcher.baseFetcher)
            api(libs.ktor.client.core)
            implementation(libs.ktor.client.engine.defaults)
        }
        jvmTest.dependencies {
            implementation(projects.testUtils)
        }
    }
}

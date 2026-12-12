plugins {
    id("kotlin-multiplatform-library-convention")
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(projects.fetcher.baseFetcher)
            api(projects.htmlParser)
            implementation(projects.dsl)
            implementation(libs.ktor.http)
        }
        jvmMain.dependencies {
            compileOnly(libs.jetbrains.annotations)
            implementation(libs.kotlinx.coroutines.core)
        }
    }
}

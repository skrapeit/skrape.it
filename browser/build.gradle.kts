plugins {
    id("kotlin-multiplatform-library-convention")
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(projects.fetcher.base)
            api(projects.htmlParser)
            implementation(projects.dsl)
            implementation(libs.ktor.http)
        }
        commonTest.dependencies {
            implementation(libs.kotlinx.coroutines.test)
        }
        jvmMain.dependencies {
            compileOnly(libs.jetbrains.annotations)
            implementation(libs.kotlinx.coroutines.core)
        }
    }
}

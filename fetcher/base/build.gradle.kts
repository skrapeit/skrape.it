plugins {
    id("kotlin-multiplatform-library-convention")
    id("desktop-contract-targets")
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(projects.dsl)
            implementation(libs.kotlinx.serialization.json)
            implementation(libs.ktor.http)
            implementation(libs.kotlinx.coroutines.core)
        }
        commonTest.dependencies {
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}

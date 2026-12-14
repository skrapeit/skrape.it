plugins {
    id("kotlin-multiplatform-library-convention")
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            implementation(projects.dsl)
            implementation(libs.ktor.http)
            implementation(libs.kotlinx.serialization.json)
        }
        jvmMain.dependencies {
            implementation(libs.kotlinx.coroutines.core)
        }
        commonTest.dependencies {
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}

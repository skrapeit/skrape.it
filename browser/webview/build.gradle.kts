plugins {
    id("kotlin-multiplatform-library-convention")
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(projects.browser)
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.kotlinx.serialization.json)
        }
        androidMain.dependencies {
            implementation(libs.kotlinx.coroutines.android)
        }
        jvmTest.dependencies {
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}

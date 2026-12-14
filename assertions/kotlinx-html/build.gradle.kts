plugins {
    id("kotlin-multiplatform-library-convention")
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(projects.assertions)
            api(libs.kotlinx.html)
        }
    }
}

plugins {
    id("skrapeit.kotlin-multiplatform")
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(projects.assertions)
            api(libs.kotlinx.html)
        }
    }
}

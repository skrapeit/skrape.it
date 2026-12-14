plugins {
    id("kotlin-multiplatform-library-convention")
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(projects.dsl)
            implementation(libs.ksoup)
        }
        jvmTest.dependencies {
            implementation(projects.testUtils)
        }
    }
}

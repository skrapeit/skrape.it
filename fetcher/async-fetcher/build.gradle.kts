plugins {
    id("kotlin-multiplatform-library-convention")
}

kotlin {
    applyDefaultHierarchyTemplate()
    sourceSets {
        val nonJsMain by creating {
            dependsOn(commonMain.get())
        }
        jvmMain.get().dependsOn(nonJsMain)
        named("androidMain") { dependsOn(nonJsMain) }
        named("iosMain") { dependsOn(nonJsMain) }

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

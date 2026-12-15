plugins {
    id("kotlin-multiplatform-library-convention")
}

kotlin {
    applyDefaultHierarchyTemplate()
    sourceSets {
        val nonJsMain by creating {
            dependsOn(commonMain.get())
        }
        val okHttpMain by creating {
            dependsOn(nonJsMain)
        }
        jvmMain.get().dependsOn(okHttpMain)
        named("androidMain") { dependsOn(okHttpMain) }
        named("iosMain") { dependsOn(nonJsMain) }

        commonMain.dependencies {
            api(projects.fetcher.base)
            api(libs.ktor.client.core)
            implementation(libs.ktor.client.engine.defaults)
        }
        jvmTest.dependencies {
            implementation(projects.testUtils)
        }
    }
}

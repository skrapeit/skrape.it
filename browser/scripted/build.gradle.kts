plugins {
    id("kotlin-multiplatform-library-convention")
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(projects.browser)
            implementation(libs.ktor.http)
            implementation(libs.kotlinx.coroutines.core)
        }
        commonTest.dependencies {
            implementation(libs.kotlinx.coroutines.test)
        }
        jvmMain {
            resources.srcDir("worker/build/bundle")
            dependencies { implementation(projects.fetcher.async) }
        }
        jvmTest.dependencies { implementation(projects.testUtils) }
    }
}

val scriptedTests = providers.gradleProperty("scriptedTests").orNull == "true"
tasks.named<Test>("jvmTest") {
    useJUnitPlatform {
        if (!scriptedTests) excludeTags("scripted-runtime")
    }
}

// Release builds cross-compile the three workers on Apple Silicon before publishing.
val verifyWorkers = tasks.register("verifyWorkers") {
    val directory = layout.projectDirectory.dir("worker/build/bundle/it/skrape/scripted")
    inputs.dir(directory)
    doLast {
        listOf("linuxArm64", "linuxX64", "macosArm64", "SHA256SUMS", "QUICKJS-LICENSE", "THIRD-PARTY-NOTICES.txt")
            .forEach { name ->
                check(directory.file(name).asFile.length() > 0) {
                    "Run bash browser/scripted/worker/build.sh before publishing"
                }
            }
    }
}

tasks.withType<AbstractPublishToMaven>().configureEach {
    dependsOn(verifyWorkers)
}

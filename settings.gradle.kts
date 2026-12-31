import kotlinx.kover.gradle.plugin.dsl.CoverageUnit

pluginManagement {
    includeBuild("build-logic")
    repositories {
        mavenCentral()
        gradlePluginPortal()
        google()
    }
}

plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version ("1.0.0")
    id("org.jetbrains.kotlinx.kover.aggregation") version "0.9.11"
}

rootProject.name = "skrapeit"

enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")

dependencyResolutionManagement {
    // Curl 3.6.3 fixes stale cancellations across reused transfers on Linux.
    if (providers.gradleProperty("nativeContracts").orNull == "true") {
        versionCatalogs.create("libs") {
            version("ktor", file("gradle/native-ktor.version").readText().trim())
        }
    }
    repositoriesMode.set(RepositoriesMode.PREFER_SETTINGS)
    repositories {
        mavenCentral()
        google()
        if (providers.gradleProperty("browserPoc").orNull == "true" &&
            providers.gradleProperty("browserPocGecko").orNull == "true"
        ) {
            maven("https://maven.mozilla.org/maven2/") {
                content { includeGroup("org.mozilla.geckoview") }
            }
        }
        if (providers.gradleProperty("browserPoc").orNull == "true" ||
            providers.gradleProperty("domTests").orNull == "true"
        ) {
            exclusiveContent {
                forRepository {
                    ivy("https://github.com/skrape-it/browser-fixtures/releases/download") {
                        patternLayout { artifact("v[revision]/[artifact]-[revision].[ext]") }
                        metadataSources { artifact() }
                    }
                }
                filter { includeModule("it.skrape", "browser-fixtures") }
            }
        }
        ivy("https://github.com/bytecodealliance/wasmtime/releases/download") {
            patternLayout { artifact("v[revision]/[artifact]-v[revision]-[classifier].[ext]") }
            metadataSources { artifact() }
            content { includeModule("bytecodealliance.wasmtime", "wasmtime") }
        }
        ivy("https://nodejs.org/dist") {
            patternLayout { artifact("v[revision]/[artifact](-v[revision]-[classifier]).[ext]") }
            metadataSources { artifact() }
            content { includeModule("org.nodejs", "node") }
        }
        ivy("https://github.com/yarnpkg/yarn/releases/download") {
            patternLayout { artifact("v[revision]/[artifact](-v[revision]).[ext]") }
            metadataSources { artifact() }
            content { includeModule("com.yarnpkg", "yarn") }
        }
        maven("https://central.sonatype.com/repository/maven-snapshots/") {
            mavenContent {
                snapshotsOnly()
            }
        }
    }
}

kover {
    enableCoverage()
    reports {
        // CI measures each browser module in the run that provisions its executable.
        if (providers.gradleProperty("playwrightTests").orNull != "true") {
            excludedProjects.add(":browser:playwright")
        }
        if (providers.gradleProperty("nativeBrowserTests").orNull != "true") {
            excludedProjects.addAll(":browser:cdp", ":browser:lightpanda")
        }
        if (providers.gradleProperty("moliTests").orNull != "true") {
            excludedProjects.add(":browser:moli")
        }
        verify {
            rule {
                bound {
                    minValue = 80
                    coverageUnits = CoverageUnit.LINE
                }
            }
        }
    }
}

include(":assertions")
include(":assertions:kotlinx-html")
include(":dsl")
include(":examples:scraping")
include(":fetcher:base")
include(":fetcher:async")
include(":browser:htmlunit")
include(":browser:dom")
include(":browser:playwright")
include(":browser:cdp")
include(":browser:lightpanda")
include(":browser:moli")
include(":browser:remote")
include(":browser:webview")
include(":html-parser")
// Keep the 2.0.0 release and desktop rehearsal publication sets unchanged (ADR 0008).
if (providers.gradleProperty("VERSION_NAME").get().endsWith("-SNAPSHOT")) {
    include(":browser:blood")
    include(":markdown")
}
include(":integrationtests")
include(":extension:ktor")
include(":extension:mock-mvc")
include(":test-utils")
include(":verification")
project(":verification").projectDir = file("tools/verification")

if (providers.gradleProperty("browserPoc").orNull == "true") {
    include(":examples:browser-poc")
}

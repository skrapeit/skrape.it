pluginManagement { includeBuild("../../build-logic") }

rootProject.name = "automation"

dependencyResolutionManagement {
    repositories { mavenCentral() }
    versionCatalogs {
        create("libs") { from(files("../../gradle/libs.versions.toml")) }
    }
}

include(":distribution")
project(":distribution").projectDir = file("../../cli/release")

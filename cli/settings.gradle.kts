pluginManagement {
    repositories {
        mavenCentral()
        gradlePluginPortal()
    }
}

rootProject.name = "skrape-cli"
include(":app", ":engine")

val repository = providers.gradleProperty("skrapeitRepository")
val version = providers.gradleProperty("skrapeitVersion")
require(repository.isPresent == version.isPresent) {
    "Provide both skrapeitRepository and skrapeitVersion to test staged artifacts, or neither to use this checkout."
}

dependencyResolutionManagement {
    versionCatalogs {
        create("libs") {
            from(files("../gradle/libs.versions.toml"))
            if (providers.gradleProperty("cliHttp").isPresent) {
                version("ktor", file("../gradle/native-ktor.version").readText().trim())
            }
        }
    }
    repositories {
        if (repository.isPresent) {
            exclusiveContent {
                forRepository { maven { url = uri(repository.get()) } }
                filter { includeGroup("it.skrape") }
            }
        }
        mavenCentral()
    }
}

if (!repository.isPresent) {
    // Published artifact names differ from the Gradle project names.
    includeBuild("..") {
        dependencySubstitution {
            substitute(module("it.skrape:skrapeit-html-parser")).using(project(":html-parser"))
            substitute(module("it.skrape:skrapeit-dsl")).using(project(":dsl"))
        }
    }
}

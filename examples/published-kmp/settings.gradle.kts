pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.PREFER_SETTINGS)
    repositories {
        exclusiveContent {
            forRepository {
                maven {
                    url = uri(providers.gradleProperty("skrapeitRepository").getOrElse("../../build/maven-smoke-test"))
                }
            }
            filter { includeGroup("it.skrape") }
        }
        google()
        mavenCentral()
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
    }
    versionCatalogs {
        create("libs") {
            from(files("../../gradle/libs.versions.toml"))
            if (providers.gradleProperty("nativeContracts").orNull == "true") {
                version("ktor", file("../../gradle/native-ktor.version").readText().trim())
            }
        }
    }
}

rootProject.name = "skrapeit-published-consumer"
include(":parser")
if (providers.gradleProperty("nativeContracts").orNull == "true") include(":contracts", ":http")

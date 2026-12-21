pluginManagement {
    repositories { mavenCentral() }
    resolutionStrategy.eachPlugin {
        if (requested.id.id == "org.jetbrains.kotlin.multiplatform") {
            useModule("org.jetbrains.kotlin:kotlin-gradle-plugin:${requested.version}")
        }
    }
}
rootProject.name = "dom-worker"

include(":runtime")
includeBuild("tools") { name = "dom-web" }

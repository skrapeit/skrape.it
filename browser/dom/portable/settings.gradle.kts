pluginManagement {
    repositories { mavenCentral(); google() }
    resolutionStrategy.eachPlugin {
        if (requested.id.id == "org.jetbrains.kotlin.multiplatform") {
            useModule("org.jetbrains.kotlin:kotlin-gradle-plugin:${requested.version}")
        }
    }
}
rootProject.name = "skrapeit-dom-portable"
include(":host")
includeBuild("../worker/tools") { name = "dom-web" }

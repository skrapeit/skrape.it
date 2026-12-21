plugins { kotlin("multiplatform") }

repositories { mavenCentral() }

kotlin {
    js {
        useEsModules()
        nodejs()
        binaries.executable()
    }
    sourceSets {
        commonMain {
            kotlin.srcDir("../../worker/src/commonMain/kotlin")
            kotlin.srcDir("../../worker/runtime/src/commonMain/kotlin")
            kotlin.srcDir("../../protocol")
            kotlin.srcDir("../../../../html-parser/src/commonMain/kotlin/it/skrape/internal")
            kotlin.exclude("BuiltInParser.kt")
        }
    }
}

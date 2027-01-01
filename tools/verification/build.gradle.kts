plugins {
    id("kotlin-jvm-convention")
    application
}

dependencies {
    implementation(libs.kotlinx.serialization.json)
}

application {
    mainClass.set("it.skrape.verification.FixtureServerKt")
}

val stagedRepository = providers.gradleProperty("skrapeitRepository")
    .orElse(rootProject.layout.buildDirectory.dir("maven-smoke-test").map { it.asFile.absolutePath })
val stagedVersion = providers.gradleProperty("skrapeitVersion").orElse(providers.gradleProperty("VERSION_NAME"))

// Only runs with the regular Maven repository from the staging job.
tasks.test {
    val version = providers.gradleProperty("testStagedVersion").orNull
    if (!version.isNullOrBlank()) {
        workingDir(rootDir)
        inputs.dir(stagedRepository.get())
        inputs.files(
            rootProject.file("html-parser/src/commonMain/resources/META-INF/skrapeit-html-parser/THIRD-PARTY-NOTICES.txt"),
            rootProject.file("browser/dom/worker/QUICKJS-LICENSE"),
            rootProject.file("browser/dom/worker/POLYWASM-LICENSE"),
        )
        systemProperty("stagedVersion", version)
        systemProperty("expectedWsVersion", libs.versions.npmWs.get())
        systemProperty("stagedRepository", stagedRepository.get())
    }
}

fun registerCheck(name: String, entry: String, vararg arguments: String) = tasks.register<JavaExec>(name) {
    group = "verification"
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("it.skrape.verification.${entry}Kt")
    workingDir(rootDir)
    args(*arguments)
}

registerCheck("verifyPublication", "Publication", stagedRepository.get(), stagedVersion.get())
registerCheck(
    "verifyReleasePublication", "Publication", stagedRepository.get(), stagedVersion.get(),
    "--release-manifest", rootProject.layout.buildDirectory.file("verified-release.json").get().asFile.absolutePath,
)
registerCheck(
    "verifyNativeContracts", "Publication",
    rootProject.layout.buildDirectory.dir("native-contracts").get().asFile.absolutePath,
    "0.0.0-native-contracts", "--native-contracts",
)
registerCheck("verifyReturnValues", "ReturnValues", stagedRepository.get(), stagedVersion.get())
val consumerTarget = providers.gradleProperty("consumerTarget").getOrElse("portable")
registerCheck("verifyConsumerResults", "ConsumerResults", consumerTarget)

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

fun registerCheck(name: String, entry: String, vararg arguments: String) = tasks.register<JavaExec>(name) {
    group = "verification"
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("it.skrape.verification.${entry}Kt")
    workingDir(rootDir)
    args(*arguments)
}

registerCheck("verifyPublication", "Publication", stagedRepository.get(), stagedVersion.get())
registerCheck(
    "verifyNativeContracts", "Publication",
    rootProject.layout.buildDirectory.dir("native-contracts").get().asFile.absolutePath,
    "0.0.0-native-contracts", "--native-contracts",
)
registerCheck("verifyReturnValues", "ReturnValues", stagedRepository.get(), stagedVersion.get())
val consumerTarget = providers.gradleProperty("consumerTarget").getOrElse("portable")
registerCheck("verifyConsumerResults", "ConsumerResults", consumerTarget)

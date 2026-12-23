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

val moliVariant = if (providers.gradleProperty("moliMobile").orNull == "true") "mobile" else "jvm"
registerCheck("verifyPublication", "Publication", stagedRepository.get(), stagedVersion.get(), moliVariant)
registerCheck("verifyMoliPublication", "Publication", stagedRepository.get(), stagedVersion.get(), "moli-only")
registerCheck("verifyReturnValues", "ReturnValues", stagedRepository.get(), stagedVersion.get())
val consumerTarget = providers.gradleProperty("consumerTarget").getOrElse("portable")
registerCheck("verifyConsumerResults", "ConsumerResults", consumerTarget)

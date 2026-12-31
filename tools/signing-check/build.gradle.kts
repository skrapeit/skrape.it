// Deliberately isolated. Only the built-in Gradle signing plugin receives the secrets.
plugins { signing }

val challenge = layout.buildDirectory.file("challenge.txt")
val prepareChallenge = tasks.register("prepareChallenge") {
    val run = providers.environmentVariable("GITHUB_RUN_ID")
    val attempt = providers.environmentVariable("GITHUB_RUN_ATTEMPT")
    val sha = providers.environmentVariable("GITHUB_SHA")
    doLast {
        challenge.get().asFile.apply {
            parentFile.mkdirs()
            writeText("skrape.it signing test only\nRun ${run.get()}, attempt ${attempt.get()}, commit ${sha.get()}\n")
        }
    }
}

tasks.register<Sign>("signChallenge") {
    signing.useInMemoryPgpKeys(
        providers.gradleProperty("signingInMemoryKeyId").get().also { require(it.isNotBlank()) },
        providers.gradleProperty("signingInMemoryKey").get(),
        providers.gradleProperty("signingInMemoryKeyPassword").getOrElse(""),
    )
    dependsOn(prepareChallenge)
    sign(challenge.get().asFile)
}

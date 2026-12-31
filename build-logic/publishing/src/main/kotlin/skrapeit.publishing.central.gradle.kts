import it.skrape.publishing.releaseCommand

plugins { java }

val runtime = sourceSets.main.get().runtimeClasspath
releaseCommand("prepareCentral", "CentralBundleKt", runtime)
releaseCommand("verifyChallenge", "SignaturesKt", runtime)

// Privileged CI steps execute compiled classes only. No build or plugin gets the upload credentials.
tasks.register<Sync>("installTools") {
    from(sourceSets.main.get().output)
    into("lib") { from(configurations.runtimeClasspath) }
    into(layout.buildDirectory.dir("runtime"))
}

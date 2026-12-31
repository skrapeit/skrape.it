plugins {
    alias(libs.plugins.kotlinJvm)
}

dependencies {
    // Strict duplicate detection and exact decimal measurements in the benchmark reports.
    implementation("com.fasterxml.jackson.core:jackson-databind:2.22.4")
    implementation(libs.commons.compress)
    testImplementation(libs.kotlinx.coroutines.core)
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.strikt.core)
    testRuntimeOnly(libs.junit.platform.launcher)
}

val checkout = rootDir.parentFile.parentFile
tasks.test {
    useJUnitPlatform()
    workingDir(checkout)
    // Includes checks on tracked files and workflow wiring outside this build.
    outputs.upToDateWhen { false }
    exclude("SelfHostTest*")
}

tasks.register<Test>("testSelfHost") {
    group = "verification"
    description = "Run the self-host experiment against a standalone native executable."
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    useJUnitPlatform()
    include("SelfHostTest*")
    workingDir(checkout)
    inputs.file(providers.environmentVariable("SELF_HOST_BINARY").map { checkout.resolve(it) })
    outputs.upToDateWhen { false }
}

fun command(name: String, entry: String) = tasks.register<JavaExec>(name) {
    group = "automation"
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set(entry)
    workingDir(checkout)
    maxHeapSize = "768m"
}

command("prepareCentral", "CentralBundleKt")
command("verifyChallenge", "SignaturesKt")
command("checkReports", "ReportsKt")
command("ciScope", "ScopeKt")
command("iosSmoke", "IosSmokeKt")
command("workerTrial", "WorkerTrialKt")
command("browserBudgets", "BudgetsKt")
command("libraryBase", "HistoryKt")
command("checkCandidate", "CandidateKt")

val stageNative = command("stageNative", "NativeContractsKt")
command("checkNativeDom", "NativeDomKt")
command("checkNativeOnline", "NativeOnlineKt")
command("checkCliHttp", "CliHttpKt")
command("checkCliDom", "CliDomKt")
val prepareCliProbes = command("prepareCliProbes", "ProbesKt")
// Signing starts from a clean checkout. CI may already have staged the native modules in an earlier step.
prepareCliProbes.configure { mustRunAfter(stageNative) }
command("checkCliDownload", "QualifyCliKt")
command("stageCliDistribution", "DistributionKt")
command("checkCliBrew", "BrewTestKt")
command("stageCliDraft", "CliDraftKt")
command("verifyCliDraft", "CliDraftKt").configure { args("verify") }
command("rehearseMacDisk", "MacDiskKt")
command("signMacPreview", "MacDiskKt").configure {
    args("sign")
    dependsOn(stageNative, prepareCliProbes)
}
command("buildStagedCli", "BuildCliKt")
command("buildCli", "BuildCliKt").configure { dependsOn(stageNative) }
command("stagePilots", "PilotsKt")
command("stageCliAgents", "AgentPackagesKt")
command("packagePreview", "PreviewKt")
command("verifyPreview", "PreviewKt").configure { args("verify") }

// Run privileged operations with just the compiled classes and runtime jars.
tasks.register<Sync>("installTools") {
    from(sourceSets.main.get().output)
    into("lib") { from(configurations.runtimeClasspath) }
    into(layout.buildDirectory.dir("runtime"))
}

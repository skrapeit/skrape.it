import java.io.File

internal fun linkCli(variant: String, vararg options: String) {
    val args = buildList {
        add("--max-workers=3")
        addAll(options)
        if (variant == "embedded-public") cliTargets.forEach { add(":app:${it}Components") }
        add(":app:linkReleaseExecutableMacosArm64")
        add(":app:linkReleaseExecutableLinuxX64")
    }
    gradle(File("cli"), *args.toTypedArray())
    // Linking the next variant may replace the entire releaseExecutable directory.
    for (target in cliTargets) {
        val binary = File(APP, "bin/$target/releaseExecutable/skrape-$variant.kexe")
        binary.copyExecutable(File("cli/build/linked/$target", binary.name))
    }
}

internal fun combinedCli(single: Boolean, candidate: String? = null) {
    checkMac()
    images()
    if (!single) {
        linkCli("companion", "-PcliDom=companion")
        linkCli("embedded", "-PcliDom=embedded")
    }
    val version = candidate?.let { arrayOf("-PcliRelease=$it") } ?: emptyArray()
    linkCli("embedded-public", "-PcliDom=embedded", "-PcliHttp=public", *version)
    val built = File(APP, "generated/buildInfo/identity.txt").readLines().first()
    val tag = "cli-v${candidate ?: built}"
    val commit = if (candidate == null) "local" else execute("git", "rev-parse", "HEAD")
    temporary("cli-rehearsal") { temp ->
        val key = RehearsalKey()
        for (target in cliTargets) {
            val cli = CliPackage(target, tag, commit, combined = true)
            packageDom(cli, single, temp, key)
        }
    }
    val options = when {
        single -> arrayOf("--single")
        System.getenv("CLI_QUALIFY") == "true" -> arrayOf("--qualify")
        else -> emptyArray()
    }
    runTool("python3", "-B", "check.py", "macosArm64", *options, directory = testDir("macosArm64", "dom-cli"))
    println("Verified executable at cli/build/linked/macosArm64/skrape-embedded-public.kexe")
    println("Archives at cli/build/packages/$tag")
}

fun main() = combinedCli(single = true)

import java.io.File

fun main() {
    combinedCli(single = false, candidate = System.getenv("CLI_CANDIDATE")?.takeIf(String::isNotEmpty))

    // The loopback resolver is confined to this unarchived test executable.
    linkCli("embedded-fixture", "-PcliDom=embedded", "-PcliHttp=fixture")
    for (target in cliTargets) {
        val dir = testDir(target, "dom-online")
        for (kind in listOf("public", "fixture")) {
            File("cli/build/linked/$target/skrape-embedded-$kind.kexe").copyExecutable(dir.resolve("skrape-$kind"))
        }
        for (name in shopB + listOf("online.py", "jobs.py", "live.py")) dir.copyFrom(File("cli/dom", name))
        dir.copyFrom(File("cli/examples/four-shops/fixtures"), File("cli/examples/four-shops/policy.py"))
    }
    val dir = testDir("macosArm64", "dom-online")
    runTool("python3", "online.py", "./skrape-fixture", "./skrape-public", directory = dir)
    for (test in listOf("jobs.py", "live.py")) runTool("python3", "-B", test, "./skrape-fixture", directory = dir)
}

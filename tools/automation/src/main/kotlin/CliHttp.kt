import java.io.File

fun main() {
    for (kind in listOf("public", "fixture")) {
        gradle(File("cli"), "--max-workers=3", "-PcliHttp=$kind", ":app:macosArm64Test", ":app:linkDebugTestLinuxX64",
            ":app:linkDebugExecutableMacosArm64", ":app:linkDebugExecutableLinuxX64")
        for (target in cliTargets) {
            val dir = testDir(target, "cli-http")
            File(APP, "bin/$target/debugExecutable/skrape-$kind.kexe").copyExecutable(dir.resolve("skrape-$kind"))
            dir.copyFrom(File("cli/http/check.py"), File("cli/http/listings.py"), consumer.resolve("online/quote.html"))
            if (kind == "public" && target == "linuxX64") {
                File(APP, "bin/linuxX64/debugTest/test.kexe").copyExecutable(dir.resolve("policy"))
            }
        }
    }
    val dir = testDir("macosArm64", "cli-http")
    runTool("otool", "-L", "./skrape-public", directory = dir)
    runTool("python3", "check.py", "./skrape-public", "./skrape-fixture", "quote.html", directory = dir)
    runTool("python3", "-B", "listings.py", "./skrape-fixture", directory = dir)
}

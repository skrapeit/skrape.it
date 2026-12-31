import java.io.File

fun main() {
    gradle(consumer, "-PnativeContracts=true", ":contracts:linkDebugExecutableMacosArm64",
        ":contracts:linkDebugExecutableLinuxX64", ":contracts:linkDebugExecutableLinuxArm64")
    val sample = consumer.resolve("contracts")
    val workers = File("browser/dom/worker/build/bundle/$RESOURCES")
    for (target in targets) {
        val dir = testDir(target, "dom-worker")
        sample.resolve("build/bin/$target/debugExecutable/offline.kexe").copyExecutable(dir.resolve("offline"))
        dir.copyFrom(workers.resolve(target), workers.resolve("SHA256SUMS"), sample.resolve("fixtures/reply.c"), sample.resolve("check-worker.sh"))
    }
    runTool("bash", "check-worker.sh", "macosArm64", directory = testDir("macosArm64", "dom-worker"))
}

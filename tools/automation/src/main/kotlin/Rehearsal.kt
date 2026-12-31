import java.io.File
import java.security.KeyPairGenerator
import java.security.Signature
import java.util.Base64

// A disposable key exercises consumer verification without a publisher identity.
internal class RehearsalKey {
    private val keys = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()

    fun writePublic(file: File) {
        val encoded = Base64.getMimeEncoder(64, byteArrayOf(10)).encodeToString(keys.public.encoded)
        file.writeText("-----BEGIN PUBLIC KEY-----\n$encoded\n-----END PUBLIC KEY-----\n")
    }

    fun sign(data: ByteArray): ByteArray {
        val signer = Signature.getInstance("SHA256withRSA")
        signer.initSign(keys.private)
        signer.update(data)
        val signature = signer.sign()
        signer.initVerify(keys.public)
        signer.update(data)
        check(signer.verify(signature))
        signer.update(data)
        signer.update(1.toByte())
        check(!signer.verify(signature))
        return signature
    }
}

private fun prepareHarness(output: File, key: RehearsalKey) {
    output.mkdirs()
    key.writePublic(output.resolve("rehearsal.pub"))
    for (name in shopB + listOf("check.py", "live.py", "online.py", "qualify.py")) output.copyFrom(File("cli/dom", name))
}

private fun signForHarness(archive: File, key: RehearsalKey) {
    val bytes = archive.readBytes()
    archive.resolveSibling("${archive.name}.sig").writeBytes(key.sign(bytes))
    archive.resolveSibling(archive.name.removeSuffix(".tar.gz") + ".sha256").writeText("${bytes.digest()}  ${archive.name}\n")
}

internal fun checkMacArchive(cli: CliPackage, assets: File, output: File) {
    val key = RehearsalKey()
    prepareHarness(output, key)
    assets.resolve("${cli.base}.json").copyTo(output.resolve("manifest.json"))
    val archive = assets.resolve("${cli.base}.tar.gz").copyTo(output.resolve("skrape-single-${cli.target}.tar.gz"))
    signForHarness(archive, key)
    runTool("python3", "-B", "check.py", cli.target, "--single", directory = output)
}

internal fun packageDom(cli: CliPackage, single: Boolean, temp: File, key: RehearsalKey) {
    val target = cli.target
    val output = testDir(target, "dom-cli")
    prepareHarness(output, key)
    val assets = temp.resolve(target)
    val stage = temp.resolve("$target-single")
    cli.assemble(assets)
    cli.assemble(assets, stage)
    output.resolve("manifest.json").writeBytes(assets.resolve("${cli.base}.json").readBytes())
    assets.copyRecursively(File("cli/build/packages/${cli.tag}"), overwrite = true)
    val kinds = if (single) listOf("single") else listOf("single", "companion", "embedded")
    val worker = File("cli/build/dom/payload/$target/skrape-worker")
    if (target == "macosArm64") runTool("codesign", "--verify", "--strict", worker.path)
    for (kind in kinds) {
        val archive = output.resolve("skrape-$kind-$target.tar.gz")
        val binary = if (kind == "single") stage.resolve("skrape") else File("cli/build/linked/$target/skrape-$kind.kexe")
        if (target == "macosArm64") runTool("codesign", "--verify", "--strict", binary.path)
        if (kind == "single") {
            assets.resolve("${cli.base}.tar.gz").copyTo(archive, overwrite = true)
        } else {
            val included = setOf("notices", "kotlin-native-licenses", "LICENSE", "CLI-NOTICES.txt", "THIRD-PARTY-NOTICES.txt", "native.sb", "lockdown.c")
            val files = stage.walk().filter(File::isFile).map { it.relativeTo(stage).invariantSeparatorsPath }
                .filter { it.substringBefore('/') in included }.associateWith { stage.resolve(it).readBytes() }.toMutableMap()
            files["skrape"] = binary.readBytes()
            if (kind == "companion") files["skrape-worker"] = worker.readBytes()
            val local = temp.resolve(archive.name)
            packTar(local, files)
            local.copyTo(archive, overwrite = true)
        }
        signForHarness(archive, key)
    }
}

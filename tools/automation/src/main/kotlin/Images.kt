import java.io.File

private val hex = HexFormat { bytes { bytePrefix = "\\x" } }

internal fun imageHeader(directory: File, bytes: ByteArray, embedded: Boolean) {
    directory.mkdirs()
    directory.resolve("image.h").bufferedWriter().use { out ->
        out.appendLine("#define CLI_DIGEST \"${bytes.digest()}\"")
        out.appendLine("#define CLI_LENGTH ${bytes.size}")
        out.appendLine("#define CLI_EMBEDDED ${if (embedded) 1 else 0}")
        if (embedded) {
            out.appendLine("static const unsigned char cli_image[] =")
            for (start in bytes.indices step 256) {
                out.appendLine("\"" + bytes.toHexString(start, minOf(start + 256, bytes.size), hex) + "\"")
            }
            out.appendLine(";")
        }
    }
}

internal fun images(signer: DeveloperId? = null) = workerJar(repository).use { jar ->
    val root = File("cli/build/dom")
    for (target in cliTargets) {
        val payload = root.resolve("payload/$target").apply { mkdirs() }
        val worker = payload.resolve("skrape-worker")
        worker.writeBytes(jar.worker(target))
        if (target == "macosArm64") signer?.sign(worker)
        // The signed bytes are what the host must verify and the SBOM must describe.
        val bytes = worker.readBytes()
        for (layout in listOf("companion", "embedded")) {
            imageHeader(root.resolve("$layout/$target"), bytes, layout == "embedded")
        }
        notices.forEach { payload.resolve(it).writeBytes(jar.resource(it)) }
    }
}

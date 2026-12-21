// Both renderers use the same lockfile, tool installation and strict TypeScript check.
plugins { base }

val worker = layout.projectDirectory.dir("..")
val tools = layout.buildDirectory.dir("tools").get().asFile
val modules = tools.resolve("node_modules")
val installTools by tasks.registering(Exec::class) {
    val destination = tools
    val manifests = listOf("package.json", "package-lock.json").map { worker.file(it).asFile }
    inputs.files(manifests)
    outputs.dir(tools)
    doFirst {
        manifests.forEach { it.copyTo(destination.resolve(it.name), overwrite = true) }
    }
    commandLine("npm", "ci", "--prefix", tools, "--ignore-scripts", "--include=dev", "--no-audit", "--no-fund")
}

val sources = worker.asFileTree.matching { include("bootstrap.ts", "web/**/*.ts", "tsconfig.json") }
val tsc = modules.resolve("typescript/bin/tsc")
val typeCheckWeb by tasks.registering(Exec::class) {
    dependsOn(installTools)
    val config = worker.file("tsconfig.json")
    inputs.files(sources, tsc, modules.resolve("typescript/lib"))
    val state = layout.buildDirectory.file("web.tsbuildinfo").get().asFile
    outputs.file(state)
    commandLine("node", tsc, "--project", config.asFile, "--incremental", "--tsBuildInfoFile", state)
}

fun bundle(name: String, minify: Boolean) = tasks.register<Exec>("bundle${name.replaceFirstChar(Char::uppercase)}") {
    dependsOn(typeCheckWeb)
    val esbuild = modules.resolve("esbuild-wasm/bin/esbuild")
    val output = layout.buildDirectory.file("$name.js").get().asFile
    inputs.files(sources, modules.resolve("esbuild-wasm"))
    outputs.file(output)
    workingDir(worker)
    commandLine("node", esbuild, "bootstrap.ts", "--bundle", "--platform=neutral", "--target=es2022",
        "--format=iife", "--outfile=$output")
    if (minify) args("--minify")
}

bundle("bootstrap", minify = false)
bundle("web", minify = true)

// QuickJS evaluates this module lazily as a synchronous expression.
tasks.register<Exec>("bundleWasm") {
    dependsOn(installTools)
    val polywasm = modules.resolve("polywasm/index.min.js")
    val output = layout.buildDirectory.file("wasm.js").get().asFile
    val source = temporaryDir.resolve("polywasm.js")
    val compiled = temporaryDir.resolve("cjs")
    inputs.files(polywasm, tsc, modules.resolve("typescript/lib"))
    outputs.file(output)
    // Outside the package's "type": "module" scope tsc emits CommonJS.
    doFirst { polywasm.copyTo(source, overwrite = true) }
    commandLine("node", tsc, "--allowJs", "--target", "es2022", "--module", "commonjs", "--outDir", compiled, source)
    doLast {
        val script = compiled.resolve(source.name).readText()
        output.writeText("(() => { const exports = {};\n$script\nreturn exports.WebAssembly })()")
    }
}

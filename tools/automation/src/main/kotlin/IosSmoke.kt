import java.io.File

fun main() {
    checkMac()
    val device = System.getenv("IOS_DEVICE") ?: "booted"
    val example = File("examples/browser-poc")
    val sources = example.resolve("ios-smoke")
    val app = example.resolve("build/ios-smoke/BrowserPocSmoke.app").apply { mkdirs() }
    val id = "it.skrape.browserpoc.smoke"
    runTool("./gradlew", "-PbrowserPoc=true", ":examples:browser-poc:linkDebugFrameworkIosSimulatorArm64")
    app.copyFrom(sources.resolve("Info.plist"))
    runTool("xcrun", "--sdk", "iphonesimulator", "swiftc", "-parse-as-library", "-target", "arm64-apple-ios18.0-simulator",
        "-Xlinker", "-dead_strip", "-Xlinker", "-weak_framework", "-Xlinker", "CoreGraphics",
        "-F", "$example/build/bin/iosSimulatorArm64/debugFramework", "-framework", "BrowserPoc",
        "$sources/App.swift", "-o", "$app/BrowserPocSmoke")
    runTool("xcrun", "simctl", "install", device, app.path)
    try {
        val launch = ProcessBuilder("xcrun", "simctl", "launch", "--console-pty", device, id).redirectErrorStream(true).start()
        val message = launch.inputStream.bufferedReader().use { it.readText() }
        println(message)
        check(launch.waitFor() == 0 && "PASS: WKWebView" in message)
    } finally {
        runTool("xcrun", "simctl", "uninstall", device, id)
    }
}

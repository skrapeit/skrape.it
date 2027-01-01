// A subproject of tools/automation. The CLI and the library do not depend on these tools.
plugins {
    id("skrapeit.publishing.native")
    id("skrapeit.publishing.homebrew")
    id("skrapeit.publishing.npm")
    id("skrapeit.publishing.mcp")
}

dependencies {
    releaseTools(project(":"))
}

skrapePublishing {
    executable = "skrape"
    release = layout.projectDirectory.file("agents/release.json")
    homebrew { tap = "skrape-it/tap" }
    npm { scope = "@skrapeit" }
    mcp {
        name = "io.github.skrapeit/skrape"
        registryVersion = "0.2.0-1"
    }
}

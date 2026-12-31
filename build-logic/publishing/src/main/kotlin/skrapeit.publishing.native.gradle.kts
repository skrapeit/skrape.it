import it.skrape.publishing.releaseCommand

plugins { id("skrapeit.publishing.base") }

releaseCommand("packagePreview", "PreviewKt")
releaseCommand("verifyPreview", "PreviewKt") { args("verify") }
releaseCommand("checkCliDownload", "QualifyCliKt")
releaseCommand("stageCliDraft", "CliDraftKt")
releaseCommand("verifyCliDraft", "CliDraftKt") { args("verify") }
releaseCommand("rehearseMacDisk", "MacDiskKt")

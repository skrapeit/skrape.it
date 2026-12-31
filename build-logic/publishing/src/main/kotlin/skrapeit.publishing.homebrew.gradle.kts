import it.skrape.publishing.SkrapePublishing
import it.skrape.publishing.TapArguments
import it.skrape.publishing.releaseCommand

plugins { id("skrapeit.publishing.base") }

val settings = extensions.getByType<SkrapePublishing>()
releaseCommand("stageCliDistribution", "DistributionKt") {
    argumentProviders.add(TapArguments(settings))
}
releaseCommand("checkCliBrew", "BrewTestKt") {
    argumentProviders.add(TapArguments(settings))
}

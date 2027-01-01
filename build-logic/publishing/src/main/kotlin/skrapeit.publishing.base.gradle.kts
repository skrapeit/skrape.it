import it.skrape.publishing.SkrapePublishing

plugins { base }

extensions.create<SkrapePublishing>("skrapePublishing")

val releaseTools by configurations.dependencyScope("releaseTools")
configurations.resolvable("releaseRuntime") {
    extendsFrom(releaseTools)
    attributes {
        attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
        attribute(LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE, objects.named(LibraryElements.JAR))
    }
}

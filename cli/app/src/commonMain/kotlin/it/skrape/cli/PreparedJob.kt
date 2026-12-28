package it.skrape.cli

internal class PreparedJob(
    val manifest: String,
    val sources: List<Job.Source>,
    private val recipes: Map<String, Recipe>,
    private val load: (String, Int) -> String,
) {
    fun recipe(source: Job.Source) = recipes.getValue(source.recipe)
    fun read(source: Job.Source) = load(source.file, DOCUMENT_BYTES)
}

internal fun withPreparedJob(
    path: String,
    run: (PreparedJob) -> Int,
): Int = withJobFiles(path) { manifest, read, inspect ->
    val job = Job.parse(manifest)
    val pages = job.sources.map { it.file.lowercase() }.toSet()
    val name = path.substringAfterLast('/').lowercase()
    if (name in pages || job.sources.any { it.recipe.lowercase() in pages || it.recipe.lowercase() == name }) {
        return@withJobFiles preflight("DENIED", "/sources")
    }
    for (source in job.sources) {
        try {
            inspect(source.file)
            inspect(source.recipe)
        } catch (error: InputFailure) {
            return@withJobFiles preflight(error.reason.name, source = source.id)
        }
    }
    val recipes = mutableMapOf<String, Recipe>()
    for (source in job.sources) {
        try {
            if (source.recipe !in recipes) {
                recipes[source.recipe] = Recipe.parse(read(source.recipe, DEFINITION_BYTES))
            }
        } catch (error: DefinitionException) {
            return@withJobFiles preflight(error.code.name, error.pointer, source.id)
        } catch (error: InputFailure) {
            return@withJobFiles preflight(error.reason.name, source = source.id)
        }
    }
    run(PreparedJob(manifest, job.sources, recipes, read))
}

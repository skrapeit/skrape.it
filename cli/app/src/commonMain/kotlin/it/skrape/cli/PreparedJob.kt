package it.skrape.cli

internal class PreparedJob(
    val manifest: String,
    val id: String,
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
    val recipes = mutableMapOf<String, Recipe>()
    for (source in job.sources) {
        try {
            val recipe = source.recipe.lowercase()
            if (source.file.lowercase() == name || recipe == name || recipe in pages) {
                return@withJobFiles preflight("DENIED", "/sources", source.id)
            }
            inspect(source.file)
            inspect(source.recipe)
            if (source.recipe !in recipes) {
                recipes[source.recipe] = Recipe.parse(read(source.recipe, DEFINITION_BYTES))
            }
        } catch (error: DefinitionException) {
            return@withJobFiles preflight(error.code.name, error.pointer, source.id)
        } catch (error: InputFailure) {
            return@withJobFiles preflight(error.reason.name, source = source.id)
        }
    }
    run(PreparedJob(manifest, job.id, job.sources, recipes, read))
}

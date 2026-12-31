package it.skrape.cli

internal class PreparedJob(
    val manifest: String,
    val id: String,
    val sources: List<Job.Source>,
    private val recipes: Map<String, Recipe>,
    private val load: (String, Int) -> String,
) {
    fun bindPlan(path: String?, parameters: List<String>): PlannedJob? {
        if (path == null && parameters.isEmpty()) return null
        // Never fan out a plan to a second source or infer a network grant.
        if (path == null || sources.size != 1) throw InputFailure(InputError.INVALID_INPUT)
        val actions = checkNotNull(plan(path, emptyList(), parameters))
        val provider = browser()
        if (provider.render == null) throw ReplayFailure("CAPABILITY_UNAVAILABLE")
        return PlannedJob(provider, actions)
    }

    fun recipe(source: Job.Source) = recipes.getValue(source.recipe)
    fun read(source: Job.Source) = load(source.file, DOCUMENT_BYTES)
}

internal class PlannedJob(val provider: BrowserProvider, val actions: ActionPlan) {
    private val render = checkNotNull(provider.render)
    fun render(html: String): Snapshot = render(html, null, actions)
}

internal fun withJobPlan(
    path: String,
    localPlan: String?,
    parameters: List<String>,
    run: (PreparedJob, PlannedJob?) -> Int,
): Int {
    // A build without DOM support must reject the request before opening any job files.
    if (!domPackaged && (localPlan != null || parameters.isNotEmpty())) return preflight("CAPABILITY_UNAVAILABLE")
    return withPreparedJob(path) { job -> run(job, job.bindPlan(localPlan, parameters)) }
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

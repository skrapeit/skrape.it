package it.skrape.cli

import kotlinx.serialization.json.*

internal class ActionProof(val plan: String, val checkpoints: String) {
    val last: JsonElement? get() = readDefinition(checkpoints)["observations"]?.jsonArray?.lastOrNull()

    // Offline replay validates the receipt and final DOM. It never replays input events.
    fun verify(finalDigest: String) {
        val steps = parseSteps(readDefinition(plan))
        val receipt = readDefinition(checkpoints)
        fun check(matches: Boolean) {
            if (!matches) throw ReplayFailure("INPUT_CHANGED", "/checkpoints")
        }
        check(receipt.keys == setOf("planSha256", "observations"))
        check(receipt["planSha256"] == JsonPrimitive(plan.digest()))
        val observations = receipt["observations"] as? JsonArray ?: throw ReplayFailure("INPUT_CHANGED")
        check(observations.size == steps.size)
        steps.forEachIndexed { index, step ->
            val observed = observations[index] as? JsonObject ?: throw ReplayFailure("INPUT_CHANGED")
            val digest = observed["htmlSha256"] as? JsonPrimitive ?: throw ReplayFailure("INPUT_CHANGED")
            check(digest.isString && Regex("[a-f0-9]{64}").matches(digest.content))
            check(observed == checkpoint(index, step, digest.content))
            if (index == steps.lastIndex) check(digest.content == finalDigest)
        }
    }
}

internal fun checkpoint(index: Int, step: Action, digest: String): JsonObject = buildJsonObject {
    put("step", index + 1)
    put("type", step.operation.name.lowercase())
    if (step.operation != Operation.ENTER) put("matched", 1)
    put("htmlSha256", digest)
}

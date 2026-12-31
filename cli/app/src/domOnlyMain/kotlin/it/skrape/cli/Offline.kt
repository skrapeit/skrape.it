package it.skrape.cli

import it.skrape.browser.dom.DomWorker

internal suspend fun DomWorker.connected(url: String, client: SessionClient): Nothing =
    throw InputFailure(InputError.DENIED)

internal fun DomWorker.online(): ((String, ActionPlan?) -> Snapshot?)? = null

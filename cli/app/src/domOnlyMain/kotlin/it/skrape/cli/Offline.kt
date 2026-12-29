package it.skrape.cli

import it.skrape.browser.dom.DomWorker

internal fun DomWorker.online(): ((String, ActionPlan?) -> Snapshot?)? = null

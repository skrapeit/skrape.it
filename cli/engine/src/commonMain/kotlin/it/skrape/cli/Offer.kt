package it.skrape.cli

import it.skrape.core.htmlDocument

/** Fixed probe for the synthetic offer. Missing or ambiguous matches and malformed cents yield null. */
public fun offerPrice(html: String): String? {
    val row = htmlDocument(html).findSingleOrNull("main[data-offer='Schwarz – 256 GB']") ?: return null
    val price = row.findSingleOrNull(".now")?.attribute("data-eur-cents") ?: return null
    return price.takeIf { it.isNotEmpty() && it.all { digit -> digit in '0'..'9' } }
}

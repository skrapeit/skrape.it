package it.skrape.consumer

import it.skrape.core.htmlDocumentWithXmlCharacters

fun readXmlCharacters(html: String): Pair<String?, String> {
    val paragraph = htmlDocumentWithXmlCharacters(html).findFirst("p")
    return paragraph.attribute("title") to paragraph.wholeText
}

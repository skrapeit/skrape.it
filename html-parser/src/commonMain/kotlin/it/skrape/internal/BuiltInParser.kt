package it.skrape.internal

import it.skrape.internal.dom.DocumentFormat
import it.skrape.internal.dom.DocumentParser
import it.skrape.internal.parser.Parser
import it.skrape.internal.parser.nodes.XmlInfoset

internal val defaultParser = DocumentParser { source, baseUri, format ->
    when (format) {
        DocumentFormat.XML -> Parser.xmlParser().parseInput(source, baseUri)
        DocumentFormat.HTML, DocumentFormat.HTML_WITH_XML_CHARACTERS -> Parser.parse(source, baseUri).apply {
            if (format == DocumentFormat.HTML_WITH_XML_CHARACTERS) XmlInfoset.convert(this)
            exposeTemplateContentsForScraping()
        }
    }
}

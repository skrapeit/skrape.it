@file:MustUseReturnValues

package it.skrape.core

import com.fleeksoft.ksoup.Ksoup
import com.fleeksoft.ksoup.parser.Parser
import it.skrape.selects.Doc

/** Parses a decoded HTML string. [baseUri] is used when resolving relative URLs. */
public fun htmlDocument(html: String, baseUri: String = ""): Doc = Doc(Ksoup.parse(html, baseUri))

@IgnorableReturnValue
public fun <T> htmlDocument(html: String, baseUri: String = "", init: Doc.() -> T): T =
    htmlDocument(html, baseUri).init()

/** Parses a decoded XML string using XML tag, attribute and namespace rules. */
public fun xmlDocument(xml: String, baseUri: String = ""): Doc =
    Doc(Ksoup.parse(xml, parser = Parser.xmlParser(), baseUri = baseUri))

@IgnorableReturnValue
public fun <T> xmlDocument(xml: String, baseUri: String = "", init: Doc.() -> T): T =
    xmlDocument(xml, baseUri).init()

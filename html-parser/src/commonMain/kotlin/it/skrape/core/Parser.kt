@file:MustUseReturnValues

package it.skrape.core

import it.skrape.internal.defaultParser
import it.skrape.internal.dom.DocumentFormat
import it.skrape.internal.dom.DocumentParser
import it.skrape.selects.Doc

internal fun DocumentParser.html(html: String, baseUri: String = ""): Doc =
    Doc(parse(html, baseUri, DocumentFormat.HTML))

internal fun DocumentParser.htmlWithXmlCharacters(html: String, baseUri: String = ""): Doc =
    Doc(parse(html, baseUri, DocumentFormat.HTML_WITH_XML_CHARACTERS))

internal fun DocumentParser.xml(xml: String, baseUri: String = ""): Doc =
    Doc(parse(xml, baseUri, DocumentFormat.XML))

/**
 * Parses a decoded HTML string. [baseUri] is used when resolving relative URLs.
 * @throws IllegalArgumentException if formatting recovery or copying selected content exceeds the work limit.
 */
public fun htmlDocument(html: String, baseUri: String = ""): Doc =
    defaultParser.html(html, baseUri)

/**
 * Parse HTML and adapt text, attribute values and comments for an XML 1.0 consumer.
 * Replaces form feeds with spaces, invalid XML characters with U+FFFD and separates comment hyphens.
 * HTML tree construction, names and namespaces are preserved. This does not serialize or validate XML.
 * @throws IllegalArgumentException if the work limit described by [htmlDocument] is exceeded.
 */
public fun htmlDocumentWithXmlCharacters(html: String, baseUri: String = ""): Doc =
    defaultParser.htmlWithXmlCharacters(html, baseUri)

/** Runs [init] on the result of [htmlDocument], propagating parse and callback failures. */
@IgnorableReturnValue
public fun <T> htmlDocument(html: String, baseUri: String = "", init: Doc.() -> T): T =
    htmlDocument(html, baseUri).init()

/** Parses a decoded XML string using XML tag, attribute and namespace rules. */
public fun xmlDocument(xml: String, baseUri: String = ""): Doc =
    defaultParser.xml(xml, baseUri)

@IgnorableReturnValue
public fun <T> xmlDocument(xml: String, baseUri: String = "", init: Doc.() -> T): T =
    xmlDocument(xml, baseUri).init()

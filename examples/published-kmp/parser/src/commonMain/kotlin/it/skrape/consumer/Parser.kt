package it.skrape.consumer

import it.skrape.core.htmlDocument
import it.skrape.core.xmlDocument

fun linkText(markup: String): String = htmlDocument(markup).findFirst("a[href]").text

fun productName(xml: String): String = xmlDocument(xml).findFirst("Product").text

package it.skrape.consumer

import it.skrape.core.extract
import it.skrape.core.extractor
import it.skrape.core.htmlDocument
import it.skrape.core.xmlDocument
import it.skrape.fetcher.Request
import it.skrape.fetcher.basic
import it.skrape.fetcher.bearer
import it.skrape.fetcher.request.buildHeaders
import it.skrape.matchers.toBe
import it.skrape.selects.matchesHtml
import it.skrape.selects.matchesInnerHtml

fun validUsage(request: Request) {
    request.body { json { "child" to json { "id" to 7 } } }
    request.authentication = bearer("assigned")
    htmlDocument("<p>hi</p>") { findFirst("p").text toBe "hi" }
    htmlDocument("<p>hi</p>").findFirst("p")
    xmlDocument("<sample/>") { findFirst("sample") }
    htmlDocument("<p>hi</p>").extract { findFirst("p").text toBe "hi" }
}

fun lostValues(request: Request) {
    request.body { json { json { "id" to 7 } } } // unused json
    basic { username = "demo" } // unused basic
    bearer("unused") // unused bearer
    buildHeaders(emptyMap()) { "X-Test" to "a" } // unused buildHeaders
    extractor { text } // unused extractor
    htmlDocument("<p/>") // unused htmlDocument
    xmlDocument("<sample/>") // unused xmlDocument
    val paragraph = htmlDocument("<p>hi</p>").findFirst("p")
    paragraph.matchesHtml("<p>hi</p>") // unused matchesHtml
    paragraph.matchesInnerHtml("hi") // unused matchesInnerHtml
}

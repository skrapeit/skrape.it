@file:MustUseReturnValues

package it.skrape.core

import it.skrape.selects.DomTreeElement

/** A reusable projection of a document or a selected element. */
public typealias Extractor<T> = DomTreeElement.() -> T

/**
 * Define how to read a value, independently of where it is found.
 * The block runs only when applied, e.g. `val story = extractor { "h2" { text } }`
 * followed by `htmlDocument(html) { "article" { each(story) } }`.
 */
public fun <T> extractor(read: Extractor<T>): Extractor<T> = read

/** Apply an extractor or an inline block to this already parsed document or element. */
@IgnorableReturnValue
public fun <S : DomTreeElement, T> S.extract(read: S.() -> T): T = read()

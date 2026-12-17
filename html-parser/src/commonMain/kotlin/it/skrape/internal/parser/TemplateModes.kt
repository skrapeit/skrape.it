package it.skrape.internal.parser

import it.skrape.internal.parser.nodes.*

internal fun HtmlTreeBuilder.pushTemplateMode(state: HtmlTreeBuilderState) {
    templateModes.add(state)
}

internal fun HtmlTreeBuilder.popTemplateMode(): HtmlTreeBuilderState? = templateModes.removeLastOrNull()

internal fun HtmlTreeBuilder.templateModeSize(): Int = templateModes.size

internal fun HtmlTreeBuilder.currentTemplateMode(): HtmlTreeBuilderState? = templateModes.lastOrNull()

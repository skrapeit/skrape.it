@file:MustUseReturnValues

package it.skrape.core

import it.skrape.internal.dom.DomElement
import it.skrape.selects.DocElement
import it.skrape.selects.DomTreeElement
import it.skrape.selects.InvalidSelectorException

/**
 * Select a single descendant with [selector], or opt into automatic selection by omitting it.
 * A missing or ambiguous selector never falls back to the heuristic. Automatic selection also
 * considers the receiver itself and compares landmarks, non-link text per element and link text.
 * Two independent blocks within 10% of the top score require a manual choice.
 *
 * Selection uses the existing tree. Exclusions affect scoring only. The returned element can
 * still contain hidden descendants, navigation or a subscription prompt.
 *
 * @throws IllegalArgumentException for a blank selector.
 * @throws InvalidSelectorException for malformed CSS.
 */
public fun DomTreeElement.mainContent(selector: String? = null): MainContentSelection {
    if (selector == null) return element.rankContent()
    require(selector.isNotBlank()) { "Expected a nonblank main content selector" }
    val matches = selectChildren(selector).take(2).map(::DocElement).toList()
    val reason = when (matches.size) {
        0 -> MainContentReason.SELECTOR_NOT_FOUND
        1 -> MainContentReason.EXPLICIT_SELECTOR
        else -> MainContentReason.MULTIPLE_MATCHES
    }
    return MainContentSelection(reason, matches)
}

/** The decision and at most two [candidates], ranked by score or in source order for explicit CSS. */
public class MainContentSelection internal constructor(
    public val reason: MainContentReason,
    candidates: List<DocElement>,
) {
    public val candidates: List<DocElement> = buildList { addAll(candidates) }

    /** The only candidate when selection succeeded, or null when a decision is needed. */
    public val element: DocElement? = candidates.singleOrNull()
}

/** How [mainContent] reached its decision. Only the first three outcomes select an element. */
public enum class MainContentReason {
    EXPLICIT_SELECTOR,
    SEMANTIC_LANDMARK,
    TEXT_DENSITY,
    SELECTOR_NOT_FOUND,
    MULTIPLE_MATCHES,
    AMBIGUOUS,
    INSUFFICIENT_TEXT,
}

private const val MIN_PROSE = 80
private const val NEAR_TIE_PERCENT = 90
private const val PERCENT = 100
private val excludedTags = setOf(
    "head", "header", "nav", "footer", "aside", "form", "script", "style", "noscript", "template", "svg", "iframe",
)
private val excludedRoles = setOf("banner", "navigation", "contentinfo", "complementary", "search")

private fun DomElement.excluded(): Boolean =
    normalizedTagName in excludedTags || attribute("hidden") != null ||
        attribute("aria-hidden")?.trim().equals("true", true) || attribute("role")?.trim()?.lowercase() in excludedRoles

private fun DomElement.isLink(): Boolean = normalizedTagName == "a" && attribute("href") != null

private fun DomElement.excludedFromSelection(): Boolean = excluded() || isLink()

// Evaluate children before parents. No recursive calls or repeated scans of a candidate's full text.
private fun DomElement.rankContent(): MainContentSelection {
    if (excludedFromSelection() || parents.any { it.excludedFromSelection() }) return Choices().result()
    val stack = ArrayDeque<Block>()
    stack.addLast(Block(this))
    while (true) {
        val block = stack.last()
        if (block.children.hasNext()) {
            val child = block.children.next()
            if (!child.excluded()) stack.addLast(Block(child))
        } else {
            block.finish()
            stack.removeLast()
            if (stack.isEmpty()) return block.choices.result()
            stack.last().include(block)
        }
    }
}

private class Block(private val node: DomElement) {
    val children = node.children.iterator()
    val choices = Choices()
    private var elements = 1L
    private var prose = node.ownText.count { !it.isWhitespace() }.toLong()
    private var links = 0L

    fun include(child: Block) {
        elements += child.elements
        links += child.links
        if (child.node.isLink()) {
            links += child.prose
        } else {
            prose += child.prose
            choices.include(child.choices)
        }
    }

    fun finish() {
        val tag = node.normalizedTagName
        val role = node.attribute("role")?.trim()?.lowercase()
        val article = tag == "article" || role == "article"
        val landmark = article || tag == "main" || role == "main"
        val eligible = landmark || tag == "section" || tag == "div"
        if (eligible && prose >= MIN_PROSE && links < prose) {
            val signal = prose - links
            val score = signal + signal / elements
            choices.considerParent(Candidate(node, if (landmark) score * 2 else score, landmark), article)
        }
    }
}

private class Candidate(val node: DomElement, val score: Long, val landmark: Boolean)

private class Choices {
    private var first: Candidate? = null
    private var second: Candidate? = null
    private var hasLandmark = false

    fun include(child: Choices) {
        hasLandmark = hasLandmark || child.hasLandmark
        offer(child.first)
        offer(child.second)
    }

    // Strict comparisons preserve source order for equal scores across separate branches.
    private fun offer(candidate: Candidate?) {
        if (candidate == null) return
        if (candidate.score > (first?.score ?: 0L)) {
            second = first
            first = candidate
        } else if (candidate.score > (second?.score ?: 0L)) {
            second = candidate
        }
    }

    fun considerParent(parent: Candidate, article: Boolean) {
        // A wrapper must not win by adding the text of independent columns together.
        // An article can combine its own unmarked subsections.
        val combinesSections = article && !hasLandmark
        hasLandmark = hasLandmark || parent.landmark
        if ((second == null || combinesSections) && parent.score > (first?.score ?: 0L)) {
            first = parent
            second = null
        }
    }

    fun result(): MainContentSelection {
        val best = first ?: return MainContentSelection(MainContentReason.INSUFFICIENT_TEXT, emptyList())
        val next = second
        val reason = if (best.landmark) MainContentReason.SEMANTIC_LANDMARK else MainContentReason.TEXT_DENSITY
        return if (next != null && next.score * PERCENT >= best.score * NEAR_TIE_PERCENT) {
            MainContentSelection(MainContentReason.AMBIGUOUS, listOf(DocElement(best.node), DocElement(next.node)))
        } else {
            MainContentSelection(reason, listOf(DocElement(best.node)))
        }
    }
}

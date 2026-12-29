package it.skrape.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PageMetadataTest {
    @Test
    fun keepsConflictingDeclarationsAndTheirPositionInTheRecoveredHead() {
        val page = htmlDocument(
            """
            <head><title>   </title><title> Fish  &amp; Chips </title>
            <meta name="description" content=" ">
            <meta NAME="Description" content=" Lunch ">
            <meta name="description" content="Dinner">
            <meta name="author" content="Ada">
            <link rel="canonical" href="  ">
            <link rel="CANONICAL" href="../fish?x=1&amp;y=2">
            </head><link rel="canonical" href="https://other.example/menu">
            <body><title>Body</title><meta name="author" content="Wrong">
            """.trimIndent(),
            baseUri = "https://food.example/menus/today",
        )
        val preview = page.extract(pageMetadata)
        assertEquals("Fish & Chips", preview.title)
        assertEquals("Lunch", preview.description)
        assertEquals(listOf("Lunch", "Dinner"), preview["description"].map { it.value })
        assertEquals("Ada", preview.author)
        assertEquals(listOf("Ada"), preview["author"].map { it.value })
        assertEquals("https://food.example/fish?x=1&y=2", preview.canonicalUrl)
        val links = preview["canonical"]
        assertEquals(listOf("../fish?x=1&y=2", "https://other.example/menu"), links.map { it.value })
        assertEquals(listOf(7, 8), links.map { it.headIndex })
        assertEquals(listOf(null, "name", "name", "name", "rel", "rel"), preview.entries.map { it.keyAttribute })
    }

    @Test
    fun resolvesMediaInOrderAndKeepsSocialValuesDistinctFromHtml() {
        val page = htmlDocument(
            """
            <base href="../assets/">
            <meta property="og:title" name="description" content="Social">
            <meta property="OG:IMAGE" content="a.jpg">
            <meta property="og:image:alt" content="A">
            <meta name="og:image" content="//cdn.example/b.jpg">
            <meta property="og:image" content="a.jpg">
            <meta name="twitter:card" content="summary_large_image">
            <meta property="twitter:image" content="/card.jpg">
            <meta property="other" name="twitter:creator" content="@ada">
            """.trimIndent(),
            baseUri = "https://food.example/menu/today",
        )
        val preview = page.extract(pageMetadata)
        assertNull(preview.title)
        assertNull(preview.description)
        assertEquals("Social", preview["og:title"].single().value)
        val first = "https://food.example/assets/a.jpg"
        val images = preview["OG:Image"]
        assertEquals(listOf(first, "https://cdn.example/b.jpg", first), images.map { it.url })
        assertEquals(listOf("property", "name", "property"), images.map { it.keyAttribute })
        assertEquals("A", preview["og:image:alt"].single().value)
        assertNull(preview["og:image:alt"].single().url)
        assertEquals("summary_large_image", preview["twitter:card"].single().value)
        assertEquals("https://food.example/card.jpg", preview["twitter:image"].single().url)
        assertEquals("@ada", preview["twitter:creator"].single().value)
    }

    @Test
    fun handlesMultipleRelationTokensAndAlternateLanguages() {
        val preview = htmlDocument(
            """
            <link rel="shortcut ICON icon" href="favicon.ico">
            <link rel="apple-touch-icon" href="/touch.png">
            <link rel="alternate stylesheet" hreflang=" de-AT " href="../at">
            <link rel="alternate" hreflang="x-default" href="/">
            <link rel="alternate" type="application/rss+xml" href="/feed">
            <link rel="alternate" hreflang=" " href="/no-language">
            """.trimIndent(),
            baseUri = "https://food.example/en/page",
        ).extract(pageMetadata)
        val icons = listOf("https://food.example/en/favicon.ico", "https://food.example/touch.png")
        assertEquals(icons, preview.icons.map { it.url })
        assertEquals(listOf("de-AT", "x-default"), preview.alternateLanguages.map { it.language })
        val alternates = listOf("https://food.example/at", "https://food.example/")
        assertEquals(alternates, preview.alternateLanguages.map { it.url })
    }

    @Test
    fun preservesUnresolvedLinksWithoutPromotingThemToTheCanonicalUrl() {
        val preview = htmlDocument(
            """
            <link rel="canonical" href="relative">
            <link rel="canonical" href="https://food.example/menu">
            <meta property="og:image" content="a.png">
            """.trimIndent(),
        ).extract(pageMetadata)
        assertEquals("relative", preview["canonical"].first().value)
        assertNull(preview["canonical"].first().url)
        assertEquals("https://food.example/menu", preview.canonicalUrl)
        assertNull(preview["og:image"].single().url)
    }

    @Test
    fun preservesNonBreakingSpacesInReferencesLikeTheDocumentResolver() {
        val page = htmlDocument(
            """
            <link rel="canonical" href="  &nbsp;offer&nbsp;  ">
            <meta property="og:image" content=" &nbsp;photo.png ">
            <link rel="icon" href="&nbsp;">
            """.trimIndent(),
            baseUri = "https://food.example/menu/",
        )
        val preview = page.extract(pageMetadata)
        assertEquals("\u00A0offer\u00A0", preview["canonical"].single().value)
        assertEquals("https://food.example/menu/\u00A0offer\u00A0", preview.canonicalUrl)
        assertEquals("\u00A0photo.png", preview["og:image"].single().value)
        assertEquals("https://food.example/menu/\u00A0photo.png", preview["og:image"].single().url)
        assertTrue(preview.icons.isEmpty())
    }

    @Test
    fun ignoresInertAndMissingValues() {
        val preview = htmlDocument(
            """
            <template><title>Unpublished</title><link rel=canonical href="secret"></template>
            <meta name="author"><meta property="og:title" content=""><link rel=icon>
            <body><h1>Unrelated</h1>
            """.trimIndent(),
        ).extract(pageMetadata)
        assertTrue(preview.entries.isEmpty())
        assertNull(preview.title)
        assertNull(preview.author)
        assertNull(preview.description)
        assertNull(preview.canonicalUrl)
        assertTrue(preview["og:title"].isEmpty())
    }
}

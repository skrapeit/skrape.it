package it.skrape.script.host

import it.skrape.internal.parser.nodes.*
import it.skrape.internal.parser.HtmlTreeBuilder
import it.skrape.internal.parser.Parser
import it.skrape.script.port.HostBridge
import it.skrape.script.port.JavaScriptEngine
import it.skrape.script.port.JavaScriptRealm
import it.skrape.script.port.Resource
import it.skrape.script.port.Script
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

private const val base = "https://example.test/"

private class Fixture(
    val budget: PageBudget = PageBudget(),
    val evaluate: HostBridge.(String) -> Unit = {},
) {
    val evaluated = mutableListOf<String>()
    val requests = mutableListOf<String>()
    var closed = 0

    fun host() = PageHost(
        url = base,
        engine = JavaScriptEngine { host ->
            object : JavaScriptRealm {
                override fun bootstrap() = evaluate(Script("bootstrap", "host.js"))

                override fun evaluate(script: Script) {
                    evaluated += script.source
                    host.evaluate(script.source)
                }
                override fun close() { closed++ }
            }
        },
        resources = ResourceLoader { url, _ ->
            requests += url
            if (url == base + "known") Resource.Text("external") else null
        },
        budget = budget,
        strict = true,
    )

    fun parse(html: String, steps: List<String> = emptyList()) = host().use { page ->
        val parser = Parser(HtmlTreeBuilder()).apply {
            scriptingEnabled = true
            externalScripts = true
            scriptHandler = page::execute
        }
        parser.parseInput(html, base).also {
            assertEquals(base, page.snapshot(it, steps))
            assertTrue(page.errors.isEmpty())
        }
    }
}

class PageHostTest {
    @Test
    fun queuedEntryImportedByAnEarlierScriptConsumesOneSlotAndOneRequest() {
        val fixture = Fixture(PageBudget(scripts = 2, requests = 1)) { source ->
            if (source == "entry") {
                val path = call("moduleURL", 0, "./known", "inline:0")
                assertEquals("external", call("moduleSource", 0, path, ""))
                call("moduleCompiled", 0, path, "")
            }
        }
        fixture.parse("""<script type=module>entry</script><script type=module src="known"></script>""")
        assertEquals(listOf(base + "known"), fixture.requests)
    }

    @Test
    fun missingDependencyIsNotFetchedAgainDuringTheSameVisit() {
        val fixture = Fixture(PageBudget(scripts = 2, requests = 1)) { source ->
            if (source == "entry") {
                val path = call("moduleURL", 0, "./absent", "inline:0")
                repeat(2) { assertFailsWith<IllegalStateException> { call("moduleSource", 0, path, "") } }
            }
        }
        fixture.parse("<script type=module>entry</script>")
        assertEquals(listOf(base + "absent"), fixture.requests)
    }

    @Test
    fun invalidScopedTargetsAndDirectoryEscapesDoNotFallBackToGlobalImports() {
        val modules = PageModules(base)
        modules.registerImport("pkg/", "./global/")
        modules.selectScope(base, "./app/")
        modules.registerImport("pkg/", "./vendor/")
        modules.registerImport("pkg/private", "")
        assertFailsWith<IllegalStateException> { modules.resolve("pkg/private", base + "app/main") }
        for (escape in listOf("../outside", "%2e%2E/outside", ".%2e/outside")) {
            assertFailsWith<IllegalArgumentException> { modules.resolve("pkg/$escape", base + "app/main") }
        }
        val name = "v%2e1?x=%2e%2e"
        assertEquals(base + "vendor/$name", modules.resolve("pkg/$name", base + "app/main"))
        assertEquals(base + "global/private", modules.resolve("pkg/private", base + "apps/main"))
    }

    @Test
    fun aBlockedEntryDoesNotDiscardLaterMappingsOrAllowRedefinition() {
        val modules = PageModules(base)
        modules.registerImport("blocked", "https://user@example.test/no")
        modules.registerImport("blocked", "./replacement")
        modules.registerImport("ok", "./allowed")
        assertFailsWith<IllegalStateException> { modules.resolve("blocked", base) }
        assertEquals(base + "allowed", modules.resolve("ok", base))
    }

    @Test
    fun insertsAtTheParserCursor() {
        val fixture = Fixture { source ->
            if (source == "write") {
                val script = call("current", 0, "", "").toInt()
                assertEquals("SCRIPT", call("tag", script, "", ""))
                call("write", 0, "<b>🦊</b>", "")
            }
        }
        val doc = fixture.parse("<p>one<script>write</script>two")
        assertEquals("🦊", doc.select("p > b").first().text)
        assertEquals(1, fixture.closed)
    }

    @Test
    fun usesOnlySuppliedResourcesAndDefersUntilFinish() {
        val fixture = Fixture()
        fixture.parse("<script src=missing></script><script defer src=known></script><script>inline</script>")
        assertEquals(listOf(base + "missing", base + "known"), fixture.requests)
        assertEquals(
            listOf("bootstrap", "inline", "external", "endOfPage()", "drainTasks(50)",
                "bridge('snapshotURL',0,String(location.href),'')"),
            fixture.evaluated,
        )
    }

    @Test
    fun roundTripsTextAndRejectsAncestryCycles() {
        val fixture = Fixture { src ->
            if (src == "move") {
                val p = call("id", 0, "test", "").toInt()
                val b = call("first", p, "b", "").toInt()
                val t = call("firstNode", p, "", "").removePrefix("t").toInt()
                call("append", b, t.toString(), "")
                call("setData", t, "ok", "")
                assertEquals("t$t", call("firstNode", b, "", ""))
                assertFailsWith<IllegalArgumentException> { call("append", b, p.toString(), "") }
            }
        }
        assertEquals("ok", fixture.parse("<p id=test>a<b></b></p><script>move</script>").select("b").first().text)
    }

    @Test
    fun comparesTreeOrderAcrossDifferentDepthsAfterMovingAnAncestor() {
        val fixture = Fixture { src ->
            if (src == "move") {
                val section = call("first", 0, "section", "").toInt()
                val article = call("first", section, "article", "")
                val link = call("first", section, "a", "").toInt()
                val canvas = call("first", section, "canvas", "").removePrefix("v")
                assertEquals("4", call("position", link, canvas, ""))
                call("append", section, article, "")
                assertEquals("2", call("position", link, canvas, ""))
                assertEquals("20", call("position", section, article, ""))
                assertEquals("10", call("position", link, section.toString(), ""))
            }
        }
        fixture.parse("<section><article><p><a>link</a></p></article><canvas></canvas></section><script>move</script>")
    }

    @Test
    fun deepCopiesShareThePageBudgetEvenWithoutChildHandles() {
        val fixture = Fixture(PageBudget(calls = 3)) { source ->
            if (source == "copy") {
                val root = call("first", 0, "main", "").toInt()
                assertFailsWith<QuotaExceeded> { call("clone", root, "deep", "") }
            }
        }
        assertFailsWith<QuotaExceeded> { fixture.parse("<main><b>book</b></main><script>copy</script>") }
    }

    @Test
    fun catchingAQuotaErrorCannotResumeThePage() {
        val fixture = Fixture(PageBudget(calls = 1)) { source ->
            if (source == "limit") {
                call("url", 0, "", "")
                assertFailsWith<QuotaExceeded> { call("url", 0, "", "") }
            }
        }
        assertFailsWith<QuotaExceeded> { fixture.parse("<script>limit</script><script>never</script>") }
        assertEquals(listOf("bootstrap", "limit"), fixture.evaluated)
        assertEquals(1, fixture.closed)
    }

    @Test
    fun handlesStartupFailureAndRejectsClosedCallbacks() {
        var bridge: HostBridge? = null
        val fixture = Fixture { bridge = this; error("startup failure") }
        assertFailsWith<IllegalStateException> { fixture.parse("<script>bad</script>") }
        assertEquals(1, fixture.closed)
        assertFailsWith<IllegalStateException> { assertNotNull(bridge).call("url", 0, "", "") }
    }

    @Test
    fun missingScriptDoesNotAllocateRealm() {
        val fixture = Fixture()
        fixture.parse("<script type='application/json'>{}</script><script src=missing></script>")
        assertTrue(fixture.evaluated.isEmpty())
        assertEquals(0, fixture.closed)
    }

    @Test
    fun actionsStillRunOnStaticDocuments() {
        val fixture = Fixture()
        fixture.parse("<p>static", listOf("action"))
        assertEquals(1, fixture.closed)
        assertEquals(1, fixture.evaluated.count { it == "action" })
    }

    @Test
    fun accountsForMultipleScriptsAndRequests() {
        val fixture = Fixture(PageBudget(scripts = 1))
        assertFailsWith<QuotaExceeded> { fixture.parse("<script>one</script><script>two</script>") }
        val limited = Fixture(PageBudget(requests = 1))
        assertFailsWith<QuotaExceeded> { limited.parse("<script src=x></script><script src=y></script>") }
        assertEquals(listOf(base + "x"), limited.requests)
    }

    @Test
    fun snapshotPreservesNoscriptMarkupForTheScriptingDisabledParser() {
        val html = Fixture().parse("<body><noscript><a href='view'>read</a></noscript>").snapshotHtml()
        assertTrue("<noscript><a href='view'>read</a></noscript>" in html)
    }

    @Test
    fun snapshotOmitsOnlyTheFirstValidShadowDeclarationPerHost() {
        val html = Fixture().parse(
            "<div><template shadowrootmode=closed>hidden</template>" +
                "<template shadowrootmode=open>duplicate</template></div>" +
                "<a><template shadowrootmode=open>invalid</template></a>" +
                "<x-widget><template shadowrootmode=OPEN>custom</template></x-widget>" +
                "<template>ordinary</template>",
        ).snapshotHtml()
        assertTrue("hidden" !in html && "custom" !in html)
        assertTrue("duplicate" in html && "invalid" in html && "ordinary" in html)
    }
}

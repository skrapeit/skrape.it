package it.skrape.skrapeitexample

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PublishedLibraryTest {
    @Test
    fun parsesHtmlFromPublishedArtifact() {
        assertEquals("Local fixture", LibrarySmokeProbe.parse(HTML))
    }

    @Test
    fun fetchesAndParsesHttpResponse() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse.Builder().body(HTML).build())
            server.start()
            assertEquals("Local fixture", LibrarySmokeProbe.fetch(server.url("/").toString()))
        }
    }

    @Test
    fun loadsProfilesFromTheBundledHtml() {
        val resources = InstrumentationRegistry.getInstrumentation().targetContext.resources
        assertEquals(
            listOf("Alex Rivera — Documentation", "Sam Lee — Testing"),
            LibrarySmokeProbe.sampleProfiles(resources),
        )
    }

    private companion object {
        const val HTML = "<html><head><title>Local fixture</title></head><body>Example</body></html>"
    }
}

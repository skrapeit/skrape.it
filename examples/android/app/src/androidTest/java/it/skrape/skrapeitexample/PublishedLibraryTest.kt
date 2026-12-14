package it.skrape.skrapeitexample

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Test
import org.junit.runner.RunWith
import strikt.api.expectThat
import strikt.assertions.isEqualTo

@RunWith(AndroidJUnit4::class)
class PublishedLibraryTest {
    @Test
    fun parsesHtmlFromPublishedArtifact() {
        expectThat(LibrarySmokeProbe.parse(HTML)).isEqualTo("Local fixture")
    }

    @Test
    fun fetchesAndParsesHttpResponse() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse.Builder().body(HTML).build())
            server.start()
            expectThat(LibrarySmokeProbe.fetch(server.url("/").toString())).isEqualTo("Local fixture")
        }
    }

    @Test
    fun loadsProfilesFromTheBundledHtml() {
        val resources = InstrumentationRegistry.getInstrumentation().targetContext.resources
        expectThat(LibrarySmokeProbe.sampleProfiles(resources))
            .isEqualTo(listOf("Alex Rivera — Documentation", "Sam Lee — Testing"))
    }

    private companion object {
        const val HTML = "<html><head><title>Local fixture</title></head><body>Example</body></html>"
    }
}

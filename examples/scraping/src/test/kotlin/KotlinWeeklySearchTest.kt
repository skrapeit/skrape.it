import it.skrape.selects.Link
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import strikt.api.expectThat
import strikt.assertions.isEqualTo

class KotlinWeeklySearchTest {
    @Test
    fun `limits concurrent requests and preserves issue order`() = runBlocking<Unit> {
        var active = 0
        var peak = 0
        val issues = 1..6
        val links = fetchIssues(issues, maxConcurrentRequests = 2) { issue ->
            active++
            peak = maxOf(peak, active)
            repeat(issues.last - issue) { yield() }
            active--
            listOf(Link("issue", "/$issue"))
        }

        expectThat(peak).isEqualTo(2)
        expectThat(links.map { it.url }).isEqualTo(issues.map { "/$it" })
    }

    @Test
    @Timeout(10)
    fun `cancelling the search stops active requests and skips queued issues`() = runBlocking<Unit> {
        val started = CompletableDeferred<Unit>()
        var calls = 0
        var stopped = 0
        val search = launch {
            fetchIssues(1..6, maxConcurrentRequests = 2) {
                calls++
                if (calls == 2) started.complete(Unit)
                try {
                    awaitCancellation()
                } finally {
                    stopped++
                }
            }
        }

        started.await()
        search.cancelAndJoin()
        expectThat(calls).isEqualTo(2)
        expectThat(stopped).isEqualTo(2)
    }
}

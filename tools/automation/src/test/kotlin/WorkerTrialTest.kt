import java.io.File
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import strikt.api.expectThat
import strikt.assertions.*

class WorkerTrialTest {
    @TempDir lateinit var root: File

    @Test
    fun requiresCompleteBalancedTrialsAndReapedChildren() {
        val key = "round,page,width,jobs,arm"
        val bursts = StringBuilder("$key,status,setupNs,activeNs,refillNs,totalNs,idleChildren,idleChildKiB,idleTreeKiB," +
            "peakChildren,peakChildKiB,peakTreeKiB,samples,incomplete,remainingChildren\n")
        val requests = StringBuilder("$key,completionNs\n")
        val workers = StringBuilder("$key,queueNs,waitForReadyNs,launchNs,idleNs\n")
        val arms = listOf("DEFAULT", "COLD", "READY")
        val orders = arms.flatMap { a -> (arms - a).map { b -> listOf(a, b, (arms - a - b).single()) } }
        for (r in 0..6) for (page in listOf("STATIC", "SCRIPT")) for (width in 1..2) for (jobs in listOf(width, width * 4)) {
            for (arm in orders[r % 6]) {
                val id = "$r,$page,$width,$jobs,$arm"
                val idle = if (arm == "READY") width else 0
                bursts.appendLine("$id,pass,1,10000000,1,11000000,$idle,10,20,1,20,30,1,0,0")
                repeat(jobs) {
                    requests.appendLine("$id,5000000")
                    if (arm != "DEFAULT") workers.appendLine("$id,1,2,3,0")
                }
            }
        }
        val table = root.resolve("bursts.csv")
        table.writeText(bursts.toString())
        root.resolve("requests.csv").writeText(requests.toString())
        root.resolve("workers.csv").writeText(workers.toString())
        fun summary() = workerSummary(6, listOf(root))
        expectThat(summary().trim().lines().size).isEqualTo(25)
        expectThat(summary()).contains("1,STATIC,1,1,DEFAULT,6,6,5.0,5.0")
        for (invalid in listOf(bursts.toString().replaceFirst(",0,0\n", ",0,1\n"), bursts.lines().drop(2).joinToString("\n"),
            bursts.toString().replaceFirst("pass", "failed"))) {
            table.writeText(invalid)
            assertThrows<IllegalArgumentException> { summary() }
        }
    }
}

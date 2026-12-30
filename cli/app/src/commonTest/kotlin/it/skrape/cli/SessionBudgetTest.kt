package it.skrape.cli

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource

class SessionBudgetTest {
    @Test
    fun startupAndActivityShareOneDeadline() {
        val clock = TestTimeSource()
        val budget = SessionBudget(30, 12, clock)
        clock += 10.seconds // probe and input preparation
        assertEquals(20.seconds, budget.remaining)
        budget.activity()
        clock += 11.seconds
        assertNull(budget.expiry())
        budget.activity()
        clock += 9.seconds
        assertEquals("SESSION_EXPIRED", budget.expiry())
    }

    @Test
    fun idleTimeExpiresBeforeTheAbsoluteDeadline() {
        val clock = TestTimeSource()
        val budget = SessionBudget(30, 10, clock)
        clock += 10.seconds
        assertEquals("SESSION_IDLE_TIMEOUT", budget.expiry())
        assertEquals(20.seconds, budget.remaining)
    }
}

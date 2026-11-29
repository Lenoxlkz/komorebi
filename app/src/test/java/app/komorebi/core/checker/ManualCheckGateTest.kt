package app.komorebi.core.checker

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** §10.6 throttle: pull-to-refresh must not hammer hosts (issue #14). */
class ManualCheckGateTest {

    private val last = 1_000_000L

    @Test
    fun firstCheckAlwaysAllowed() {
        assertTrue(ManualCheckGate.allowed(lastAt = 0L, now = 1_000L))
    }

    @Test
    fun insideTheWindowIsBlocked() {
        assertFalse(
            ManualCheckGate.allowed(lastAt = last, now = last + ManualCheckGate.THROTTLE_MS - 1),
        )
    }

    @Test
    fun exactlyAtTheWindowEdgeIsAllowed() {
        assertTrue(ManualCheckGate.allowed(lastAt = last, now = last + ManualCheckGate.THROTTLE_MS))
    }

    @Test
    fun customWindowIsRespected() {
        assertTrue(ManualCheckGate.allowed(lastAt = 100L, now = 200L, throttleMs = 100L))
        assertFalse(ManualCheckGate.allowed(lastAt = 100L, now = 199L, throttleMs = 100L))
    }
}

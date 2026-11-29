package app.komorebi.core.checker

/**
 * §10.6 throttle for manual checks: pull-to-refresh must not hammer hosts
 * (issue #14). A manual run is allowed when none happened within the last
 * [THROTTLE_MS]; pure so it is testable without clocks.
 */
object ManualCheckGate {
    const val THROTTLE_MS: Long = 2 * 60_000L

    fun allowed(lastAt: Long, now: Long, throttleMs: Long = THROTTLE_MS): Boolean =
        lastAt <= 0L || now - lastAt >= throttleMs
}

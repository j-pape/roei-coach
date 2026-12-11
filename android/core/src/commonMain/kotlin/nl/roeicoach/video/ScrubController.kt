package nl.roeicoach.video

/**
 * Throttles and coalesces seeks while the user drags a seek bar, so a heavy video (4K 60 fps) stays responsive.
 *
 * While dragging: at most one fast, inexact seek every [intervalMs] and never more than one in flight; if a seek is still running, only the
 * latest target is remembered and sent once the running seek has finished. On release ([end]) exactly one exact seek is made to the release position.
 *
 * The controller has no timers of its own: the caller calls [pump] regularly (for example every frame) while [active], so a pending target is also
 * sent when the finger stands still. Platform-free so both platforms share it and the logic can be unit tested with a fake clock and a fake player.
 *
 * @param seek starts a seek: target in ms, whether it must be exact, and a callback to invoke when the seek has finished (also allowed synchronously).
 * @param clock monotonic clock in ms.
 */
class ScrubController(
    private val seek: (ms: Long, exact: Boolean, onDone: () -> Unit) -> Unit,
    private val clock: () -> Long,
    private val intervalMs: Long = DEFAULT_INTERVAL_MS,
) {
    /** True from [begin] until [end]. */
    var active: Boolean = false
        private set

    /** The position the user is pointing at while dragging, and until the final exact seek has finished; null otherwise. Screens show this instead of the player position. */
    var targetMs: Long? = null
        private set

    private var pending: Long? = null
    private var inFlight = false
    private var lastSentAt = Long.MIN_VALUE / 2
    private var generation = 0

    /** The position to show: the scrub target while scrubbing, otherwise the player's own position. */
    fun displayMs(playerPositionMs: Long): Long = targetMs ?: playerPositionMs

    /** A drag starts at [ms]. */
    fun begin(ms: Long) {
        active = true
        generation++
        inFlight = false
        drag(ms)
    }

    /** The finger moved to [ms]. */
    fun drag(ms: Long) {
        if (!active) return
        targetMs = ms
        pending = ms
        pump()
    }

    /** Sends the pending target if no seek is running and the interval has passed. */
    fun pump() {
        val ms = pending ?: return
        if (!active || inFlight) return
        val now = clock()
        if (now - lastSentAt < intervalMs) return
        pending = null
        inFlight = true
        lastSentAt = now
        val g = generation
        seek(ms, false) {
            if (g == generation && active) {
                inFlight = false
                pump()
            }
        }
    }

    /** The finger is released at [ms] (or a tap at [ms]): one exact seek; [targetMs] stays set until it has finished. */
    fun end(ms: Long) {
        active = false
        generation++
        inFlight = false
        pending = null
        targetMs = ms
        val g = generation
        seek(ms, true) { if (g == generation) targetMs = null }
    }

    companion object {
        /** About 15 previews per second. */
        const val DEFAULT_INTERVAL_MS = 66L
    }
}

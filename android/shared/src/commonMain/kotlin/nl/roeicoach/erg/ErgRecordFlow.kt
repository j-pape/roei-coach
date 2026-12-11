package nl.roeicoach.erg

/**
 * Hands-free recording in the Ergometer mode (pure, without Android; the time comes from outside). The video recording starts at "Start" (or after the countdown); the empty lead-in until the first stroke is
 * ignored later. Then: first stroke from the ergometer = "recording"; stop after `idleStopSec` without strokes, at the end of the PM5 workout (workout state 10, 11 or 12) or by hand.
 * Tracking the stroke counter: the first counter after starting counts as a stroke if no counter was known yet (the PM5 only reports on a stroke), otherwise it has to change
 * (FTMS reports the counter every second).
 */
class ErgRecordFlow(val idleStopSec: Double = 15.0, val waitTimeoutSec: Double = 180.0, val countdownSec: Double = 10.0) {
    enum class Phase { IDLE, COUNTDOWN, WAITING, ACTIVE, STOPPING }
    enum class StopReason { MANUAL, IDLE, WORKOUT_END, NO_STROKES }

    sealed interface Action {
        data object StartRecording : Action
        class StopRecording(val reason: StopReason) : Action
    }

    var phase = Phase.IDLE
        private set
    var stopReason: StopReason? = null
        private set

    /** Time (ms) of the first stroke after starting, and of the last activity. */
    var firstStrokeMs: Long? = null
        private set
    private var lastActivityMs = 0L
    private var armedMs = 0L
    private var countdownEndMs = 0L
    private var lastCount: Int? = null

    /** Seconds until the end of the countdown (only in COUNTDOWN). */
    fun countdownLeft(nowMs: Long): Int = ((countdownEndMs - nowMs) / 1000.0).let { kotlin.math.ceil(it).toInt().coerceAtLeast(0) }

    /** "Start": the recording begins now and waits for the first stroke. Returns the action the caller has to perform. */
    fun startNow(nowMs: Long): Action? {
        if (phase != Phase.IDLE) return null
        arm(nowMs)
        return Action.StartRecording
    }

    /** Alternative: countdown; then the recording begins (and waits for the first stroke). */
    fun startCountdown(nowMs: Long) {
        if (phase != Phase.IDLE) return
        phase = Phase.COUNTDOWN
        countdownEndMs = nowMs + (countdownSec * 1000).toLong()
    }

    private fun arm(nowMs: Long) {
        phase = Phase.WAITING; armedMs = nowMs; lastActivityMs = nowMs; firstStrokeMs = null; stopReason = null
    }

    /** Stop manually or abort the countdown. */
    fun manualStop(nowMs: Long): Action? = when (phase) {
        Phase.COUNTDOWN -> { phase = Phase.IDLE; null }
        Phase.WAITING, Phase.ACTIVE -> stop(StopReason.MANUAL)
        else -> null
    }

    /** The ergometer reports a stroke counter (every message with a counter); `null` = no counter in this message. */
    fun onStrokeCount(nowMs: Long, count: Int?) {
        if (count == null) return
        val prev = lastCount
        lastCount = count
        if (prev != null && prev == count) return
        // the first counter without a predecessor counts as a stroke if we are waiting (PM5 only reports on a stroke); a change is always a stroke
        onStroke(nowMs)
    }

    /** A stroke was reported (completed stroke or counter increase). */
    fun onStroke(nowMs: Long) {
        when (phase) {
            Phase.WAITING -> { phase = Phase.ACTIVE; firstStrokeMs = nowMs; lastActivityMs = nowMs }
            Phase.ACTIVE -> lastActivityMs = nowMs
            else -> {}
        }
    }

    /** PM5 workout state (1 = busy; 10 = end, 11 = terminate, 12 = logged): the end stops the recording. */
    fun onWorkoutState(nowMs: Long, state: Int?): Action? =
        if (state != null && state in 10..12 && phase == Phase.ACTIVE) stop(StopReason.WORKOUT_END) else null

    /** Time for the timeouts and the countdown; call often (about 4 times per second). */
    fun tick(nowMs: Long): Action? = when (phase) {
        Phase.COUNTDOWN -> if (nowMs >= countdownEndMs) { arm(nowMs); Action.StartRecording } else null
        Phase.ACTIVE -> if ((nowMs - lastActivityMs) / 1000.0 >= idleStopSec) stop(StopReason.IDLE) else null
        Phase.WAITING -> if ((nowMs - armedMs) / 1000.0 >= waitTimeoutSec) stop(StopReason.NO_STROKES) else null
        else -> null
    }

    private fun stop(r: StopReason): Action { phase = Phase.STOPPING; stopReason = r; return Action.StopRecording(r) }

    /** The recording was saved or failed: back to IDLE for the next one. The counter stays remembered (baseline). */
    fun reset() { phase = Phase.IDLE }
}

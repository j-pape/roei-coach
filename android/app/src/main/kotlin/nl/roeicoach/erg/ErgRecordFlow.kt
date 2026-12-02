package nl.roeicoach.erg

/**
 * Hands-free opnemen in de Ergometer-stand (puur, zonder Android; de tijd komt van buiten). De video-opname begint bij "Start" (of na het aftellen); de lege aanloop tot de eerste haal wordt
 * later genegeerd. Daarna: eerste haal van de ergometer = "opname loopt"; stoppen na `idleStopSec` zonder halen, bij het einde van de workout van de PM5 (workout state 10, 11 of 12) of met de hand.
 * Het bijhouden van de haalteller: de eerste teller na het starten telt als haal als er nog geen teller bekend was (de PM5 meldt alleen bij een haal), anders moet hij veranderen
 * (FTMS meldt de teller elke seconde).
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

    /** Tijdstip (ms) van de eerste haal na het starten, en van de laatste activiteit. */
    var firstStrokeMs: Long? = null
        private set
    private var lastActivityMs = 0L
    private var armedMs = 0L
    private var countdownEndMs = 0L
    private var lastCount: Int? = null

    /** Seconden tot het einde van het aftellen (alleen in COUNTDOWN). */
    fun countdownLeft(nowMs: Long): Int = ((countdownEndMs - nowMs) / 1000.0).let { kotlin.math.ceil(it).toInt().coerceAtLeast(0) }

    /** "Start": de opname begint nu en wacht op de eerste haal. Geeft de actie die de aanroeper moet uitvoeren. */
    fun startNow(nowMs: Long): Action? {
        if (phase != Phase.IDLE) return null
        arm(nowMs)
        return Action.StartRecording
    }

    /** Alternatief: aftellen; daarna begint de opname (en wacht ze op de eerste haal). */
    fun startCountdown(nowMs: Long) {
        if (phase != Phase.IDLE) return
        phase = Phase.COUNTDOWN
        countdownEndMs = nowMs + (countdownSec * 1000).toLong()
    }

    private fun arm(nowMs: Long) {
        phase = Phase.WAITING; armedMs = nowMs; lastActivityMs = nowMs; firstStrokeMs = null; stopReason = null
    }

    /** Handmatig stoppen of de aftelling afbreken. */
    fun manualStop(nowMs: Long): Action? = when (phase) {
        Phase.COUNTDOWN -> { phase = Phase.IDLE; null }
        Phase.WAITING, Phase.ACTIVE -> stop(StopReason.MANUAL)
        else -> null
    }

    /** De ergometer meldt een haalteller (elk bericht met een teller); `null` = geen teller in dit bericht. */
    fun onStrokeCount(nowMs: Long, count: Int?) {
        if (count == null) return
        val prev = lastCount
        lastCount = count
        if (prev != null && prev == count) return
        // de eerste teller zonder voorganger telt als haal als we wachten (PM5 meldt alleen bij een haal); een verandering is altijd een haal
        onStroke(nowMs)
    }

    /** Een haal is gemeld (afgeronde haal of tellerstijging). */
    fun onStroke(nowMs: Long) {
        when (phase) {
            Phase.WAITING -> { phase = Phase.ACTIVE; firstStrokeMs = nowMs; lastActivityMs = nowMs }
            Phase.ACTIVE -> lastActivityMs = nowMs
            else -> {}
        }
    }

    /** PM5 workout state (1 = bezig; 10 = einde, 11 = terminate, 12 = gelogd): het einde stopt de opname. */
    fun onWorkoutState(nowMs: Long, state: Int?): Action? =
        if (state != null && state in 10..12 && phase == Phase.ACTIVE) stop(StopReason.WORKOUT_END) else null

    /** Tijdstip voor de time-outs en het aftellen; vaak aanroepen (ca. 4 keer per seconde). */
    fun tick(nowMs: Long): Action? = when (phase) {
        Phase.COUNTDOWN -> if (nowMs >= countdownEndMs) { arm(nowMs); Action.StartRecording } else null
        Phase.ACTIVE -> if ((nowMs - lastActivityMs) / 1000.0 >= idleStopSec) stop(StopReason.IDLE) else null
        Phase.WAITING -> if ((nowMs - armedMs) / 1000.0 >= waitTimeoutSec) stop(StopReason.NO_STROKES) else null
        else -> null
    }

    private fun stop(r: StopReason): Action { phase = Phase.STOPPING; stopReason = r; return Action.StopRecording(r) }

    /** De opname is bewaard of mislukt: terug naar IDLE voor een volgende. De teller blijft onthouden (baseline). */
    fun reset() { phase = Phase.IDLE }
}

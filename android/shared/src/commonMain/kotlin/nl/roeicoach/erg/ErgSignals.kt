package nl.roeicoach.erg

import kotlin.math.PI
import kotlin.math.sin

/**
 * Sound signals in the Ergometer mode: the rower is not looking at the screen (the rear camera points at him). Short beep = rower found, double beep = recording (first stroke),
 * long beep = recording stopped (by itself or by hand), three low tones = connection with the ergometer lost.
 */
enum class ErgSignal { ROWER_FOUND, RECORDING_ACTIVE, RECORDING_STOPPED, ERG_LOST }

/** A tone (`freqHz`, `ms`) followed by `gapMs` of silence. */
class Beep(val freqHz: Double, val ms: Int, val gapMs: Int = 0)

object ErgSignalPatterns {
    fun of(s: ErgSignal): List<Beep> = when (s) {
        ErgSignal.ROWER_FOUND -> listOf(Beep(1000.0, 160))
        ErgSignal.RECORDING_ACTIVE -> listOf(Beep(1300.0, 120, 110), Beep(1300.0, 120))
        ErgSignal.RECORDING_STOPPED -> listOf(Beep(800.0, 800))
        ErgSignal.ERG_LOST -> listOf(Beep(380.0, 170, 130), Beep(380.0, 170, 130), Beep(380.0, 170))
    }

    fun durationMs(p: List<Beep>): Int = p.sumOf { it.ms + it.gapMs }
}

/** Generates the tones itself (sine with a short fade in and out against clicks): no sound files, no library. */
object ToneSynth {
    fun render(pattern: List<Beep>, sampleRate: Int = 22050, amplitude: Double = 0.6): ShortArray {
        val total = pattern.sumOf { (it.ms + it.gapMs) * sampleRate / 1000 }
        val out = ShortArray(total)
        var pos = 0
        for (b in pattern) {
            val n = b.ms * sampleRate / 1000
            val fade = minOf(n / 4, sampleRate / 100) // 10 ms
            for (i in 0 until n) {
                val env = when { i < fade -> i.toDouble() / fade; i >= n - fade -> (n - 1 - i).toDouble() / fade; else -> 1.0 }
                out[pos + i] = (sin(2 * PI * b.freqHz * i / sampleRate) * env * amplitude * Short.MAX_VALUE).toInt().toShort()
            }
            pos += n + b.gapMs * sampleRate / 1000
        }
        return out
    }
}

/**
 * When which signal sounds (pure, without Android): it looks at three inputs per call (rower chosen, phase of recording, ergometer connected) and gives the signals that should now
 * sound. A signal only sounds on a change, and [debounceMs] prevents repeating on a flapping state (a rower who keeps dropping out briefly, a connection that flips back and forth).
 */
class ErgSignalLogic(private val debounceMs: Long = 4000, private val lostDebounceMs: Long = 10_000) {
    private var chosen = false
    private var phase = ErgRecordFlow.Phase.IDLE
    private var connected: Boolean? = null
    private val last = HashMap<ErgSignal, Long>()

    private fun due(s: ErgSignal, now: Long, gap: Long): Boolean = (last[s]?.let { now - it >= gap } ?: true).also { if (it) last[s] = now }

    fun update(nowMs: Long, rowerChosen: Boolean, phaseNow: ErgRecordFlow.Phase, ergConnected: Boolean): List<ErgSignal> {
        val out = ArrayList<ErgSignal>()
        if (rowerChosen && !chosen && due(ErgSignal.ROWER_FOUND, nowMs, debounceMs)) out += ErgSignal.ROWER_FOUND
        chosen = rowerChosen
        if (phaseNow != phase) {
            if (phaseNow == ErgRecordFlow.Phase.ACTIVE && phase == ErgRecordFlow.Phase.WAITING && due(ErgSignal.RECORDING_ACTIVE, nowMs, debounceMs)) out += ErgSignal.RECORDING_ACTIVE
            // stopping: only if something was really being recorded (an aborted countdown is silent)
            if (phaseNow == ErgRecordFlow.Phase.STOPPING && (phase == ErgRecordFlow.Phase.ACTIVE || phase == ErgRecordFlow.Phase.WAITING) && due(ErgSignal.RECORDING_STOPPED, nowMs, debounceMs)) out += ErgSignal.RECORDING_STOPPED
            phase = phaseNow
        }
        val was = connected
        if (was == true && !ergConnected && due(ErgSignal.ERG_LOST, nowMs, lostDebounceMs)) out += ErgSignal.ERG_LOST
        connected = ergConnected
        return out
    }
}

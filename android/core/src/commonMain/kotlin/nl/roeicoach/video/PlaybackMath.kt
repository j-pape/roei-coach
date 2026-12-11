package nl.roeicoach.video

import nl.roeicoach.core.Stroke

/** Pure calculation rules for playback: which stroke belongs to the playback time and when a catch or finish flashes. */
object PlaybackMath {
    enum class EventKind { Catch, Finish }

    class Flash(val kind: EventKind, /** 1 = just happened, decays to 0 at the end of `durationSec`. */ val strength: Float)

    const val FLASH_DURATION_SEC = 0.3

    /** The stroke in which time t falls (catch <= t < next catch), or null. */
    fun strokeAt(strokes: List<Stroke>, t: Double): Stroke? = strokes.lastOrNull { t >= it.catchTimeSec && t < it.nextCatchTimeSec }

    /** Flash for the last catch or finish moment that is at most `FLASH_DURATION_SEC` ago; the most recent wins. */
    fun flashAt(catches: List<Double>, finishes: List<Double>, t: Double): Flash? {
        val c = catches.lastOrNull { it <= t }
        val f = finishes.lastOrNull { it <= t }
        val cAge = if (c != null) t - c else Double.MAX_VALUE
        val fAge = if (f != null) t - f else Double.MAX_VALUE
        val (kind, age) = if (cAge <= fAge) EventKind.Catch to cAge else EventKind.Finish to fAge
        if (age > FLASH_DURATION_SEC) return null
        return Flash(kind, (1 - age / FLASH_DURATION_SEC).toFloat())
    }
}

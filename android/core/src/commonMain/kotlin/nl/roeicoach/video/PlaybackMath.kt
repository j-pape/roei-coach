package nl.roeicoach.video

import nl.roeicoach.core.Stroke

/** Pure rekenregels voor het afspelen: welke haal hoort bij de afspeeltijd en wanneer flitst een catch of finish. */
object PlaybackMath {
    enum class EventKind { Catch, Finish }

    class Flash(val kind: EventKind, /** 1 = net gebeurd, loopt af naar 0 aan het eind van `durationSec`. */ val strength: Float)

    const val FLASH_DURATION_SEC = 0.3

    /** De haal waarin tijd t valt (catch <= t < volgende catch), of null. */
    fun strokeAt(strokes: List<Stroke>, t: Double): Stroke? = strokes.lastOrNull { t >= it.catchTimeSec && t < it.nextCatchTimeSec }

    /** Flits voor het laatste catch- of finish-moment dat hoogstens `FLASH_DURATION_SEC` geleden is; de meest recente wint. */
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

package nl.roeicoach.video

import nl.roeicoach.core.Stroke

/** Herhaalstand van het afspelen: uit, hele video, of één haal (catch tot volgende catch). */
enum class RepeatKind {
    Off, All, Stroke;

    fun next(): RepeatKind = entries[(ordinal + 1) % entries.size]
}

/** Grenslogica van het herhalen (puur, getest in LoopLogicTest). */
object LoopLogic {
    /** Marge (s) waarmee de einde-grens van een haal wordt gehaald voordat de speler het volgende beeld toont. */
    const val END_EPSILON_SEC = 0.03

    /**
     * Interval (start, einde) van de haal `index`: catch tot volgende catch; bij de laatste haal tot het einde van de video.
     * Null bij een ongeldige index of zonder halen.
     */
    fun strokeInterval(strokes: List<Stroke>, index: Int, durationSec: Double): Pair<Double, Double>? {
        val s = strokes.getOrNull(index) ?: return null
        val end = if (index == strokes.lastIndex) durationSec else s.nextCatchTimeSec
        return s.catchTimeSec to end
    }

    /** Welke haal er herhaald moet worden als de stand op "haal" wordt gezet: de haal die nu speelt, anders de eerstvolgende, anders de laatste. */
    fun defaultStroke(strokes: List<Stroke>, positionSec: Double): Int? {
        if (strokes.isEmpty()) return null
        strokes.indexOfFirst { positionSec >= it.catchTimeSec && positionSec < it.nextCatchTimeSec }.let { if (it >= 0) return it }
        strokes.indexOfFirst { it.catchTimeSec > positionSec }.let { if (it >= 0) return it }
        return strokes.lastIndex
    }

    /**
     * Tijdstip (s) waarnaar gesprongen moet worden als de afspeelpositie de einde-grens van de te herhalen haal heeft bereikt, anders null.
     * Alleen in de stand `Stroke`. Een positie ver vóór het begin van de haal (de coach zocht elders) wordt met rust gelaten.
     * Hele video herhalen doet de speler zelf (`Player.REPEAT_MODE_ALL`).
     */
    fun loopTarget(kind: RepeatKind, positionSec: Double, strokes: List<Stroke>, selected: Int?, durationSec: Double): Double? {
        if (kind != RepeatKind.Stroke || selected == null) return null
        val (start, end) = strokeInterval(strokes, selected, durationSec) ?: return null
        if (positionSec < start - 0.5) return null
        return if (positionSec >= end - END_EPSILON_SEC) start else null
    }
}

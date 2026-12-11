package nl.roeicoach.video

import nl.roeicoach.core.Stroke

/** Repeat mode of the playback: off, whole video, or one stroke (catch to next catch). */
enum class RepeatKind {
    Off, All, Stroke;

    fun next(): RepeatKind = entries[(ordinal + 1) % entries.size]
}

/** Boundary logic of repeating (pure, tested in LoopLogicTest). */
object LoopLogic {
    /** Margin (s) with which the end boundary of a stroke is hit before the player shows the next frame. */
    const val END_EPSILON_SEC = 0.03

    /**
     * Interval (start, end) of the stroke `index`: catch to next catch; for the last stroke to the end of the video.
     * Null for an invalid index or without strokes.
     */
    fun strokeInterval(strokes: List<Stroke>, index: Int, durationSec: Double): Pair<Double, Double>? {
        val s = strokes.getOrNull(index) ?: return null
        val end = if (index == strokes.lastIndex) durationSec else s.nextCatchTimeSec
        return s.catchTimeSec to end
    }

    /** Which stroke is to be repeated when the mode is set to "stroke": the stroke now playing, otherwise the next one, otherwise the last. */
    fun defaultStroke(strokes: List<Stroke>, positionSec: Double): Int? {
        if (strokes.isEmpty()) return null
        strokes.indexOfFirst { positionSec >= it.catchTimeSec && positionSec < it.nextCatchTimeSec }.let { if (it >= 0) return it }
        strokes.indexOfFirst { it.catchTimeSec > positionSec }.let { if (it >= 0) return it }
        return strokes.lastIndex
    }

    /**
     * Time (s) to jump to when the playback position has reached the end boundary of the stroke to repeat, otherwise null.
     * Only in the `Stroke` mode. A position far before the start of the stroke (the coach sought elsewhere) is left alone.
     * Repeating the whole video is done by the player itself (`Player.REPEAT_MODE_ALL`).
     */
    fun loopTarget(kind: RepeatKind, positionSec: Double, strokes: List<Stroke>, selected: Int?, durationSec: Double): Double? {
        if (kind != RepeatKind.Stroke || selected == null) return null
        val (start, end) = strokeInterval(strokes, selected, durationSec) ?: return null
        if (positionSec < start - 0.5) return null
        return if (positionSec >= end - END_EPSILON_SEC) start else null
    }
}

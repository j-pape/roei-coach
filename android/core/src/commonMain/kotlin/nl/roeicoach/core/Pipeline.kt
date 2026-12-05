// Correspondeert met lab/src/analysis/pipeline.ts
package nl.roeicoach.core

class VideoSize(val width: Double, val height: Double)

class Derived(
    val tracks: List<Track>,
    /** Halen van track 0 (de enige persoon voorlopig). */
    val strokes: StrokeResult,
)

val EMPTY_STROKES = StrokeResult(emptyList(), emptyList(), emptyList())

/** Afgeleide data uit gladgestreken frames: zijde, richting, signalen, halen. */
fun derive(frames: List<Frame>, size: VideoSize, params: AnalysisParams): Derived {
    val slots = frames.fold(0) { n, f -> maxOf(n, f.persons.size) }
    val tracks = ArrayList<Track>()
    for (k in 0 until slots) {
        val scores = sideVisibilityScores(frames, k)
        val side = params.signals.side ?: pickSide(scores)
        val dir = detectDirection(frames, size.width, params.signals.minVisibility, k)
        tracks.add(
            Track(
                personIndex = k,
                side = side,
                sideScores = scores,
                direction = dir.direction,
                directionConfidence = dir.confidence,
                signals = computeSignals(frames, k, side, dir.direction, size.width, size.height, params.signals.minVisibility),
            ),
        )
    }
    val first = tracks.firstOrNull()
    var strokes = EMPTY_STROKES
    if (first != null) {
        strokes = if (params.strokes.method == StrokeMethod.Cycle) {
            val c = params.strokes.cycle
            detectStrokesCycle(
                cycleInputs(
                    frames, first.personIndex, first.side, first.direction, size.width, size.height, params.signals.minVisibility,
                    DEFAULT_WRIST_GATE.copy(wristJumpTorsos = c.wristJumpTorsos, wristJumpNeighbours = 2, wristBelowKneeTorsos = c.wristBelowKneeTorsos),
                    if (c.legModel == LegModelKind.Constrained) legModel(frames, first.personIndex, first.side, size.width, size.height, params.signals.minVisibility) else null,
                ),
                params.strokes,
                params.signals.minVisibility,
            )
        } else {
            val hand = detectStrokes(frames.map { it.timeSec }, first.signals.handPosition, params.strokes)
            if (params.strokes.eventDefinition == EventDefinition.BLADE) {
                val hh = handHeightSeries(frames, first.personIndex, first.side, size.width, size.height, params.signals.minVisibility)
                refineStrokeEvents(frames.map { it.timeSec }, hh, hand, params.strokes)
            } else {
                hand
            }
        }
    }
    if (first != null && strokes.strokes.isNotEmpty()) {
        // robuuste SPM: periode uit de autocorrelatie van het cyclussignaal (ook bij de handmethode), zie Tempo.kt
        val c = params.strokes.cycle
        val inp = cycleInputs(
            frames, first.personIndex, first.side, first.direction, size.width, size.height, params.signals.minVisibility,
            DEFAULT_WRIST_GATE.copy(wristJumpTorsos = c.wristJumpTorsos, wristJumpNeighbours = 2, wristBelowKneeTorsos = c.wristBelowKneeTorsos),
            null,
        )
        val fused = fuseCycle(inp, c, params.signals.minVisibility)
        val samples = ArrayList<Sample>()
        for (i in inp.times.indices) fused[i]?.let { samples.add(Sample(inp.times[i], it)) }
        strokes = StrokeResult(strokes.catches, strokes.finishes, applyRobustTempo(strokes.strokes, estimatePeriods(samples, c), params.strokes.rollingStrokes))
    }
    return Derived(tracks, strokes)
}

class Analysis(val frames: List<Frame>, val derived: Derived)

/** Volledige keten: One Euro op de ruwe landmarks, daarna `derive`. */
fun analyse(raw: List<RawFrame>, size: VideoSize, params: AnalysisParams): Analysis {
    val frames = smoothFrames(raw, params.smoothing)
    return Analysis(frames, derive(frames, size, params))
}

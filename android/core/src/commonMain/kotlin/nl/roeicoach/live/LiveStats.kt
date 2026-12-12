package nl.roeicoach.live

import nl.roeicoach.core.Roi
import kotlin.concurrent.Volatile

/** What the screen needs from the live analysis for one frame. */
class LiveView(
    val timeSec: Double,
    val hasPerson: Boolean,
    /** Follow frame (normalised), for a dotted line around the rower. */
    val roi: Roi?,
    val torsoPx: Double,
    val sizeLevel: SizeLevel,
    /** Rolling SPM (last stroke), null = not yet known. */
    val spm: Double?,
    val strokeCount: Int,
    /** Recovery per stroke (sum over the last [nl.roeicoach.core.LiveRatio.WINDOW] strokes, "1 : x"), null = not yet known. */
    val ratio: Double?,
    val analysisFps: Double,
    val avgMs: Double,
    /** The rower is lost (temporarily). */
    val lost: Boolean,
)

sealed interface LiveEvent {
    class Catch(val timeSec: Double) : LiveEvent
    class Finish(val timeSec: Double) : LiveEvent
    /** Lost for too long: the analysis has stopped; the coach must tap again. */
    data object Lost : LiveEvent
    data object Started : LiveEvent
    /** The displayed frame rotated (different orientation or resolution): coordinates are no longer comparable, the coach must tap again. */
    data object ViewChanged : LiveEvent

    /** Ergometer mode: the rower was chosen automatically (normalised centre of the hull in the displayed frame). */
    class AutoSelected(val x: Double, val y: Double) : LiveEvent
}

/** Average (over all frames since the start) and moving average of one step, in ms. */
class Acc {
    @Volatile var sum = 0.0; @Volatile var n = 0L; @Volatile var ema = 0.0
    private val vals = DoubleArray(4000)
    fun add(v: Double) { if (n < vals.size) vals[n.toInt()] = v; sum += v; n++; ema = if (n < 5) v else ema + 0.05 * (v - ema) }
    val avg: Double get() = if (n == 0L) 0.0 else sum / n
    /** Percentile (0..1) over the first 4000 values; 0 without measurements. */
    fun pct(p: Double): Double { val k = minOf(n.toInt(), vals.size); if (k == 0) return 0.0; val a = vals.copyOf(k); a.sort(); return a[((k - 1) * p).toInt()] }
}

/** Time per step in ms (average per frame) and counts, for the Analyse-info and the HUD. */
class LiveStats {
    /** Split times per frame (ms). `queue` = waiting time of the frame before the pose thread picks it up. */
    val copy = Acc(); val queue = Acc(); val cropYuv = Acc(); val cropBitmap = Acc(); val mpImage = Acc(); val detect = Acc(); val convert = Acc()
    val rest = Acc(); val redetect = Acc(); val poseThread = Acc(); val roiSrcPx = Acc()
    @Volatile var generalPathFrames = 0L
    @Volatile var lostFrames = 0L
    @Volatile var framesIn = 0L        // offered by the source (after fps filter)
    @Volatile var framesDropped = 0L   // offered but replaced by a newer frame
    @Volatile var framesDone = 0L
    @Volatile var cropMs = 0.0; @Volatile var poseMs = 0.0; @Volatile var fastMs = 0.0
    @Volatile var poseThreadMs = 0.0
    @Volatile var latencyMs = 0.0
    /** Copy of the camera frame to our buffers (camera thread), ms per frame. */
    @Volatile var copyMs = 0.0
    @Volatile var fpsSwitches = 0
    @Volatile var startedAtMs = 0L
    private val ema = 0.05
    fun mix(old: Double, v: Double, n: Long) = if (n < 5) v else old + ema * (v - old)
}

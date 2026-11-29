package nl.roeicoach.analysis

import nl.roeicoach.core.BoatSample
import nl.roeicoach.core.APP_HULL
import nl.roeicoach.core.APP_TAP_TRACK
import nl.roeicoach.core.GrayImage
import nl.roeicoach.core.HullHint
import nl.roeicoach.core.HullTracker
import nl.roeicoach.core.Pt
import nl.roeicoach.video.LumaCrop
import nl.roeicoach.video.YuvFrame

/** Tijd van de pixelstap (ns totaal) en aantal verwerkte beelden, voor de analyse-info. */
class HullTiming(
    val hullNs: Long, val hullCropNs: Long, val hullFrames: Int,
    val tapNs: Long, val tapFrames: Int,
    /** Onderdelen van de romp-stap (ns totaal): piramide, volgen (LK + consensus), zaaien (masker + hoeken). */
    val pyramidNs: Long, val trackNs: Long, val seedNs: Long,
)

/**
 * Pixelstap per beeld: knipt uit de luma van het gedecodeerde frame de uitsnede rond de roeier (romp-strook) en rond het getikte bootpunt,
 * en geeft ze aan de trackers uit :core (`HullTracker`, dezelfde code als de golden-test). De hint (heup, romplengte, lichaamsomlijning)
 * komt uit de pose van hetzelfde beeld.
 *
 * `tapNorm`: het getikte bootpunt (voetenbord of boeg), genormaliseerd in het getoonde beeld, op het eerste beeld van de analyse.
 */
class HullStep(private val vw: Int, private val vh: Int, private val rotation: Int, tapNorm: Pt?) {
    private val hull = HullTracker(APP_HULL)
    private val tap = tapNorm?.let { HullTracker(APP_TAP_TRACK, Pt(it.x * vw, it.y * vh)) }
    private var buf = ByteArray(0)
    private var hullNs = 0L
    private var hullCropNs = 0L
    private var hullFrames = 0
    private var tapNs = 0L
    private var tapFrames = 0
    private var pyramidNs = 0L
    private var trackNs = 0L
    private var seedNs = 0L

    class Result(val boat: BoatSample?, val tap: BoatSample?)

    private fun run(tracker: HullTracker, frame: YuvFrame, hint: HullHint, isHull: Boolean): BoatSample? {
        val t0 = System.nanoTime()
        val r = tracker.cropRegion(hint.hip, hint.torsoPx, vw, vh) ?: return null
        val w = r.x1 - r.x0
        val h = r.y1 - r.y0
        if (w < 16 || h < 16) return null
        if (buf.size < w * h) buf = ByteArray(w * h)
        LumaCrop.crop(frame, rotation, r.x0, r.y0, r.x1, r.y1, buf)
        val t1 = System.nanoTime()
        val s = tracker.update(GrayImage(buf, w, h, r.x0, r.y0), hint)
        val t2 = System.nanoTime()
        if (isHull) {
            hullCropNs += t1 - t0; hullNs += t2 - t0; hullFrames++
            pyramidNs += tracker.lastPyramidNs; trackNs += tracker.lastTrackNs; seedNs += tracker.lastSeedNs
        } else { tapNs += t2 - t0; tapFrames++ }
        return BoatSample(s.tx, s.ty, s.ok, s.inliers)
    }

    fun step(frame: YuvFrame, hint: HullHint): Result = Result(run(hull, frame, hint, true), tap?.let { run(it, frame, hint, false) })

    val timing: HullTiming get() = HullTiming(hullNs, hullCropNs, hullFrames, tapNs, tapFrames, pyramidNs, trackNs, seedNs)
}

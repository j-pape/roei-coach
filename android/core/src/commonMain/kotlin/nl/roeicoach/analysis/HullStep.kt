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

/** Time of the pixel step (ns total) and number of processed frames, for the analysis info. */
class HullTiming(
    val hullNs: Long, val hullCropNs: Long, val hullFrames: Int,
    val tapNs: Long, val tapFrames: Int,
    /** Parts of the hull step (ns total): pyramid, tracking (LK + consensus), seeding (mask + corners). */
    val pyramidNs: Long, val trackNs: Long, val seedNs: Long,
)

/**
 * Pixel step per frame: cuts from the luma of the decoded frame the crop around the rower (hull strip) and around the tapped boat point,
 * and hands them to the trackers from :core (`HullTracker`, the same code as the golden test). The hint (hip, trunk length, body outline)
 * comes from the pose of the same frame.
 *
 * `tapNorm`: the tapped boat point (foot stretcher or bow), normalised in the displayed image, on the first frame of the analysis.
 */
class HullStep(private val vw: Int, private val vh: Int, private val rotation: Int, tapNorm: Pt?) {
    private val hull = HullTracker(APP_HULL)
    private var tap = tapNorm?.let { HullTracker(APP_TAP_TRACK, Pt(it.x * vw, it.y * vh)) }
    /** Offset for a re-seeded boat point: the new follower starts at zero, the chain (boat displacement) continues from the last value. */
    private var tapBase = Pt(0.0, 0.0)
    private var lastTap: BoatSample? = null
    private var tapBadRun = 0
    /** Tapped or automatically seeded? Only for automatic do re-seeding and [autoSeedPx] apply. */
    private var tapIsAuto = false
    /** Position (pixels of the displayed image) of the first automatic seeding; null = not (yet) seeded or tapped. */
    var autoSeedPx: Pt? = null; private set
    var reseeds = 0; private set
    /** A boat-point follower is running. */
    val tapActive: Boolean get() = tap != null
    /** The boat-point follower had no reliable measurement for the last [LOST_AFTER_FRAMES] measurements in a row: time to re-seed. */
    val tapLost: Boolean get() = tap != null && tapBadRun >= LOST_AFTER_FRAMES

    /** Seeds a boat-point follower at `px` (pixels of the displayed image, the current frame); on re-seeding the chain continues. */
    fun seedTap(px: Pt, auto: Boolean = true) {
        val old = tap != null
        if (old) { lastTap?.let { tapBase = Pt(it.tx, it.ty) }; reseeds++ } else { tapBase = Pt(0.0, 0.0); autoSeedPx = px }
        tap = HullTracker(APP_TAP_TRACK, px)
        tapIsAuto = auto
        tapBadRun = 0
    }
    private var buf = ByteArray(0)
    private var hullNs = 0L
    private var hullCropNs = 0L
    private var hullFrames = 0
    private var tapNs = 0L
    private var tapFrames = 0
    private var pyramidNs = 0L
    private var trackNs = 0L
    private var seedNs = 0L

    /** `fillPrev`: the interpolation for the previous (skipped) frame, which the caller puts in that RawFrame. */
    class Result(val boat: BoatSample?, val tap: BoatSample?, val fillPrev: BoatSample? = null, val hullSkipped: Boolean = false)

    /** How often the hull tracking runs: every frame, every 2nd frame, or every 2nd frame as long as the boat point is reliable (see [LiveParams]). */
    enum class Stride { Every, Half, Adaptive }
    var stride = Stride.Every
    private var frameNo = 0
    private var prevSkipped = false
    private var lastHull: BoatSample? = null
    private val tapOk = ArrayDeque<Boolean>()
    var skippedFrames = 0; private set

    private fun tapReliable(): Boolean {
        if (tap == null || tapOk.size < nl.roeicoach.live.LiveParams.HULL_SKIP_TAP_WINDOW) return false
        return tapOk.count { it }.toDouble() / tapOk.size >= nl.roeicoach.live.LiveParams.HULL_SKIP_TAP_OK_FRACTION
    }

    private fun run(tracker: HullTracker, frame: YuvFrame, hint: HullHint, isHull: Boolean): BoatSample? {
        val t0 = nl.roeicoach.core.MonoClock.nanoTime()
        val r = tracker.cropRegion(hint.hip, hint.torsoPx, vw, vh) ?: return null
        val w = r.x1 - r.x0
        val h = r.y1 - r.y0
        if (w < 16 || h < 16) return null
        if (buf.size < w * h) buf = ByteArray(w * h)
        LumaCrop.crop(frame, rotation, r.x0, r.y0, r.x1, r.y1, buf)
        val t1 = nl.roeicoach.core.MonoClock.nanoTime()
        val s = tracker.update(GrayImage(buf, w, h, r.x0, r.y0), hint)
        val t2 = nl.roeicoach.core.MonoClock.nanoTime()
        if (isHull) {
            hullCropNs += t1 - t0; hullNs += t2 - t0; hullFrames++
            pyramidNs += tracker.lastPyramidNs; trackNs += tracker.lastTrackNs; seedNs += tracker.lastSeedNs
        } else { tapNs += t2 - t0; tapFrames++ }
        return if (isHull) BoatSample(s.tx, s.ty, s.ok, s.inliers) else BoatSample(s.tx + tapBase.x, s.ty + tapBase.y, s.ok, s.inliers)
    }

    fun step(frame: YuvFrame, hint: HullHint): Result {
        val skip = when (stride) {
            Stride.Every -> false
            Stride.Half -> frameNo % 2 == 1
            Stride.Adaptive -> tapReliable() && !prevSkipped
        }
        frameNo++
        // the boat point first, so that the reliability of this frame already counts for the next
        val t = tap?.let { run(it, frame, hint, false) }
        if (t != null) {
            lastTap = t; tapBadRun = if (t.ok) 0 else tapBadRun + 1
            tapOk.addLast(t.ok); while (tapOk.size > nl.roeicoach.live.LiveParams.HULL_SKIP_TAP_WINDOW) tapOk.removeFirst()
        }
        if (skip) { prevSkipped = true; skippedFrames++; return Result(null, t, null, true) }
        val b = run(hull, frame, hint, true)
        val fill = if (prevSkipped && b != null) lastHull?.let { nl.roeicoach.core.fillSkippedBoat(it, b) } else null
        prevSkipped = false
        lastHull = b
        return Result(b, t, fill)
    }

    fun hasTapSeed(): Boolean = tap != null

    val timing: HullTiming get() = HullTiming(hullNs, hullCropNs, hullFrames, tapNs, tapFrames, pyramidNs, trackNs, seedNs)

    companion object {
        /** 1.5 s without reliable measurement at 30 fps. */
        const val LOST_AFTER_FRAMES = 45
    }
}

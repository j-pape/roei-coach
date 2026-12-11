package nl.roeicoach.analysis

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import nl.roeicoach.core.DEFAULT_PARAMS
import nl.roeicoach.core.MonoClock
import nl.roeicoach.core.PersonRoi
import nl.roeicoach.core.Pt
import nl.roeicoach.core.RawFrame
import nl.roeicoach.core.Roi
import nl.roeicoach.core.VideoSize
import nl.roeicoach.core.hintFromPose
import nl.roeicoach.video.FrameRaster
import kotlin.math.roundToLong

/**
 * Image processing per video (shared by Android and iOS; the platform side supplies [FrameSource] and [PoseDetectorFactory]): decoding on the analysis grid, per frame cutting the crop of the follow camera (Roi from :core) at full
 * resolution, running it through MediaPipe and mapping the landmarks back to image coordinates. Same chain as
 * lab/src/pose/videoAnalysis.ts (without hull tracking), with two extensions for identity:
 *  - if MediaPipe sees several persons in the crop (crew), the person closest to the previous position counts, not the largest;
 *  - if the rower is lost for 10 frames in a row, a re-detection follows every 10 frames on a wider crop around the last position
 *    (after 30 frames on the full image) and the frame then stays on the person closest to it. The loss episodes
 *    are counted and shown honestly.
 */
object RiderExtractor {
    const val FPS = 30.0
    const val LONG_SIDE_PX = PersonFollower.LONG_SIDE_PX

    private class LostTooLong : RuntimeException()

    suspend fun extract(
        /** Frames on the analysis grid (Android: MediaCodec, iOS: AVAssetReader). */
        source: FrameSource,
        /** Creates the pose detectors (Android: MediaPipe, iOS: Swift bridge). */
        detectors: PoseDetectorFactory,
        initialRoi: Roi,
        startSec: Double = 0.0,
        fps: Double = FPS,
        preferGpu: Boolean = false,
        /** Tapped boat point (foot stretcher or bow), normalised in the displayed image on the frame where the analysis starts; null = skipped. */
        footTap: Pt? = null,
        /** Hull tracking on (default); off only for comparisons. */
        hullTracking: Boolean = true,
        /** Automatic boat point (see [AutoFoot]): seeds a point follower itself after the first strokes; only used without a tapped point. */
        autoFoot: Boolean = false,
        hullStride: HullStep.Stride = HullStep.Stride.Every,
        onProgress: (done: Int, total: Int) -> Unit,
    ): RawExtraction {
        val decoder = source
        val info = decoder.probe()
        val first = FrameRaster.firstIndexAtOrAfter(startSec, fps)
        val total = maxOf(0, FrameRaster.frameCount(info.durationSec, fps) - first)
        val vw = info.width.toDouble()
        val vh = info.height.toDouble()
        val hullStep = if (hullTracking) HullStep(info.width, info.height, info.rotation, footTap) else null
        hullStep?.stride = hullStride
        val auto = if (autoFoot && hullStep != null && footTap == null) AutoFoot(info.width, info.height, hullStep) else null
        val frames = ArrayList<RawFrame>(total)
        val started = (MonoClock.nanoTime() / 1_000_000)
        var decW = 0
        var decH = 0
        var follower: PersonFollower? = null
        var delegateUsed = "CPU"
        try {
            PersonFollower(detectors, vw, vh, info.rotation, fps, initialRoi, preferGpu, PoseModel.forUse(PoseUse.RecordedAnalysis)).use { f ->
                follower = f
                delegateUsed = f.delegateUsed
                try {
                    decoder.decodeRaster(fps, startSec) { i, pts, frame ->
                        currentCoroutineContext().ensureActive()
                        decW = frame.width; decH = frame.height
                        // timestamp in ms on the nominal grid, strictly increasing (required by MediaPipe in VIDEO mode)
                        val step = f.process(frame, pts, (FrameRaster.nominalTimeSec(i, fps) * 1000).roundToLong())
                        if (step.stopped) throw LostTooLong()
                        // pixel step: hull and tapped boat point, with the pose of this frame as hint (hip, trunk length, body outline)
                        val hs = hullStep?.step(frame, hintFromPose(step.chosen, vw, vh, pts))
                        hs?.fillPrev?.let { fp -> frames.lastIndex.takeIf { it >= 0 }?.let { k -> val p = frames[k]; frames[k] = RawFrame(p.index, p.timeSec, p.persons, p.rois, fp, p.tap) } }
                        frames.add(RawFrame(i, pts, listOfNotNull(step.chosen), listOf(PersonRoi(0, step.usedRoi)), hs?.boat, hs?.tap))
                        auto?.onFrame(frames, VideoSize(vw, vh), PARAMS)
                        onProgress(frames.size, total)
                    }
                } catch (_: LostTooLong) {
                }
            }
        } finally {
            // PersonFollower closes itself via use
        }
        val f = follower!!
        val elapsed = (MonoClock.nanoTime() / 1_000_000) - started
        fun med(a: List<Double>) = if (a.isEmpty()) 0.0 else a.sorted()[a.size / 2]
        val hullTiming = hullStep?.timing
        val timing = Timing(
            decodeMs = maxOf(0L, elapsed - (f.cropNs + f.poseNs + f.redetectNs + (hullTiming?.let { it.hullNs + it.tapNs } ?: 0L)) / 1_000_000), cropMs = f.cropNs / 1_000_000, poseMs = f.poseNs / 1_000_000,
            redetectMs = f.redetectNs / 1_000_000, decoderName = decoder.decoderName, decoderHardware = decoder.decoderHardware,
            softwareFallback = decoder.softwareFallback, delegate = delegateUsed, torsoMedianPx = med(f.torsos), torsoMinPx = f.torsos.minOrNull() ?: 0.0,
            cropMedianPx = med(f.crops), cropMinPx = f.crops.minOrNull() ?: 0.0, hull = hullTiming,
        )
        return RawExtraction(
            info, fps, frames, initialRoi, elapsed, f.detected, startSec,
            decW, decH, if (f.cropMin == Int.MAX_VALUE) 0 else f.cropMin, f.cropMax, f.lostEpisodes, f.refound, timing, f.stoppedAt,
            footTap?.let { Pt(it.x * vw, it.y * vh) } ?: hullStep?.autoSeedPx,
            footAuto = footTap == null && hullStep?.autoSeedPx != null,
            autoReseeds = hullStep?.reseeds ?: 0,
            tapLabel = if (footTap == null && hullStep?.autoSeedPx != null) "tap-auto" else null,
            tapScale = if (footTap == null && hullStep?.autoSeedPx != null) AutoFoot.AUTO_CONFIDENCE_SCALE else 1.0,
        )
    }

    /**
     * Parameters of the app: the default values from :core (hand method, like the lab UI). The cycle method (hip and knee angle) is
     * better or worse depending on the clip (J07 better, J06 much worse, see README), so not the default.
     */
    val PARAMS = DEFAULT_PARAMS
}

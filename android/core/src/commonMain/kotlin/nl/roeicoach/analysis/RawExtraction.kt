package nl.roeicoach.analysis

import nl.roeicoach.core.Pt
import nl.roeicoach.core.RawFrame
import nl.roeicoach.core.Roi
import nl.roeicoach.video.VideoInfo

/** Outcome of the image processing: raw landmarks per raster frame (the input of the calculation core in :core). */
/** Time breakdown of the image processing (ms total) and measurements for the analysis info. */
class Timing(
    val decodeMs: Long,
    val cropMs: Long,
    val poseMs: Long,
    val redetectMs: Long,
    val decoderName: String?,
    val decoderHardware: Boolean?,
    val softwareFallback: Boolean,
    val delegate: String,
    /** Trunk length (shoulder-hip) in source pixels over the frames with a rower, and the long side of the crop in source pixels. */
    val torsoMedianPx: Double,
    val torsoMinPx: Double,
    val cropMedianPx: Double,
    val cropMinPx: Double,
    /** Pixel step of hull and boat-point tracking (see [HullStep]); null if it was not running. */
    val hull: HullTiming? = null,
)

class RawExtraction(
    val video: VideoInfo,
    val fps: Double,
    val frames: List<RawFrame>,
    val initialRoi: Roi,
    /** Time the image processing took (decoding, cropping, MediaPipe), in ms. */
    val elapsedMs: Long,
    val detectedFrames: Int,
    val startSec: Double,
    /** Dimensions of the decoded source frame (proof that cropping happens at full resolution) and the smallest/largest crop in source pixels. */
    val decodedWidth: Int,
    val decodedHeight: Int,
    val cropSourceMinPx: Int,
    val cropSourceMaxPx: Int,
    /** Number of times the rower was lost for 10 or more consecutive frames and how often he was found again with a re-detection. */
    val lostEpisodes: Int,
    val refound: Int,
    val timing: Timing,
    /** Time at which the analysis was stopped because the rower was lost too long (identity can no longer be guaranteed); null = whole video. */
    val stoppedAtSec: Double?,
    /** Tapped boat point (foot stretcher or bow) in pixels of the displayed image on the first frame of the analysis; null = not designated. */
    val footTapPx: Pt? = null,
    /** The boat point was seeded by the app itself (no tap from the coach); `footTapPx` is then the location of the first seeding. */
    val footAuto: Boolean = false,
    /** Number of re-seedings of the automatic boat point after the first. */
    val autoReseeds: Int = 0,
    /** Source name and confidence scale of the boat frame of the boat point in :core (see `buildBoatFrame`); the default for a real tap. */
    val tapLabel: String? = null,
    val tapScale: Double = 1.0,
) {
    val trackedFraction: Double get() = if (frames.isEmpty()) 0.0 else detectedFrames.toDouble() / frames.size
}

/** Raw outcome of crew tracking: per seat (0 = stroke) its own [RawExtraction] with a shared boat frame (hull tracking runs once per boat). */
class CrewRaw(
    val seats: List<RawExtraction>,
    /** Per seat: number of frames in which the seat was rejected by the crew rules (order, same person, outside the stroke seat). */
    val vetoed: IntArray,
    /** Per seat: number of frames without detection. */
    val missing: IntArray,
    val direction: Int,
    /** Per seat: candidates rejected by the rigid seat model (outside the stroke seat). */
    val rejected: IntArray = IntArray(seats.size),
)

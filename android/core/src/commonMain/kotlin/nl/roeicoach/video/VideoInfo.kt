package nl.roeicoach.video

/** Properties of the video as the coach sees it (after rotation). */
class VideoInfo(
    /** Dimensions of the displayed image (after rotation). */
    val width: Int,
    val height: Int,
    val rotation: Int,
    val durationSec: Double,
    val mime: String,
    val frameRateHint: Double,
)

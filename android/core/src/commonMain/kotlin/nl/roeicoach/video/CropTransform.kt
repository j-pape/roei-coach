package nl.roeicoach.video

import nl.roeicoach.core.Roi
import kotlin.math.max
import kotlin.math.min

/**
 * Coordinates between the displayed image (after rotation, normalised 0..1, y down) and the decoded source image.
 * `rotation` = the rotation applied when displaying (clockwise, 0/90/180/270; MediaFormat.KEY_ROTATION).
 * All landmarks and frames of the analysis are in the displayed image; only cropping from the source frame converts here.
 */
object CropTransform {
    /** Dimensions of the displayed image. */
    fun displayWidth(srcW: Int, srcH: Int, rotation: Int): Int = if (rotation == 90 || rotation == 270) srcH else srcW
    fun displayHeight(srcW: Int, srcH: Int, rotation: Int): Int = if (rotation == 90 || rotation == 270) srcW else srcH

    /** Point (u, v) in the displayed image to the corresponding point (x, y) in the source image, both normalised. */
    fun displayToSource(u: Double, v: Double, rotation: Int): Pair<Double, Double> = when (((rotation % 360) + 360) % 360) {
        90 -> v to 1 - u
        180 -> 1 - u to 1 - v
        270 -> 1 - v to u
        else -> u to v
    }

    /** The frame (displayed image) as a rectangle in source pixels: (x0, y0, x1, y1), clamped to the source image. */
    fun sourceRect(roi: Roi, srcW: Int, srcH: Int, rotation: Int): DoubleArray {
        val (ax, ay) = displayToSource(roi.x, roi.y, rotation)
        val (bx, by) = displayToSource(roi.x + roi.w, roi.y + roi.h, rotation)
        return doubleArrayOf(
            max(0.0, min(ax, bx)) * srcW, max(0.0, min(ay, by)) * srcH,
            min(1.0, max(ax, bx)) * srcW, min(1.0, max(ay, by)) * srcH,
        )
    }
}

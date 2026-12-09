package nl.roeicoach.video

import nl.roeicoach.core.Roi
import kotlin.math.max
import kotlin.math.min

/**
 * Coördinaten tussen het getoonde beeld (na rotatie, genormaliseerd 0..1, y omlaag) en het gedecodeerde bronbeeld.
 * `rotation` = de rotatie die bij het tonen wordt toegepast (kloksgewijs, 0/90/180/270; MediaFormat.KEY_ROTATION).
 * Alle landmarks en kaders van de analyse staan in het getoonde beeld; alleen het knippen uit het bronframe rekent hier om.
 */
object CropTransform {
    /** Afmetingen van het getoonde beeld. */
    fun displayWidth(srcW: Int, srcH: Int, rotation: Int): Int = if (rotation == 90 || rotation == 270) srcH else srcW
    fun displayHeight(srcW: Int, srcH: Int, rotation: Int): Int = if (rotation == 90 || rotation == 270) srcW else srcH

    /** Punt (u, v) in het getoonde beeld naar het bijbehorende punt (x, y) in het bronbeeld, beide genormaliseerd. */
    fun displayToSource(u: Double, v: Double, rotation: Int): Pair<Double, Double> = when (((rotation % 360) + 360) % 360) {
        90 -> v to 1 - u
        180 -> 1 - u to 1 - v
        270 -> 1 - v to u
        else -> u to v
    }

    /** Het kader (getoonde beeld) als rechthoek in bronpixels: (x0, y0, x1, y1), begrensd op het bronbeeld. */
    fun sourceRect(roi: Roi, srcW: Int, srcH: Int, rotation: Int): DoubleArray {
        val (ax, ay) = displayToSource(roi.x, roi.y, rotation)
        val (bx, by) = displayToSource(roi.x + roi.w, roi.y + roi.h, rotation)
        return doubleArrayOf(
            max(0.0, min(ax, bx)) * srcW, max(0.0, min(ay, by)) * srcH,
            min(1.0, max(ax, bx)) * srcW, min(1.0, max(ay, by)) * srcH,
        )
    }
}

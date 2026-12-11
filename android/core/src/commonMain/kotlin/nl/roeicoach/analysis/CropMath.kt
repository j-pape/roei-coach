package nl.roeicoach.analysis

import nl.roeicoach.core.Roi
import nl.roeicoach.video.CropTransform
import kotlin.math.max
import kotlin.math.roundToInt

object CropMath {
    /** Long side of the crop in pixels of the decoded source frame (for the check that cropping happens at full resolution). */
    fun sourceLongSidePx(roi: Roi, srcW: Int, srcH: Int, rotation: Int): Int {
        val r = CropTransform.sourceRect(roi, srcW, srcH, rotation)
        return max(r[2] - r[0], r[3] - r[1]).roundToInt()
    }
}

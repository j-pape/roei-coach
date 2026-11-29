package nl.roeicoach.analysis

import nl.roeicoach.core.Roi
import nl.roeicoach.video.CropTransform
import kotlin.math.max
import kotlin.math.roundToInt

object CropMath {
    /** Lange zijde van de uitsnede in pixels van het gedecodeerde bronframe (voor de controle dat op volle resolutie wordt geknipt). */
    fun sourceLongSidePx(roi: Roi, srcW: Int, srcH: Int, rotation: Int): Int {
        val r = CropTransform.sourceRect(roi, srcW, srcH, rotation)
        return max(r[2] - r[0], r[3] - r[1]).roundToInt()
    }
}

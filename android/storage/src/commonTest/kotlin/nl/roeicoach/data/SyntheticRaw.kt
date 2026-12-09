package nl.roeicoach.data

import nl.roeicoach.analysis.RawExtraction
import nl.roeicoach.analysis.Timing
import nl.roeicoach.core.BoatSample
import nl.roeicoach.core.Landmark
import nl.roeicoach.core.PersonRoi
import nl.roeicoach.core.Pt
import nl.roeicoach.core.RawFrame
import nl.roeicoach.core.Roi
import nl.roeicoach.live.GpsPoint
import nl.roeicoach.video.VideoInfo
import kotlin.math.PI
import kotlin.math.cos

/** Een synthetische roeier (zijaanzicht, voeten rechts) met een zuivere haalbeweging, genoeg voor de opslagtests; de echte golden-invoer staat in `:app` (Robolectric-tests). */
object SyntheticRaw {
    fun pose(s: Double): List<Landmark> {
        // s: 1 = catch (benen ingetrokken, armen voor), 0 = finish (benen gestrekt, romp achterover)
        val hipX = 0.40 + 0.14 * s
        val hipY = 0.55
        val ankle = Pt(0.74, 0.66)
        val kneeX = hipX + 0.45 * (ankle.x - hipX)
        val kneeY = 0.55 - 0.12 * s
        val shX = hipX - 0.16 * (1 - s) + 0.07 * s
        val shY = hipY - 0.20
        val handX = shX + 0.06 + 0.16 * s
        val handY = shY + 0.12
        val pts = Array(33) { Landmark(0.5, 0.5, 0.0, 0.9) }
        fun set(i: Int, x: Double, y: Double) { pts[i] = Landmark(x, y, 0.0, 0.95) }
        set(0, shX + 0.04, shY - 0.07)
        for (i in intArrayOf(11, 12)) set(i, shX, shY)
        for (i in intArrayOf(13, 14)) set(i, (shX + handX) / 2, (shY + handY) / 2 + 0.03)
        for (i in intArrayOf(15, 16)) set(i, handX, handY)
        for (i in intArrayOf(23, 24)) set(i, hipX, hipY)
        for (i in intArrayOf(25, 26)) set(i, kneeX, kneeY)
        for (i in intArrayOf(27, 28, 29, 30)) set(i, ankle.x, ankle.y)
        for (i in intArrayOf(31, 32)) set(i, ankle.x + 0.04, ankle.y)
        return pts.toList()
    }

    fun raw(seconds: Int = 24, fps: Int = 30, spm: Double = 24.0, withRois: Boolean = false): RawExtraction {
        val n = seconds * fps
        val frames = List(n) { i ->
            val t = i.toDouble() / fps
            val s = 0.5 + 0.5 * cos(2 * PI * t * spm / 60.0)
            RawFrame(
                i, t, listOf(pose(s)), if (withRois && i % 2 == 0) listOf(PersonRoi(0, Roi(0.3, 0.2, 0.5, 0.6))) else null,
                BoatSample(0.01 * i, 0.5, i % 5 != 0, 12 + i % 3), if (withRois && i % 4 == 0) BoatSample(1.25, -0.5, true, 7) else null,
            )
        }
        val video = VideoInfo(1920, 1080, 0, n.toDouble() / fps, "video/avc", fps.toDouble())
        val timing = Timing(10, 20, 30, 40, "decoder", true, false, "CPU", 120.5, 100.0, 300.25, 250.0)
        return RawExtraction(video, fps.toDouble(), frames, Roi(0.3, 0.2, 0.5, 0.6), 1234, n, 0.0, 1920, 1080, 100, 400, 0, 0, timing, null, Pt(1000.5, 700.25), false, 0, null, 1.0)
    }

    fun gps(): List<GpsPoint> = listOf(GpsPoint(0.0, 52.37, 4.89, 4.5, 3.0), GpsPoint(1.0, 52.3701, 4.8901, null, null), GpsPoint(2.0, 52.3702, 4.8902, 4.6, 2.5))
}

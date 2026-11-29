package nl.roeicoach.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

// Spiegel van lab/tests/roi.test.ts (afbeelding, uitsnede, volgcamera) plus wideWindow.

private const val W = 1280.0
private const val H = 720.0
private const val FPS = 30.0

class RoiTest {
    private val roi = Roi(0.25, 0.5, 0.2, 0.1)

    @Test fun `hoeken van het kader komen op de hoeken van de uitsnede en de rondreis klopt`() {
        val tl = mapLandmarkFromRoi(Landmark(0.0, 0.0, 0.0, 1.0), roi)
        assertEquals(0.25, tl.x, 1e-12); assertEquals(0.5, tl.y, 1e-12)
        val br = mapLandmarkFromRoi(Landmark(1.0, 1.0, 0.0, 1.0), roi)
        assertEquals(0.45, br.x, 1e-12); assertEquals(0.6, br.y, 1e-12)
        val z = mapLandmarkFromRoi(Landmark(0.5, 0.5, 0.1, 0.7), roi)
        assertEquals(0.02, z.z, 1e-12); assertEquals(0.7, z.v)
        val back = mapLandmarkToRoi(mapLandmarkFromRoi(Landmark(0.3, 0.8, 0.05, 0.9), roi), roi)
        assertEquals(0.3, back.x, 1e-12); assertEquals(0.8, back.y, 1e-12); assertEquals(0.05, back.z, 1e-12)
        val id = mapLandmarkFromRoi(Landmark(0.3, 0.8, 0.05, 0.9), Roi(0.0, 0.0, 1.0, 1.0))
        assertEquals(0.3, id.x, 1e-12)
        assertEquals(33, mapPoseFromRoi(blankPose(), roi).size)
    }

    @Test fun `uitsnedegrootte houdt de verhouding en de lange zijde`() {
        val s = cropSizePx(Roi(0.0, 0.0, 0.2, 0.1), 1920.0, 1080.0, 512.0)
        assertEquals(512, max(s.width, s.height))
        assertEquals((0.2 * 1920) / (0.1 * 1080), s.width.toDouble() / s.height, 0.02)
        val tall = cropSizePx(Roi(0.0, 0.0, 0.05, 0.3), 1920.0, 1080.0, 512.0)
        assertEquals(512, tall.height)
    }

    @Test fun `clampRoi houdt het kader binnen het beeld`() {
        val r = clampRoi(Roi(0.9, -0.1, 0.3, 0.2))
        assertTrue(r.x + r.w <= 1)
        assertEquals(0.0, r.y)
    }

    private fun bodyPose(cx: Double, cy: Double, half: Double): Pose {
        val pose = blankPose(cx, cy, 0.1)
        fun set(i: Int, dx: Double, dy: Double) { pose[i] = Landmark(cx + dx * half, cy + dy * half, 0.0, 0.9) }
        set(LM.leftShoulder, -1.0, -1.0); set(LM.leftElbow, 1.0, -1.0); set(LM.leftWrist, 1.0, 1.0); set(LM.leftHip, -1.0, 1.0); set(LM.leftKnee, 0.0, 0.0)
        return pose
    }

    @Test fun `poseBounds - omlijning van zichtbare punten en null bij te weinig punten`() {
        val b = poseBounds(bodyPose(0.5, 0.5, 0.05), 0.3)!!
        assertEquals(0.45, b.x, 1e-12)
        assertEquals(0.1, b.w, 1e-12)
        assertNull(poseBounds(bodyPose(0.5, 0.5, 0.05), 0.95))
    }

    private class RowerOpts(val cx: Double, val cy: Double, val torso: Double, val phase: Double)

    /** Roeier waarvan romp, armen en benen periodiek bewegen maar de torso-lengte constant is. */
    private fun rower(o: RowerOpts): MutableList<Landmark> {
        val pose = blankPose(0.5, 0.5, 0.1)
        val lean = (sin(2 * PI * o.phase) * 30 * PI) / 180
        val hip = Pt(o.cx - (sin(lean) * o.torso) / 2, o.cy + (cos(lean) * o.torso) / 2)
        val sh = Pt(hip.x + sin(lean) * o.torso, hip.y - cos(lean) * o.torso)
        val ext = cos(2 * PI * o.phase)
        fun put(i: Int, x: Double, y: Double) { pose[i] = Landmark(x / W, y / H, 0.0, 0.95) }
        for (ix in listOf(
            intArrayOf(LM.leftShoulder, LM.leftHip, LM.leftElbow, LM.leftWrist, LM.leftKnee, LM.leftAnkle),
            intArrayOf(LM.rightShoulder, LM.rightHip, LM.rightElbow, LM.rightWrist, LM.rightKnee, LM.rightAnkle),
        )) {
            put(ix[0], sh.x, sh.y)
            put(ix[1], hip.x, hip.y)
            put(ix[2], sh.x + o.torso * (0.5 + 0.4 * ext), sh.y + o.torso * 0.3)
            put(ix[3], sh.x + o.torso * (1.3 + 1.0 * ext), sh.y + o.torso * 0.5)
            put(ix[4], hip.x + o.torso * (0.9 + 0.5 * ext), hip.y - o.torso * 0.2 * ext)
            put(ix[5], hip.x + o.torso * (1.6 + 0.9 * ext), hip.y + o.torso * 0.5)
        }
        return pose
    }

    private fun run(frames: Int, drop: (Int) -> Boolean = { false }, outlier: (Int) -> String? = { null }, torso: (Int) -> Double = { 80.0 }, start: Roi = Roi(0.3, 0.4, 0.2, 0.2)): List<Roi> {
        val t = RoiTracker(start, DEFAULT_ROI_PARAMS, RoiTrackerContext(W, H, FPS))
        val out = ArrayList<Roi>()
        for (i in 0 until frames) {
            val pose = rower(RowerOpts(400.0 + i, 360.0, torso(i), i / (FPS * 2.4)))
            when (outlier(i)) {
                "wrist" -> pose[LM.leftWrist] = Landmark(pose[LM.leftKnee].x, pose[LM.leftKnee].y, 0.0, 0.99)
                "shoulder" -> { pose[LM.leftShoulder] = Landmark(0.9, 0.1, 0.0, 0.99); pose[LM.rightShoulder] = Landmark(0.9, 0.1, 0.0, 0.99) }
            }
            t.update(if (drop(i)) null else pose)
            out.add(t.roi)
        }
        return out
    }

    private fun p2p(xs: List<Double>) = (xs.max() - xs.min()) / (xs.sum() / xs.size)

    @Test fun `kadergrootte is stabiel terwijl armen en benen strekken en vouwen`() {
        val steady = run(30 * 20).drop(30 * 5)
        assertTrue(p2p(steady.map { it.w }) < 0.03)
        assertTrue(p2p(steady.map { it.h }) < 0.03)
        assertEquals(6 * 80.0, steady[0].w * W, 30.0)
        assertEquals(4 * 80.0, steady[0].h * H, 30.0)
    }

    @Test fun `midden volgt de pan zonder achterstand en zonder grote wiebel`() {
        val rois = run(30 * 20)
        var maxErr = 0.0
        for (i in 30 * 6 until rois.size) maxErr = max(maxErr, abs((rois[i].x + rois[i].w / 2) * W - (400 + i)))
        assertTrue(maxErr < 40)
    }

    @Test fun `een uitschieter van de pols beweegt de kadergrootte niet`() {
        val base = run(30 * 12)
        val out = run(30 * 12, outlier = { if (it == 200 || it == 201) "wrist" else null })
        for (i in base.indices) assertEquals(base[i].w, out[i].w, 1e-9)
    }

    @Test fun `een uitschieter in schouder-positie beweegt kadergrootte en midden nauwelijks`() {
        val base = run(30 * 12)
        val out = run(30 * 12, outlier = { if (it == 200) "shoulder" else null })
        assertTrue(p2p(out.drop(30 * 5).map { it.w }) < 0.03)
        for (i in 190 until 230) assertTrue(abs((out[i].x - base[i].x) * W) < 40)
    }

    @Test fun `volgt een stapverandering in afstand zonder overshoot`() {
        val rois = run(30 * 25, torso = { if (it < 30 * 10) 80.0 else 120.0 })
        val w0 = rois[30 * 9].w
        val target = w0 * 1.5
        assertTrue(rois[30 * 10 + 15].w < w0 * 1.1)
        assertTrue(rois[30 * 17].w > w0 + 0.8 * (target - w0))
        for (r in rois) assertTrue(r.w <= target * 1.02)
        assertTrue(p2p(rois.drop(30 * 20).map { it.w }) < 0.03)
    }

    @Test fun `overbrugt gemiste detecties door extrapolatie en groeit begrensd`() {
        val rois = run(30 * 12, drop = { it in 200 until 215 })
        val r = rois[214]
        assertTrue(abs((r.x + r.w / 2) * W - (400 + 214)) < 80)
        assertTrue(r.w > rois[199].w)
        assertEquals(rois[199].w, rois[30 * 10].w, 0.005)
        val long = run(30 * 6, drop = { it >= 90 })
        assertTrue(long.last().w <= rois[199].w * DEFAULT_ROI_PARAMS.maxGrow + 1e-9)
    }

    @Test fun `reset naar het startkader na te veel gemiste frames`() {
        val initial = Roi(0.1, 0.4, 0.2, 0.2)
        val rois = run(30 * 10, drop = { it >= 60 }, start = initial)
        assertEquals(clampRoi(initial, DEFAULT_ROI_PARAMS.minSize), rois[60 + DEFAULT_ROI_PARAMS.resetAfterMisses - 1])
    }

    @Test fun `start met de grootte van het startkader tot er genoeg metingen zijn`() {
        val start = Roi(0.3, 0.4, 0.2, 0.2)
        assertEquals(start.w, run(3, start = start)[0].w, 1e-9)
    }

    @Test fun `wideWindow blijft binnen het beeld en schuift in de richting van de voeten`() {
        val track = Roi(0.4, 0.4, 0.2, 0.2)
        val r = wideWindow(track, 6.0, 1, 1920.0, 1080.0)
        assertTrue(r.x >= 0 && r.y >= 0 && r.x + r.w <= 1 + 1e-12 && r.y + r.h <= 1 + 1e-12)
        val l = wideWindow(track, 6.0, -1, 1920.0, 1080.0)
        assertTrue(r.x > l.x)
        assertTrue(hypot(r.w, r.h) > 0 && min(r.w, r.h) > 0)
    }
}

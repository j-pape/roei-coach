package nl.roeicoach.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class LegDisplayTest {
    private fun model(foot: Pt?, strokes: List<LegStrokeInfo> = emptyList()): LegModel {
        val knee = arrayOfNulls<Pt>(1)
        val f = arrayOfNulls<Pt>(1)
        f[0] = foot
        return LegModel(
            knee = knee, foot = f, anchorInfo = AnchorInfo(null, null, null, "none", null, BoatKind.HipMean), thighT = 0.9, shankT = 0.6, torsoPx = 100.0,
            ref = arrayOfNulls(1), footConfidence = DoubleArray(1), strokes = strokes, footRel = arrayOfNulls(1), clampedFraction = 0.0,
        )
    }
    private val hip = Pt(500.0, 400.0)

    @Test
    fun footTooCloseIsPushedOutAndKneeIsUp() {
        // voet bijna op de heup: wordt op 0,25 x been (37,5 px) gezet, nooit "voet = heup"
        val l = displayLeg(model(Pt(505.0, 402.0)), 0, hip, 1, 0.0)!!
        val v = legViolations(hip, l, 90.0, 60.0, 1)
        assertTrue(v.isEmpty(), v.toString())
        assertEquals(37.5, Math.hypot(l.foot.x - hip.x, l.foot.y - hip.y), 1e-9)
    }

    @Test
    fun footTooFarIsCappedAtLegLengthAndLengthsStayConstant() {
        val l = displayLeg(model(Pt(500.0 + 190.0, 400.0 + 60.0)), 0, hip, 1, 0.0)!!
        assertEquals(150.0, Math.hypot(l.foot.x - hip.x, l.foot.y - hip.y), 1e-9)
        assertTrue(legViolations(hip, l, 90.0, 60.0, 1).isEmpty())
    }

    @Test
    fun footOnWrongSideOfHipIsRejected() {
        assertNull(displayLeg(model(Pt(500.0 - 100.0, 450.0)), 0, hip, 1, 0.0)) // richting +1: voeten naar rechts
        assertNotNull(displayLeg(model(Pt(500.0 - 100.0, 450.0)), 0, hip, -1, 0.0))
    }

    @Test
    fun uncertainStrokeAndMissingModelFallBack() {
        val unsure = LegStrokeInfo(0.0, 5.0, BoatKind.HipMean, true, null, null, LegRefCheck(0.5, 1.0, false))
        assertNull(displayLeg(model(Pt(600.0, 450.0), listOf(unsure)), 0, hip, 1, 2.0))
        assertNotNull(displayLeg(model(Pt(600.0, 450.0), listOf(unsure)), 0, hip, 1, 6.0))
        assertNull(displayLeg(model(null), 0, hip, 1, 0.0))
    }

    @Test
    fun kneeIsAlwaysUpForBothDirections() {
        for (dir in listOf(1, -1)) {
            for (ft in listOf(Pt(500.0 + dir * 120.0, 460.0), Pt(500.0 + dir * 60.0, 480.0), Pt(500.0 + dir * 140.0, 395.0))) {
                val l = displayLeg(model(ft), 0, hip, dir, 0.0)!!
                val v = legViolations(hip, l, 90.0, 60.0, dir)
                assertTrue(v.isEmpty(), "dir $dir foot $ft: $v")
            }
        }
    }
}

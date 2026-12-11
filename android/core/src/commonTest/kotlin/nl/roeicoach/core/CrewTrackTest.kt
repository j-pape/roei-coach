package nl.roeicoach.core

import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.Test

class CrewTrackTest {
    private fun pose(cx: Double, cy: Double, t: Double = 0.06): Pose = List(33) { i ->
        when (i) { 11, 12 -> Landmark(cx, cy - t / 2, 0.0, 1.0); 23, 24 -> Landmark(cx, cy + t / 2, 0.0, 1.0); else -> Landmark(cx, cy, 0.0, 1.0) }
    }

    @Test
    fun seatStaysWithinItsStroke() {
        val r = SeatRange(1000.0)
        assertTrue(r.inRange(1000.0 + 1.6 * 60, 60.0))
        assertFalse(r.inRange(1000.0 + 1.8 * 60, 60.0))
        assertFalse(r.inRange(1000.0 - 3 * 60, 60.0)) // the neighbour (2.5-3 T further) falls outside
        r.add(1010.0); r.add(1012.0)
        assertEquals(1010.0, r.anchor, 1e-9)
    }

    @Test
    fun conflictDropsTheWorstFit() {
        // two trackers on the same person (distance 10 px < 1 T = 60 px): the one further from its prediction is lost
        val lost = resolveSeatConflicts(listOf(Pt(500.0, 300.0), Pt(510.0, 300.0)), listOf(Pt(500.0, 300.0), Pt(700.0, 300.0)), listOf(60.0, 60.0), 1)
        assertEquals(listOf(false, true), lost.toList())
        val lost2 = resolveSeatConflicts(listOf(Pt(500.0, 300.0), Pt(510.0, 300.0)), listOf(Pt(300.0, 300.0), Pt(510.0, 300.0)), listOf(60.0, 60.0), 1)
        assertEquals(listOf(true, false), lost2.toList())
    }

    @Test
    fun separatedTrackersRemain() {
        // direction +1 (feet right, stroke seat right): seat 0 is to the right of seat 1
        val lost = resolveSeatConflicts(listOf(Pt(900.0, 300.0), Pt(720.0, 300.0)), listOf(Pt(900.0, 300.0), Pt(720.0, 300.0)), listOf(60.0, 60.0), 1)
        assertEquals(listOf(false, false), lost.toList())
        // order reversed: lost for the worst fit
        val crossed = resolveSeatConflicts(listOf(Pt(700.0, 300.0), Pt(900.0, 300.0)), listOf(Pt(700.0, 300.0), Pt(720.0, 300.0)), listOf(60.0, 60.0), 1)
        assertEquals(listOf(false, true), crossed.toList())
    }

    @Test
    fun proposalStepsTowardsTheBowAndNeverPicksTheStrokeSeat() {
        val w = 1920.0; val h = 1080.0; val t = 60.0
        val sx = 1260.0 / w; val sy = 0.45
        val dets = listOf(pose(sx, sy), pose((1260.0 - 190.0) / w, sy), pose((1260.0 - 190.0 - 560.0) / w, sy))
        val p = proposeSeats(dets, sx, sy, t, 1, w, h, 3)
        assertEquals(3, p.size)
        assertTrue(p[1].found)
        assertEquals((1260.0 - 190.0) / w, p[1].x, 1e-9)
        assertFalse(p[2].found) // 560 px (9.3 T) lies outside 2-5 T
        assertEquals(p[1].x - 180.0 / w, p[2].x, 1e-9)
        // direction -1: the bow is on the right
        val q = proposeSeats(emptyList(), 0.3, 0.5, t, -1, w, h, 2)
        assertTrue(q[1].x > 0.3)
        assertFalse(q[1].found)
    }
}

package nl.roeicoach.live

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class LiveLogicTest {
    @Test
    fun splitAndKmh() {
        // 4 m/s = 2:05 per 500 m and 14.4 km/h
        val r = GpsReading(4.0, false, true)
        assertEquals(125.0, r.splitSec!!, 1e-9)
        assertEquals("2:05", GpsMath.formatSplit(r.splitSec!!))
        assertEquals(14.4, r.kmh!!, 1e-9)
        assertNull(GpsMath.splitSec(0.2))
        assertEquals("1:59", GpsMath.formatSplit(119.4))
        assertEquals("10:00", GpsMath.formatSplit(600.0))
    }

    @Test
    fun speedSmootherAveragesOverWindowAndFlagsWeak() {
        val s = SpeedSmoother(windowSec = 5.0, poorAccuracyM = 20.0, staleSec = 4.0)
        // 1 Hz, speed fluctuates around 4 m/s
        for (i in 0..9) s.add(GpsFix(i.toDouble(), if (i % 2 == 0) 3.6 else 4.4, 5.0, 52.0, 5.0))
        val r = s.reading(9.5)
        assertEquals(4.0, r.speedMps!!, 0.25)
        assertFalse(r.weak)
        // poor accuracy -> weak
        s.add(GpsFix(10.0, 4.0, 35.0, 52.0, 5.0))
        assertTrue(s.reading(10.2).weak)
        // no new fix any more: outdated -> weak and no speed
        val old = s.reading(20.0)
        assertTrue(old.weak)
        assertNull(old.speedMps)
    }

    @Test
    fun speedFromPositionWhenNoSpeed() {
        val s = SpeedSmoother()
        // 4 m/s eastwards at 52 degrees north: 1 degree of longitude = 111320 * cos(52) m
        val dLon = 4.0 / (111_320.0 * Math.cos(Math.toRadians(52.0)))
        for (i in 0..6) s.add(GpsFix(i.toDouble(), null, 5.0, 52.0, 5.0 + i * dLon))
        assertEquals(4.0, s.reading(6.2).speedMps!!, 0.1)
    }

    @Test
    fun sizeGuardLevelsAndHysteresis() {
        val g = SizeGuard()
        repeat(30) { g.add(80.0) }
        assertEquals(SizeLevel.Ok, g.level)
        repeat(40) { g.add(55.0) }
        assertEquals(SizeLevel.Soft, g.level)
        repeat(40) { g.add(40.0) }
        assertEquals(SizeLevel.Hard, g.level)
        // just above the hard threshold but below threshold x 1.1: stays hard
        repeat(40) { g.add(47.0) }
        assertEquals(SizeLevel.Hard, g.level)
        repeat(40) { g.add(52.0) }
        assertEquals(SizeLevel.Soft, g.level)
        // just above 60 (but below 66): stays soft
        repeat(40) { g.add(62.0) }
        assertEquals(SizeLevel.Soft, g.level)
        repeat(40) { g.add(70.0) }
        assertEquals(SizeLevel.Ok, g.level)
        // an outlier does not change the level (median)
        g.add(10.0)
        assertEquals(SizeLevel.Ok, g.level)
    }

    @Test
    fun autoZoomDeadZoneStepAndInterval() {
        val z = AutoZoom()
        // within 90..120: nothing
        assertNull(z.update(0, 100.0, 1.0, 1.0, 10.0))
        assertNull(z.update(10_000, 119.0, 1.0, 1.0, 10.0))
        // too small: 50 px, target 105 -> factor 2.1, capped at 1.2
        val a = z.update(20_000, 50.0, 2.0, 1.0, 10.0)
        assertNotNull(a)
        assertEquals(2.4, a!!, 1e-9)
        // directly afterwards no new step (no pumping)
        assertNull(z.update(21_000, 50.0, 2.4, 1.0, 10.0))
        // after the interval yes again
        assertNotNull(z.update(25_000, 80.0, 2.4, 1.0, 10.0))
        // too large: zoom out, capped at the minimum zoom
        val z2 = AutoZoom()
        assertEquals(1.0, z2.update(0, 300.0, 1.1, 1.0, 10.0)!!, 1e-9)
        // already at maximum: no step
        assertNull(AutoZoom().update(0, 30.0, 10.0, 1.0, 10.0))
    }

    @Test
    fun governorFallsBackAndRecovers() {
        // target 15 fps, fall back to 10 fps if the processing is too slow (> SLOW_MS), back after 10 s under FAST_MS
        val g = AnalysisGovernor()
        var t = 0.0
        repeat(60) { t += 1 / 15.0; g.add(30.0, t) }
        assertEquals(LiveParams.FPS_FULL, g.fps, 0.0)
        assertEquals(15.0, g.fps, 0.0)
        var switched = false
        repeat(80) { t += 1 / 15.0; switched = g.add(70.0, t) || switched }
        assertTrue(switched)
        assertEquals(10.0, g.fps, 0.0)
        // fast enough, but not yet 10 s: stays 10
        repeat(60) { t += 1 / 10.0; g.add(30.0, t) }
        assertEquals(10.0, g.fps, 0.0)
        repeat(200) { t += 1 / 10.0; g.add(30.0, t) }
        assertEquals(15.0, g.fps, 0.0)
    }

    @Test
    fun ratioOnTheWaterOnlyWithBladeEvents() {
        // the ratio appears in Live only with catch/release on the blade (experimental setting)
        assertFalse(LiveParams.showRatio(nl.roeicoach.core.EventDefinition.HAND_EXTREMA))
        assertTrue(LiveParams.showRatio(nl.roeicoach.core.EventDefinition.BLADE))
    }
}

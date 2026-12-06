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
        // 4 m/s = 2:05 per 500 m en 14,4 km/u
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
        // 1 Hz, snelheid schommelt rond 4 m/s
        for (i in 0..9) s.add(GpsFix(i.toDouble(), if (i % 2 == 0) 3.6 else 4.4, 5.0, 52.0, 5.0))
        val r = s.reading(9.5)
        assertEquals(4.0, r.speedMps!!, 0.25)
        assertFalse(r.weak)
        // slechte nauwkeurigheid -> zwak
        s.add(GpsFix(10.0, 4.0, 35.0, 52.0, 5.0))
        assertTrue(s.reading(10.2).weak)
        // geen nieuwe fix meer: verouderd -> zwak en geen snelheid
        val old = s.reading(20.0)
        assertTrue(old.weak)
        assertNull(old.speedMps)
    }

    @Test
    fun speedFromPositionWhenNoSpeed() {
        val s = SpeedSmoother()
        // 4 m/s oostwaarts op 52 graden noord: 1 graad lengte = 111320 * cos(52) m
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
        // net boven de harde drempel maar onder drempel x 1,1: blijft hard
        repeat(40) { g.add(47.0) }
        assertEquals(SizeLevel.Hard, g.level)
        repeat(40) { g.add(52.0) }
        assertEquals(SizeLevel.Soft, g.level)
        // net boven 60 (maar onder 66): blijft zacht
        repeat(40) { g.add(62.0) }
        assertEquals(SizeLevel.Soft, g.level)
        repeat(40) { g.add(70.0) }
        assertEquals(SizeLevel.Ok, g.level)
        // een uitschieter verandert het niveau niet (mediaan)
        g.add(10.0)
        assertEquals(SizeLevel.Ok, g.level)
    }

    @Test
    fun autoZoomDeadZoneStepAndInterval() {
        val z = AutoZoom()
        // binnen 90..120: niets
        assertNull(z.update(0, 100.0, 1.0, 1.0, 10.0))
        assertNull(z.update(10_000, 119.0, 1.0, 1.0, 10.0))
        // te klein: 50 px, doel 105 -> factor 2,1, begrensd op 1,2
        val a = z.update(20_000, 50.0, 2.0, 1.0, 10.0)
        assertNotNull(a)
        assertEquals(2.4, a!!, 1e-9)
        // direct daarna geen nieuwe stap (geen pompen)
        assertNull(z.update(21_000, 50.0, 2.4, 1.0, 10.0))
        // na het interval wel weer
        assertNotNull(z.update(25_000, 80.0, 2.4, 1.0, 10.0))
        // te groot: uitzoomen, begrensd op de minimale zoom
        val z2 = AutoZoom()
        assertEquals(1.0, z2.update(0, 300.0, 1.1, 1.0, 10.0)!!, 1e-9)
        // al op maximum: geen stap
        assertNull(AutoZoom().update(0, 30.0, 10.0, 1.0, 10.0))
    }

    @Test
    fun governorFallsBackAndRecovers() {
        // streef 15 fps, terugval 10 fps als de verwerking te traag is (> SLOW_MS), terug na 10 s onder FAST_MS
        val g = AnalysisGovernor()
        var t = 0.0
        repeat(60) { t += 1 / 15.0; g.add(30.0, t) }
        assertEquals(LiveParams.FPS_FULL, g.fps, 0.0)
        assertEquals(15.0, g.fps, 0.0)
        var switched = false
        repeat(80) { t += 1 / 15.0; switched = g.add(70.0, t) || switched }
        assertTrue(switched)
        assertEquals(10.0, g.fps, 0.0)
        // snel genoeg, maar nog geen 10 s: blijft 10
        repeat(60) { t += 1 / 10.0; g.add(30.0, t) }
        assertEquals(10.0, g.fps, 0.0)
        repeat(200) { t += 1 / 10.0; g.add(30.0, t) }
        assertEquals(15.0, g.fps, 0.0)
    }

    @Test
    fun ratioOnTheWaterOnlyWithBladeEvents() {
        // de verhouding verschijnt in Live alleen met inpik/uitpik op het blad (experimentele instelling)
        assertFalse(LiveParams.showRatio(nl.roeicoach.core.EventDefinition.HAND_EXTREMA))
        assertTrue(LiveParams.showRatio(nl.roeicoach.core.EventDefinition.BLADE))
    }
}

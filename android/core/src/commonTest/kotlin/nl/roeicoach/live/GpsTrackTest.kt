package nl.roeicoach.live

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The GPS chain of Live (phase 9c-6) without a device: the mapping of a platform location, a fake GPS source and the smoothing and recording of the track. */
class GpsTrackTest {
    /** A GPS source that the test drives by hand, like [LiveGps] of Android or iOS. */
    private class FakeGps(private val onFix: (GpsFix) -> Unit) : LiveGps {
        var running = false
        override fun start() { running = true }
        override fun stop() { running = false }
        fun emit(fix: GpsFix) { if (running) onFix(fix) }
    }

    @Test
    fun locationMapsToAFixInTheClockOfTheRuntime() {
        // measured 0.4 s before it was delivered at t = 100 s
        val f = assertNotNull(GpsFixMapper.fromLocation(100.0, 0.4, 52.1, 4.9, 4.0, 6.0))
        assertEquals(99.6, f.tSec, 1e-9)
        assertEquals(4.0, f.speedMps)
        assertEquals(6.0, f.accuracyM)
        assertEquals(52.1, f.lat)
        assertEquals(4.9, f.lon)
    }

    @Test
    fun invalidValuesBecomeNullOrNoFix() {
        // negative speed: CoreLocation has no speed (yet); the position stays usable and the smoother falls back to the distance
        assertNull(assertNotNull(GpsFixMapper.fromLocation(10.0, 0.0, 52.0, 4.0, -1.0, 5.0)).speedMps)
        assertNull(GpsFixMapper.fromLocation(10.0, 0.0, 52.0, 4.0, Double.NaN, 5.0)!!.speedMps)
        // a standstill (0 m/s) is a valid speed
        assertEquals(0.0, GpsFixMapper.fromLocation(10.0, 0.0, 52.0, 4.0, 0.0, 5.0)!!.speedMps)
        // negative horizontal accuracy: the position itself is invalid
        assertNull(GpsFixMapper.fromLocation(10.0, 0.0, 52.0, 4.0, 4.0, -1.0))
        // a cached position from long ago says nothing about now
        assertNull(GpsFixMapper.fromLocation(100.0, 30.0, 52.0, 4.0, 4.0, 5.0))
        // a timestamp slightly in the future (clock jitter) is the current time
        assertEquals(10.0, GpsFixMapper.fromLocation(10.0, -0.3, 52.0, 4.0, 4.0, 5.0)!!.tSec, 1e-9)
    }

    @Test
    fun fakeSourceGivesSplitAndSidecarPoints() {
        val track = GpsTrack()
        var reading = GpsReading.NONE
        var now = 0.0
        var recStart: Double? = null
        val gps = FakeGps { fix ->
            reading = track.onFix(fix, now)
            recStart?.let { track.record(fix, now - it) }
        }
        gps.emit(GpsFix(0.0, 4.0, 5.0, 52.0, 4.9)) // not started yet: nothing arrives
        assertFalse(reading.hasFix)
        gps.start()
        for (i in 1..8) {
            now = i.toDouble()
            if (i == 4) recStart = now
            gps.emit(GpsFix(now, 4.0, 5.0, 52.0 + i * 3.6e-5, 4.9))
        }
        gps.stop()
        assertTrue(reading.hasFix && !reading.weak)
        assertEquals(4.0, reading.speedMps!!, 1e-9)
        assertEquals(125.0, reading.splitSec!!, 1e-9)
        assertEquals("2:05", GpsMath.formatSplit(reading.splitSec!!))
        assertEquals(14.4, reading.kmh!!, 1e-9)
        // the points of the recording start at the first fix after the start (t = 0 s) and have the sidecar fields
        val pts = track.points()
        assertEquals(5, pts.size)
        assertEquals(0.0, pts[0].t, 1e-9)
        assertEquals(4.0, pts[4].t, 1e-9)
        assertEquals(4.0, pts[2].speedMps)
        assertEquals(5.0, pts[2].accuracyM)
        assertEquals(52.0 + 6 * 3.6e-5, pts[2].lat, 1e-9)
        // without a new fix the value ages: no speed, "weak"
        val aged = track.reading(8.0 + LiveParams.GPS_STALE_SEC + 1.0)
        assertNull(aged.speedMps)
        assertTrue(aged.weak)
        track.clear()
        assertTrue(track.points().isEmpty())
    }

    @Test
    fun aFixWithoutSpeedFollowsFromTheDistance() {
        val track = GpsTrack()
        // 3.6e-5 degrees of latitude is about 4 m, one second apart
        track.onFix(GpsFix(1.0, null, 5.0, 52.0, 4.9), 1.0)
        val r = track.onFix(GpsFix(2.0, null, 5.0, 52.0 + 3.6e-5, 4.9), 2.0)
        assertEquals(4.0, r.speedMps!!, 0.05)
    }
}

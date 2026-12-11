package nl.roeicoach.core.erg

import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.Test

class ErgClockTest {
    @Test
    fun realtimeCameraIsAlreadyPhoneClock() {
        // first frame at elapsedRealtime 5000.25 s; an erg message 2 s later belongs to video time 2
        val m = ErgClock.phoneVideoMap(5_000_250_000_000L, CameraTimestampSource.REALTIME, 9_999_000_000_000L, 1L)
        assertEquals(-5000.25, m.map.videoMinusPhoneSec, 1e-9)
        assertEquals(2.0, m.videoSecOfPhoneNanos(5_002_250_000_000L), 1e-9)
        assertEquals(ErgClock.UNCERTAINTY_REALTIME_MS, m.uncertaintyMs, 0.0)
    }

    @Test
    fun unknownSourceGoesViaTheReferencePair() {
        // nanoTime = elapsedRealtime - 1000 s (the phone slept 1000 s): camera = nanoTime clock
        val refElapsed = 8_000_000_000_000L
        val refNano = 7_000_000_000_000L
        val frame0Camera = 7_100_000_000_000L // 100 s after the reference pair on the nanoTime clock
        val m = ErgClock.phoneVideoMap(frame0Camera, CameraTimestampSource.UNKNOWN, refElapsed, refNano)
        // frame 0 = elapsedRealtime 8100 s
        assertEquals(0.0, m.videoSecOfPhoneNanos(8_100_000_000_000L), 1e-9)
        assertEquals(3.5, m.videoSecOfPhoneNanos(8_103_500_000_000L), 1e-9)
        assertTrue(m.uncertaintyMs > ErgClock.UNCERTAINTY_REALTIME_MS)
        assertTrue(m.note.contains("onbekend"))
    }

    @Test
    fun readSourceName() {
        assertEquals(CameraTimestampSource.REALTIME, ErgClock.sourceOf("REALTIME"))
        assertEquals(CameraTimestampSource.UNKNOWN, ErgClock.sourceOf("UNKNOWN"))
        assertEquals(CameraTimestampSource.UNKNOWN, ErgClock.sourceOf(null))
    }

    @Test
    fun mappingFeedsErgSyncInTheSameTimeBase() {
        // PM5 curve start at phone time p; the video shows the catch at video = p + map; the sync finds offset ~0
        val m = ErgClock.phoneVideoMap(1_000_000_000_000L, CameraTimestampSource.REALTIME, 0, 0)
        val clock = ErgSync.fitClock(List(40) { ClockPair(it * 0.5, 1000.0 + 3.0 + it * 0.5 + 0.03) })!!
        val strokes = List(30) { ErgStroke(0L, strokeCount = it, pmTimeSec = 10.0 + it * 2.2 + 0.8, driveTimeSec = 0.8) }
        val catches = strokes.map { clock.phoneAt(it.curveStartPmSec!!) + m.map.videoMinusPhoneSec }
        val r = ErgSync.syncExact(strokes, clock, m.map, catches)
        assertEquals(30, r.matched)
        assertEquals(0.0, r.autoOffsetMs, 1.0)
    }
}

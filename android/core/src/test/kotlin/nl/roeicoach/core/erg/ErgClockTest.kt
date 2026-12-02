package nl.roeicoach.core.erg

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ErgClockTest {
    @Test
    fun realtimeCameraIsAlTelefoonklok() {
        // eerste beeld op elapsedRealtime 5000,25 s; een erg-bericht 2 s later hoort bij videotijd 2
        val m = ErgClock.phoneVideoMap(5_000_250_000_000L, CameraTimestampSource.REALTIME, 9_999_000_000_000L, 1L)
        assertEquals(-5000.25, m.map.videoMinusPhoneSec, 1e-9)
        assertEquals(2.0, m.videoSecOfPhoneNanos(5_002_250_000_000L), 1e-9)
        assertEquals(ErgClock.UNCERTAINTY_REALTIME_MS, m.uncertaintyMs, 0.0)
    }

    @Test
    fun onbekendeBronGaatViaHetReferentiepaar() {
        // nanoTime = elapsedRealtime - 1000 s (de telefoon sliep 1000 s): camera = nanoTime-klok
        val refElapsed = 8_000_000_000_000L
        val refNano = 7_000_000_000_000L
        val frame0Camera = 7_100_000_000_000L // 100 s na het referentiepaar op de nanoTime-klok
        val m = ErgClock.phoneVideoMap(frame0Camera, CameraTimestampSource.UNKNOWN, refElapsed, refNano)
        // frame 0 = elapsedRealtime 8100 s
        assertEquals(0.0, m.videoSecOfPhoneNanos(8_100_000_000_000L), 1e-9)
        assertEquals(3.5, m.videoSecOfPhoneNanos(8_103_500_000_000L), 1e-9)
        assertTrue(m.uncertaintyMs > ErgClock.UNCERTAINTY_REALTIME_MS)
        assertTrue(m.note.contains("onbekend"))
    }

    @Test
    fun bronnaamLezen() {
        assertEquals(CameraTimestampSource.REALTIME, ErgClock.sourceOf("REALTIME"))
        assertEquals(CameraTimestampSource.UNKNOWN, ErgClock.sourceOf("UNKNOWN"))
        assertEquals(CameraTimestampSource.UNKNOWN, ErgClock.sourceOf(null))
    }

    @Test
    fun mappingVoedtErgSyncInDezelfdeTijdbasis() {
        // PM5-curvebegin op telefoontijd p; de video toont de inpik op video = p + map; de sync vindt offset ~0
        val m = ErgClock.phoneVideoMap(1_000_000_000_000L, CameraTimestampSource.REALTIME, 0, 0)
        val clock = ErgSync.fitClock(List(40) { ClockPair(it * 0.5, 1000.0 + 3.0 + it * 0.5 + 0.03) })!!
        val strokes = List(30) { ErgStroke(0L, strokeCount = it, pmTimeSec = 10.0 + it * 2.2 + 0.8, driveTimeSec = 0.8) }
        val catches = strokes.map { clock.phoneAt(it.curveStartPmSec!!) + m.map.videoMinusPhoneSec }
        val r = ErgSync.syncExact(strokes, clock, m.map, catches)
        assertEquals(30, r.matched)
        assertEquals(0.0, r.autoOffsetMs, 1.0)
    }
}

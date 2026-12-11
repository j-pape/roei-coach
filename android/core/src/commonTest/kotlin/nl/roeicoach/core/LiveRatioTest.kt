package nl.roeicoach.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class LiveRatioTest {
    private fun stroke(i: Int, catch: Double, drive: Double, rec: Double) = Stroke(
        index = i, catchTimeSec = catch, finishTimeSec = catch + drive, nextCatchTimeSec = catch + drive + rec, durationSec = drive + rec,
        driveDurationSec = drive, recoveryDurationSec = rec, spm = 60 / (drive + rec), rollingSpm = 60 / (drive + rec),
    )

    private fun chain(vararg dr: Pair<Double, Double>): List<Stroke> {
        var t = 1.0
        return dr.mapIndexed { i, (d, r) -> stroke(i, t, d, r).also { t += d + r } }
    }

    @Test
    fun sumsOverLastFourStrokes() {
        // 5 strokes: only the last 4 count; sum recovery 8.4 / sum drive 4.0 = 2.1
        val s = chain(1.0 to 1.0, 1.0 to 2.0, 1.0 to 2.2, 1.0 to 2.0, 1.0 to 2.2)
        assertEquals(8.4 / 4.0, LiveRatio.recoveryPerDrive(s)!!, 1e-9)
        assertEquals("1 : 2,1", LiveRatio.format(LiveRatio.recoveryPerDrive(s)))
    }

    @Test
    fun nullUntilFourStrokes() {
        assertNull(LiveRatio.recoveryPerDrive(chain(1.0 to 2.0, 1.0 to 2.0, 1.0 to 2.0)))
        assertNotNull(LiveRatio.recoveryPerDrive(chain(1.0 to 2.0, 1.0 to 2.0, 1.0 to 2.0, 1.0 to 2.0)))
    }

    @Test
    fun nullWhenChainIsBroken() {
        val a = chain(1.0 to 2.0, 1.0 to 2.0, 1.0 to 2.0, 1.0 to 2.0)
        // the third stroke starts 1 s later: a stroke was missing
        val broken = a.mapIndexed { i, s -> if (i >= 2) s.copy(catchTimeSec = s.catchTimeSec + 1.0, finishTimeSec = s.finishTimeSec + 1.0, nextCatchTimeSec = s.nextCatchTimeSec + 1.0) else s }
        assertNull(LiveRatio.recoveryPerDrive(broken))
    }

    @Test
    fun fromDeviceTimes() {
        assertEquals(2.0, LiveRatio.recoveryPerDrive(listOf(9.0, 0.8, 0.8, 0.8, 0.8), listOf(9.0, 1.6, 1.6, 1.6, 1.6))!!, 1e-9)
        assertNull(LiveRatio.recoveryPerDrive(listOf(0.8, 0.8, 0.8), listOf(1.6, 1.6, 1.6)))
        assertNull(LiveRatio.recoveryPerDrive(listOf(0.8, 0.8, 0.0, 0.8), listOf(1.6, 1.6, 1.6, 1.6)))
    }

    @Test
    fun formatting() {
        assertEquals("—", LiveRatio.format(null))
        assertEquals("—", LiveRatio.format(Double.NaN))
        assertEquals("1 : 1,0", LiveRatio.format(1.0))
        assertEquals("1 : 2,5", LiveRatio.format(2.46))
        assertEquals("1 : 0,9", LiveRatio.format(0.91))
    }
}

package nl.roeicoach.erg

import nl.roeicoach.core.erg.ErgStroke
import nl.roeicoach.core.erg.ErgSyncMode
import nl.roeicoach.erg.ErgPlayerMap.Phase
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class ErgPlayerMapTest {
    private fun row(start: Double?, drive: Double? = 0.8, recovery: Double? = 1.5) = ErgStrokeRow(ErgStroke(0L, driveTimeSec = drive, recoveryTimeSec = recovery), start, null)

    // strokes at 10.0 / 12.4 / 14.9 s video time
    private val rows = listOf(row(10.0), row(12.4), row(14.9))

    @Test
    fun nothingBeforeTheFirstStrokeAndAfterTheLastOne() {
        assertNull(ErgPlayerMap.at(rows, ErgSyncMode.EXACT, 9.9, 0.0))
        assertNull(ErgPlayerMap.at(rows, ErgSyncMode.EXACT, 20.0, 0.0)) // well after the last stroke + period (2.3 s)
        assertNull(ErgPlayerMap.at(emptyList(), ErgSyncMode.EXACT, 5.0, 0.0))
    }

    @Test
    fun theFractionRunsThroughTheDriveAndThenItIsTheRecovery() {
        val a = ErgPlayerMap.at(rows, ErgSyncMode.EXACT, 10.4, 0.0)!!
        assertEquals(0, a.row); assertEquals(Phase.DRIVE, a.phase); assertEquals(0.5, a.driveFraction!!, 1e-9)
        assertEquals(0.0, ErgPlayerMap.at(rows, ErgSyncMode.EXACT, 10.0, 0.0)!!.driveFraction!!, 1e-9)
        val rec = ErgPlayerMap.at(rows, ErgSyncMode.EXACT, 11.5, 0.0)!!
        assertEquals(0, rec.row); assertEquals(Phase.RECOVERY, rec.phase); assertNull(rec.driveFraction)
        // the next stroke starts at 12.4
        assertEquals(1, ErgPlayerMap.at(rows, ErgSyncMode.EXACT, 12.45, 0.0)!!.row)
        assertEquals(2, ErgPlayerMap.at(rows, ErgSyncMode.EXACT, 15.0, 0.0)!!.row)
    }

    @Test
    fun theManualSliderShiftsTheErgometerData() {
        // +250 ms: the data arrive 0.25 s later in the video, so at video time 10.4 the stroke is only 0.15 s under way
        val p = ErgPlayerMap.at(rows, ErgSyncMode.EXACT, 10.4, 250.0)!!
        assertEquals(0.15 / 0.8, p.driveFraction!!, 1e-9)
        assertNull(ErgPlayerMap.at(rows, ErgSyncMode.EXACT, 10.2, 250.0)) // still before the start
        // -500 ms: earlier in the video
        val m = ErgPlayerMap.at(rows, ErgSyncMode.EXACT, 9.6, -500.0)!!
        assertEquals(0, m.row); assertEquals(0.1 / 0.8, m.driveFraction!!, 1e-9)
    }

    @Test
    fun ftmsGivesOnlyTheStrokeWithoutFraction() {
        val p = ErgPlayerMap.at(rows, ErgSyncMode.PER_STROKE, 11.0, 0.0)!!
        assertEquals(0, p.row); assertNull(p.phase); assertNull(p.driveFraction)
    }

    @Test
    fun rowsWithoutVideoTimeAreIgnored() {
        val r = listOf(row(null), row(5.0), row(null), row(8.0))
        assertEquals(1, ErgPlayerMap.at(r, ErgSyncMode.EXACT, 6.0, 0.0)!!.row)
        assertEquals(3, ErgPlayerMap.at(r, ErgSyncMode.EXACT, 8.1, 0.0)!!.row)
    }
}

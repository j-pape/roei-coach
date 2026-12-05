package nl.roeicoach.erg

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** De verhouding haal : recover in de Ergometer-stand komt alleen van de drive- en recoverytijden van het apparaat (PM5). */
class ErgRatioTest {
    @Test
    fun ratioFromTheLastFourDeviceStrokes() {
        val live = ErgLive(driveSec = listOf(5.0, 0.8, 0.8, 0.8, 0.8), recoverySec = listOf(9.0, 1.6, 1.7, 1.6, 1.7))
        assertEquals(6.6 / 3.2, live.ratio!!, 1e-9)
        assertEquals("1 : 2,1", nl.roeicoach.core.LiveRatio.format(live.ratio))
    }

    @Test
    fun noRatioWithoutDeviceTimesOrWithTooFewStrokes() {
        assertNull(ErgLive().ratio)
        assertNull(ErgLive(driveSec = listOf(0.8, 0.8, 0.8), recoverySec = listOf(1.6, 1.6, 1.6)).ratio)
    }

    @Test
    fun onlyThePm5ProvidesARatio() {
        val l = ErgLive()
        assertTrue(ergProvidesRatio(ErgChoice.PM5, l))
        assertTrue(ergProvidesRatio(ErgChoice.DEMO_PM5, l))
        assertFalse(ergProvidesRatio(ErgChoice.FTMS, l))
        assertFalse(ergProvidesRatio(ErgChoice.DEMO_WATERROWER, l))
    }
}

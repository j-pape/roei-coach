package nl.roeicoach.core.erg

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ErgTypesTest {
    @Test
    fun mogelijkhedenPerApparaat() {
        val pm = ErgCapabilities.of(ErgDeviceKind.PM5)
        assertTrue(pm.forceCurve && pm.strokeEvents && pm.power && pm.strokeRate && pm.heartRate && pm.splitPace && pm.dragFactor)
        assertEquals(ErgSyncMode.EXACT, pm.syncMode)
        assertEquals(2.0, pm.updateRateHz, 0.0)

        val fx = ErgCapabilities.of(ErgDeviceKind.FTMS_ROWER)
        assertFalse(fx.forceCurve)
        assertFalse(fx.dragFactor)
        assertTrue(fx.strokeEvents && fx.power && fx.strokeRate && fx.splitPace)
        assertEquals(ErgSyncMode.PER_STROKE, fx.syncMode)
        assertEquals(0.85, fx.updateRateHz, 0.0)

        // de demo's gedragen zich als het echte apparaat
        assertEquals(pm, ErgCapabilities.of(ErgDeviceKind.DEMO_PM5))
        assertEquals(fx, ErgCapabilities.of(ErgDeviceKind.DEMO_WATERROWER))
    }

    @Test
    fun ruwPakketVergelijktOpInhoud() {
        val a = RawErgPacket(0x35, byteArrayOf(1, 2, 3), 5L)
        assertEquals(a, RawErgPacket(0x35, byteArrayOf(1, 2, 3), 5L))
        assertFalse(a == RawErgPacket(0x35, byteArrayOf(1, 2, 4), 5L))
        assertEquals(5e-9, a.phoneSec, 1e-18)
    }

    @Test
    fun niksWordtVerzonnen() {
        val s = ErgStroke(phoneNanos = 1L)
        assertNull(s.peakForceN)
        assertNull(s.forceCurve)
        assertNull(s.curveStartPmSec)
        assertTrue(s.anomalies.isEmpty())
        assertNull(ErgStroke(1L, pmTimeSec = 5.0).curveStartPmSec) // zonder drivetijd geen curvebegin
        assertEquals(4.2, ErgStroke(1L, pmTimeSec = 5.0, driveTimeSec = 0.8).curveStartPmSec!!, 1e-12)
        // TIME-curve zonder bekende drivetijd heeft geen x-as
        val c = ForceCurve(listOf(1.0, 2.0, 1.0), ForceAxis.TIME, null, ForceCurveFormat.CLASSIC_003D, ForceUnitDecision(ForceUnit.LBF, true, 0.1))
        assertTrue(c.xs(null).isEmpty())
        assertEquals(listOf(0.0, 0.4, 0.8), c.xs(0.8))
    }
}

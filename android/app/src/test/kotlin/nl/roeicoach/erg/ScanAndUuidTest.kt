package nl.roeicoach.erg

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ScanAndUuidTest {
    @Test
    fun shortIdFromTheUuid() {
        assertEquals(0x35, ErgUuids.shortId(ErgUuids.pm5(0x35)))
        assertEquals(0x80, ErgUuids.shortId(ErgUuids.pm5(0x80)))
        assertEquals(0x2AD1, ErgUuids.shortId(ErgUuids.shortToUuid(0x2AD1)))
        assertEquals(0x2902, ErgUuids.shortId(ErgUuids.CCCD))
        assertEquals("ce060000-43e5-11e4-916c-0800200c9a66", ErgUuids.PM5_BASE.toString())
        assertEquals("00001826-0000-1000-8000-00805f9b34fb", ErgUuids.FTMS_SERVICE.toString())
    }

    @Test
    fun scanListOneLinePerAddressStrongestOnTopAndNameIsKept() {
        val l = ScanList()
        l.update("AA", "PM5 430000001", -80, ErgScanTarget.PM5)
        l.update("BB", null, -60, ErgScanTarget.PM5)
        val s = l.update("AA", null, -50, ErgScanTarget.PM5) // next packet without name
        assertEquals(listOf("AA", "BB"), s.map { it.address })
        assertEquals("PM5 430000001", s[0].name)
        assertEquals(-50, s[0].rssi)
        assertEquals("BB", s[1].name) // without name: the address
        l.clear()
        assertTrue(l.snapshot().isEmpty())
    }
}

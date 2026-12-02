package nl.roeicoach.core.erg

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class FtmsRowerParserTest {
    private fun frame(flags: Int, vararg fields: ByteArray) = bytes(le(flags, 2), *fields)
    private fun rp(b: ByteArray, t: Double) = pkt(Ftms.ROWER_DATA, b, t)

    /** Echt-achtige ComModule-frame: flags 0x0B2C = afstand, pace, vermogen, energie, hartslag, verstreken tijd (+ haaltempo en -teller omdat bit 0 = 0), 20 bytes. */
    private fun comModule(count: Int, spm2: Int = 48, power: Int = 180, pace: Int = 135, hr: Int = 142, elapsed: Int = 301) = frame(
        0x0B2C, le(spm2, 1), le(count, 2), le(1234, 3), le(pace, 2), le(power and 0xFFFF, 2), le(52, 2), le(600, 2), le(10, 1), le(hr, 1), le(elapsed, 2),
    )

    @Test
    fun comModuleFlags0B2C() {
        val b = comModule(57)
        assertEquals(20, b.size)
        assertEquals(0x2C.toByte(), b[0])
        assertEquals(0x0B.toByte(), b[1])
        val f = FtmsRowerParser.parse(b)!!
        assertEquals(0x0B2C, f.flags)
        assertFalse(f.moreData)
        assertFalse(f.truncated)
        assertEquals(24.0, f.strokeRateSpm!!, 1e-9)
        assertEquals(57, f.strokeCount)
        assertEquals(1234, f.totalDistanceM)
        assertEquals(135, f.paceSec500)
        assertEquals(180, f.powerW)
        assertEquals(52, f.energyTotalKcal)
        assertEquals(600, f.energyPerHourKcal)
        assertEquals(10, f.energyPerMinuteKcal)
        assertEquals(142, f.heartRate)
        assertEquals(301, f.elapsedSec)
        assertNull(f.avgStrokeRateSpm)
        assertNull(f.avgPaceSec500)
        assertNull(f.avgPowerW)
        assertNull(f.resistanceLevel)
        assertNull(f.metabolicEquivalent)
        assertNull(f.remainingSec)
    }

    @Test
    fun alleVeldenVolgensDeVolgordeVanDeBits() {
        val b = frame(
            0x1FFE, le(46, 1), le(0x1234, 2), // bit 0 = 0: haaltempo (0,5 spm) en teller
            le(50, 1), // bit 1: gemiddeld haaltempo 25,0
            le(70000, 3), // bit 2: afstand
            le(125, 2), le(130, 2), // bit 3, 4: pace, gemiddelde pace
            le(200, 2), le(190, 2), // bit 5, 6: vermogen, gemiddeld vermogen
            le(7, 1), // bit 7: weerstandsniveau (uint8 volgens GSS)
            le(300, 2), le(900, 2), le(15, 1), // bit 8: energie totaal, per uur, per minuut
            le(150, 1), le(85, 1), // bit 9: hartslag, bit 10: MET 8,5
            le(1800, 2), le(600, 2), // bit 11: verstreken, bit 12: resterend
        )
        val f = FtmsRowerParser.parse(b)!!
        assertFalse(f.truncated)
        assertEquals(23.0, f.strokeRateSpm!!, 1e-9)
        assertEquals(0x1234, f.strokeCount)
        assertEquals(25.0, f.avgStrokeRateSpm!!, 1e-9)
        assertEquals(70000, f.totalDistanceM)
        assertEquals(125, f.paceSec500)
        assertEquals(130, f.avgPaceSec500)
        assertEquals(200, f.powerW)
        assertEquals(190, f.avgPowerW)
        assertEquals(7, f.resistanceLevel)
        assertEquals(300, f.energyTotalKcal)
        assertEquals(900, f.energyPerHourKcal)
        assertEquals(15, f.energyPerMinuteKcal)
        assertEquals(150, f.heartRate)
        assertEquals(8.5, f.metabolicEquivalent!!, 1e-9)
        assertEquals(1800, f.elapsedSec)
        assertEquals(600, f.remainingSec)
    }

    @Test
    fun minimaleFlagsGevenAlleenHaaltempoEnTeller() {
        val f = FtmsRowerParser.parse(frame(0x0000, le(40, 1), le(9, 2)))!!
        assertEquals(20.0, f.strokeRateSpm!!, 1e-9)
        assertEquals(9, f.strokeCount)
        assertNull(f.totalDistanceM)
        assertNull(f.powerW)
        assertNull(f.heartRate)
        assertFalse(f.truncated)
    }

    @Test
    fun moreDataFrameHeeftGeenHaalvelden() {
        // bit 0 = 1: geen haaltempo en teller, wel afstand (bit 2) en vermogen (bit 5)
        val f = FtmsRowerParser.parse(frame(0x0001 or 0x0004 or 0x0020, le(500, 3), le(150, 2)))!!
        assertTrue(f.moreData)
        assertNull(f.strokeRateSpm)
        assertNull(f.strokeCount)
        assertEquals(500, f.totalDistanceM)
        assertEquals(150, f.powerW)
    }

    @Test
    fun negatiefVermogenIsSint16() {
        val f = FtmsRowerParser.parse(frame(0x0020, le(40, 1), le(1, 2), le(-35 and 0xFFFF, 2)))!!
        assertEquals(-35, f.powerW)
        assertEquals(-1, FtmsRowerParser.parse(frame(0x0040, le(40, 1), le(1, 2), le(0xFFFF, 2)))!!.avgPowerW)
    }

    @Test
    fun paceNulEnFfffZijnGeenWaardeHartslagNulOok() {
        val a = FtmsRowerParser.parse(frame(0x0008 or 0x0010 or 0x0200, le(40, 1), le(1, 2), le(0, 2), le(0xFFFF, 2), le(0, 1)))!!
        assertNull(a.paceSec500)
        assertNull(a.avgPaceSec500)
        assertNull(a.heartRate)
        val b = FtmsRowerParser.parse(frame(0x0008 or 0x0200, le(40, 1), le(1, 2), le(0xFFFE, 2), le(255, 1)))!!
        assertEquals(0xFFFE, b.paceSec500)
        assertNull(b.heartRate)
    }

    @Test
    fun energieOnbeschikbaarIsNull() {
        val f = FtmsRowerParser.parse(frame(0x0100, le(40, 1), le(1, 2), le(0xFFFF, 2), le(0xFFFF, 2), le(0xFF, 1)))!!
        assertNull(f.energyTotalKcal)
        assertNull(f.energyPerHourKcal)
        assertNull(f.energyPerMinuteKcal)
    }

    @Test
    fun afgekaptBerichtGeeftDeVeldenDieErWelWaren() {
        val full = comModule(57)
        val f = FtmsRowerParser.parse(full.copyOf(11))!! // vermogen (2 bytes) past er niet meer in
        assertTrue(f.truncated)
        assertEquals(57, f.strokeCount)
        assertEquals(1234, f.totalDistanceM)
        assertEquals(135, f.paceSec500)
        assertNull(f.powerW)
        assertNull(f.heartRate)
        assertNull(f.elapsedSec)
        assertNull(FtmsRowerParser.parse(ByteArray(1)))
    }

    @Test
    fun samenvoegenMoreDataMetVolgendBericht() {
        val m = FtmsMerger()
        val a = FtmsRowerParser.parse(frame(0x0001 or 0x0004, le(500, 3)))!!
        val b = FtmsRowerParser.parse(frame(0x0020, le(40, 1), le(12, 2), le(150, 2)))!!
        assertTrue(m.accept(a, 1_000_000_000L).isEmpty())
        val r = m.accept(b, 1_100_000_000L).single()
        assertEquals(2, r.parts)
        assertFalse(r.incomplete)
        assertEquals(500, r.frame.totalDistanceM)
        assertEquals(150, r.frame.powerW)
        assertEquals(12, r.frame.strokeCount)
        assertEquals(1_000_000_000L, r.firstPhoneNanos)
        assertEquals(1_100_000_000L, r.phoneNanos)
        assertFalse(r.frame.moreData)
    }

    @Test
    fun onvolledigeReeksWordtAlsOnvolledigAfgegevenZonderHaalvelden() {
        val m = FtmsMerger(maxGapNanos = 2_000_000_000L)
        val a = FtmsRowerParser.parse(frame(0x0001 or 0x0004, le(500, 3)))!!
        assertTrue(m.accept(a, 1_000_000_000L).isEmpty())
        val next = FtmsRowerParser.parse(frame(0x0004, le(40, 1), le(12, 2), le(510, 3)))!!
        val out = m.accept(next, 9_000_000_000L) // veel later
        assertEquals(2, out.size)
        assertTrue(out[0].incomplete)
        assertNull(out[0].frame.strokeCount)
        assertEquals(500, out[0].frame.totalDistanceM)
        assertFalse(out[1].incomplete)
        assertEquals(510, out[1].frame.totalDistanceM)
        // flush van een lopende reeks
        assertTrue(m.accept(a, 20_000_000_000L).isEmpty())
        assertTrue(m.flush().single().incomplete)
    }

    private fun strokesOf(ev: List<FtmsEvent>) = ev.filterIsInstance<FtmsEvent.Stroke>().map { it.stroke }

    @Test
    fun halenUitTellerStijgingMetTelefoontijd() {
        val s = FtmsRowerSession()
        assertTrue(strokesOf(s.accept(rp(comModule(10), 1.0))).isEmpty()) // beginstand
        assertTrue(strokesOf(s.accept(rp(comModule(10), 2.0))).isEmpty())
        val st = strokesOf(s.accept(rp(comModule(11, spm2 = 50, power = 210), 3.0))).single()
        assertEquals(3.0, st.phoneSec, 1e-9)
        assertEquals(11, st.strokeCount)
        assertEquals(210, st.powerW)
        assertEquals(25.0, st.spm!!, 1e-9)
        assertEquals(135.0, st.splitSec500!!, 1e-9)
        assertEquals(142, st.heartRate)
        assertNull(st.pmTimeSec) // de tijd op het apparaat is niet bruikbaar
        assertNull(st.forceCurve)
        // teller 65535 -> 0 is +1
        val w = FtmsRowerSession()
        w.accept(rp(comModule(0xFFFF), 1.0))
        assertEquals(1, strokesOf(w.accept(rp(comModule(0), 3.0))).size)
    }

    @Test
    fun sprongEnTerugzettenWordenGemeldZonderTeVerzinnen() {
        val s = FtmsRowerSession()
        s.accept(rp(comModule(10), 1.0))
        val ev = s.accept(rp(comModule(13), 5.0))
        val st = strokesOf(ev).single() // één haal, de tijden van de gemiste zijn onbekend
        assertTrue(ErgAnomaly.COUNT_JUMP in st.anomalies)
        assertTrue(ev.filterIsInstance<FtmsEvent.Anomaly>().single().kind == ErgAnomaly.COUNT_JUMP)
        // nieuwe training: teller begint opnieuw; geen haal bij het terugzetten, wel bij de volgende
        val r = s.accept(rp(comModule(0), 20.0))
        assertTrue(strokesOf(r).isEmpty())
        assertTrue(r.filterIsInstance<FtmsEvent>().any { it is FtmsEvent.Anomaly })
        assertEquals(1, strokesOf(s.accept(rp(comModule(1), 22.0))).size)
    }

    @Test
    fun tijdOpHetApparaatSpringtTerugMaarDeHalenBlijvenKloppen() {
        val s = FtmsRowerSession()
        s.accept(rp(comModule(1, elapsed = 100), 1.0))
        val ev = s.accept(rp(comModule(2, elapsed = 40), 3.0)) // ComModule-sprong terug
        assertEquals(3.0, strokesOf(ev).single().phoneSec, 1e-9)
        assertEquals(40, (ev.first() as FtmsEvent.Sample).sample.elapsedSec)
    }

    @Test
    fun hetMoreDataPaarGeeftEenSampleEnEenHaal() {
        val s = FtmsRowerSession()
        s.accept(rp(frame(0x0000, le(40, 1), le(5, 2)), 1.0))
        val e1 = s.accept(rp(frame(0x0001 or 0x0004, le(800, 3)), 2.0))
        assertTrue(e1.isEmpty())
        val e2 = s.accept(rp(frame(0x0020, le(44, 1), le(6, 2), le(190, 2)), 2.05))
        val sample = e2.filterIsInstance<FtmsEvent.Sample>().single().sample
        assertEquals(800.0, sample.distanceM!!, 1e-9)
        assertEquals(190, sample.powerW)
        assertEquals(2.05, strokesOf(e2).single().phoneSec, 1e-9)
    }

    @Test
    fun anderKarakteristiekOfTeKortIsUndecoded() {
        val s = FtmsRowerSession()
        assertTrue(s.accept(pkt(0x2ACD, ByteArray(10), 1.0)).single() is FtmsEvent.Undecoded)
        assertTrue(s.accept(rp(ByteArray(1), 1.0)).single() is FtmsEvent.Undecoded)
    }
}

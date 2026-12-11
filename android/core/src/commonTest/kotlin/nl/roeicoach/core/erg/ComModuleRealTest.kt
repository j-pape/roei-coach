package nl.roeicoach.core.erg

import nl.roeicoach.core.GoldenFiles
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.Test

/**
 * Real recording of a WaterRower with ComModule ("S4 Comms 41", FTMS Rower Data 0x2AD1, December 2026, one device): 56 packets in approx. 64 s, the counter from 0 to 18.
 * The packets are stored as hex in `resources/erg/comModule-s4-20261202.json`, phone time in ns relative to the first packet (no epoch).
 */
class ComModuleRealTest {
    private class Pkt(val t: Long, val bytes: ByteArray)

    private val packets: List<Pkt> = run {
        val text = GoldenFiles.text("erg/comModule-s4-20261202.json")
        Json.parseToJsonElement(text).jsonObject["packets"]!!.jsonArray.map {
            val o = it.jsonObject
            val hex = o["d"]!!.jsonPrimitive.content
            Pkt(o["t"]!!.jsonPrimitive.content.toLong(), ByteArray(hex.length / 2) { i -> hex.substring(2 * i, 2 * i + 2).toInt(16).toByte() })
        }
    }

    private fun run(): List<FtmsEvent> {
        val s = FtmsRowerSession()
        return packets.flatMap { s.accept(RawErgPacket(Ftms.ROWER_DATA, it.bytes, it.t)) } + s.flush()
    }

    @Test
    fun flagsAreAlways0B2CWithTwentyBytesAndNeverMoreData() {
        assertEquals(56, packets.size)
        for (p in packets) {
            assertEquals(20, p.bytes.size)
            val f = FtmsRowerParser.parse(p.bytes)!!
            assertEquals(0x0B2C, f.flags)
            assertFalse(f.moreData)
            assertFalse(f.truncated)
        }
    }

    @Test
    fun counterRunsFrom0To18WithoutAnomalies() {
        val ev = run()
        val samples = ev.filterIsInstance<FtmsEvent.Sample>().map { it.sample }
        val strokes = ev.filterIsInstance<FtmsEvent.Stroke>().map { it.stroke }
        assertEquals(56, samples.size)
        assertEquals(0, samples.first().strokeCount)
        assertEquals(18, samples.last().strokeCount)
        // the counter never goes backward and never jumps
        assertTrue(samples.zipWithNext().all { (a, b) -> b.strokeCount!! - a.strokeCount!! in 0..1 })
        assertEquals((1..18).toList(), strokes.map { it.strokeCount })
        assertTrue(ev.none { it is FtmsEvent.Anomaly }, "anomalies: " + ev.filterIsInstance<FtmsEvent.Anomaly>().map { it.kind })
        assertTrue(strokes.all { it.anomalies.isEmpty() })
        // strokes are approx. 2-3 s apart (median approx. 2.5 s)
        val gaps = strokes.zipWithNext { a, b -> b.phoneSec - a.phoneSec }.sorted()
        assertTrue(gaps[gaps.size / 2] in 2.0..3.2, "median stroke interval ${gaps[gaps.size / 2]}")
    }

    @Test
    fun updateRateIsAbout085Hz() {
        val dt = packets.zipWithNext { a, b -> (b.t - a.t) / 1e9 }
        assertTrue(dt.min() in 0.9..1.1 && dt.max() in 1.8..2.2, "min ${dt.min()} max ${dt.max()}")
        val hz = 1.0 / dt.average()
        assertEquals(0.86, hz, 0.04)
        assertEquals(0.85, ErgCapabilities.of(ErgDeviceKind.FTMS_ROWER).updateRateHz, 0.03)
    }

    @Test
    fun standstillGivesNoValuesAndFieldsAreHeld() {
        val frames = packets.map { FtmsRowerParser.parse(it.bytes)!! }
        // first message (standstill): pace 0xFFFF = no value, stroke rate 0, power 0, heart rate 0 = none
        val idle = frames.first()
        assertNull(idle.paceSec500)
        assertEquals(0.0, idle.strokeRateSpm!!, 0.0)
        assertEquals(0, idle.powerW)
        assertNull(idle.heartRate)
        // heart rate stays "none" in the whole file (no band)
        assertTrue(frames.all { it.heartRate == null })
        // last message: 24 spm, counter 18, 233 m, pace 127 s, 56 s elapsed
        val last = frames.last()
        assertEquals(24.0, last.strokeRateSpm!!, 0.0)
        assertEquals(18, last.strokeCount)
        assertEquals(233, last.totalDistanceM)
        assertEquals(127, last.paceSec500)
        assertEquals(56, last.elapsedSec)
        // energy per hour (approx. 2900 "kcal/h") is unusable on this device: the parser returns the raw value, the app does not show or use it
        assertEquals(2934, last.energyPerHourKcal)
        // the HR capability stays off as long as no valid value arrived (the processing in the app follows the samples)
        val samples = run().filterIsInstance<FtmsEvent.Sample>().map { it.sample }
        assertTrue(samples.all { it.heartRate == null })
    }

    @Test
    fun perStrokeSyncWithSyntheticCatchesOnTheRealCounterTimestamps() {
        val strokes = run().filterIsInstance<FtmsEvent.Stroke>().map { it.stroke }
        // the real stroke began 0.3-1.1 s before the message in which the counter went up (deterministically varying); the video starts two strokes earlier than the erg log
        val lag = strokes.indices.map { 0.3 + 0.8 * ((it * 0.618) % 1.0) }
        val real = strokes.indices.map { strokes[it].phoneSec - lag[it] }
        val first = real.first()
        val catches = listOf(first - 5.1, first - 2.6) + real
        val cfg = PerStrokeSyncConfig.forRateHz(ErgCapabilities.of(ErgDeviceKind.FTMS_ROWER).updateRateHz)
        val r = ErgSync.syncPerStroke(strokes, PhoneVideoMap(0.0), catches, cfg = cfg)
        assertEquals(2, r.shift)
        assertEquals(18, r.matched)
        for (p in r.pairs) assertEquals(p.ergIndex + 2, p.videoIndex)
        assertTrue(r.quality == SyncQuality.GOOD || r.quality == SyncQuality.FAIR, r.quality.toString())
        // the stated precision is approx. one update interval (~1.2 s)
        assertTrue(r.precisionSec in 1.0..1.8, "precision ${r.precisionSec}")
        // each stroke lands within the update precision of the real catch
        for (p in r.pairs) assertTrue(kotlin.math.abs(r.videoTimeOfPhone(strokes[p.ergIndex].phoneSec) - catches[p.videoIndex]) < 1.4)
    }
}

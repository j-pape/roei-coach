package nl.roeicoach.core.erg

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Echte opname van een WaterRower met ComModule ("S4 Comms 41", FTMS Rower Data 0x2AD1, december 2026, één toestel): 56 pakketten in ca. 64 s, de teller van 0 naar 18.
 * De pakketten staan als hex in `resources/erg/comModule-s4-20261202.json`, telefoontijd in ns relatief aan het eerste pakket (geen epoch).
 */
class ComModuleRealTest {
    private class Pkt(val t: Long, val bytes: ByteArray)

    private val packets: List<Pkt> = run {
        val text = ComModuleRealTest::class.java.getResourceAsStream("/erg/comModule-s4-20261202.json")!!.bufferedReader().readText()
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
    fun deFlagsZijnAltijd0B2CMetTwintigBytesEnNooitMoreData() {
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
    fun deTellerLoopVan0Naar18ZonderAfwijkingen() {
        val ev = run()
        val samples = ev.filterIsInstance<FtmsEvent.Sample>().map { it.sample }
        val strokes = ev.filterIsInstance<FtmsEvent.Stroke>().map { it.stroke }
        assertEquals(56, samples.size)
        assertEquals(0, samples.first().strokeCount)
        assertEquals(18, samples.last().strokeCount)
        // de teller gaat nooit achteruit en springt nooit
        assertTrue(samples.zipWithNext().all { (a, b) -> b.strokeCount!! - a.strokeCount!! in 0..1 })
        assertEquals((1..18).toList(), strokes.map { it.strokeCount })
        assertTrue(ev.none { it is FtmsEvent.Anomaly }, "afwijkingen: " + ev.filterIsInstance<FtmsEvent.Anomaly>().map { it.kind })
        assertTrue(strokes.all { it.anomalies.isEmpty() })
        // halen liggen ca. 2-3 s uit elkaar (mediaan ca. 2,5 s)
        val gaps = strokes.zipWithNext { a, b -> b.phoneSec - a.phoneSec }.sorted()
        assertTrue(gaps[gaps.size / 2] in 2.0..3.2, "mediane haalafstand ${gaps[gaps.size / 2]}")
    }

    @Test
    fun deMeldfrequentieIsCa085Hz() {
        val dt = packets.zipWithNext { a, b -> (b.t - a.t) / 1e9 }
        assertTrue(dt.min() in 0.9..1.1 && dt.max() in 1.8..2.2, "min ${dt.min()} max ${dt.max()}")
        val hz = 1.0 / dt.average()
        assertEquals(0.86, hz, 0.04)
        assertEquals(0.85, ErgCapabilities.of(ErgDeviceKind.FTMS_ROWER).updateRateHz, 0.03)
    }

    @Test
    fun stilstaanGeeftGeenWaardenEnDeVeldenKomenVastgehoudenBinnen() {
        val frames = packets.map { FtmsRowerParser.parse(it.bytes)!! }
        // eerste bericht (stilstaand): pace 0xFFFF = geen waarde, haaltempo 0, vermogen 0, hartslag 0 = geen
        val idle = frames.first()
        assertNull(idle.paceSec500)
        assertEquals(0.0, idle.strokeRateSpm!!, 0.0)
        assertEquals(0, idle.powerW)
        assertNull(idle.heartRate)
        // hartslag blijft in het hele bestand "geen" (geen band)
        assertTrue(frames.all { it.heartRate == null })
        // laatste bericht: 24 spm, teller 18, 233 m, pace 127 s, 56 s verstreken
        val last = frames.last()
        assertEquals(24.0, last.strokeRateSpm!!, 0.0)
        assertEquals(18, last.strokeCount)
        assertEquals(233, last.totalDistanceM)
        assertEquals(127, last.paceSec500)
        assertEquals(56, last.elapsedSec)
        // energie per uur (ca. 2900 "kcal/u") is op dit toestel onbruikbaar: de parser geeft de ruwe waarde, de app toont of gebruikt hem niet
        assertEquals(2934, last.energyPerHourKcal)
        // de HR-mogelijkheid blijft uit zolang er geen geldige waarde kwam (de verwerking in de app volgt de samples)
        val samples = run().filterIsInstance<FtmsEvent.Sample>().map { it.sample }
        assertTrue(samples.all { it.heartRate == null })
    }

    @Test
    fun perHaalSyncMetSynthetischeInpikkenOpDeEchteTellertijdstempels() {
        val strokes = run().filterIsInstance<FtmsEvent.Stroke>().map { it.stroke }
        // de echte haal begon 0,3-1,1 s vóór het bericht waarin de teller omhoog ging (deterministisch wisselend); de video start twee halen eerder dan het erg-log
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
        // de gestelde precisie is ca. een meldinterval (~1,2 s)
        assertTrue(r.precisionSec in 1.0..1.8, "precisie ${r.precisionSec}")
        // elke haal landt binnen de meldprecisie bij de echte inpik
        for (p in r.pairs) assertTrue(kotlin.math.abs(r.videoTimeOfPhone(strokes[p.ergIndex].phoneSec) - catches[p.videoIndex]) < 1.4)
    }
}

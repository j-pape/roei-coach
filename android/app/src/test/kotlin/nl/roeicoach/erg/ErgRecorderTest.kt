package nl.roeicoach.erg

import nl.roeicoach.core.erg.ErgCapabilities
import nl.roeicoach.core.erg.ErgDeviceKind
import nl.roeicoach.core.erg.RawErgPacket
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class ErgRecorderTest {
    @TempDir lateinit var dir: File

    private val header = ErgLogHeader("PM5 430000000", "PM5", "8200-000468-459.037", ErgCapabilities.of(ErgDeviceKind.PM5), 123_456_789L, 1_780_000_000_000L, "0.6.2")

    private fun pkt(i: Int) = RawErgPacket(listOf(0x80, 0x3D, 0x14, 0x2AD1)[i % 4], ByteArray(i % 20 + 1) { (i * 7 + it).toByte() }, 1_000_000L * i)

    @Test
    fun schrijvenEnTerugleesGeeftAllesTerug() {
        val f = File(dir, "log.jsonl.gz")
        ErgRecorder(f, header).use { r ->
            r.info(1, "firmware", "8200-000468-459.037")
            for (i in 0 until 1000) r.write(pkt(i))
            r.note(5, "gat \"vanaf\" 1\nnieuwe regel \\ en é")
            assertEquals(1000, r.packetCount)
        }
        val log = ErgLog.read(f)
        assertTrue(log.complete)
        assertFalse(log.truncated)
        assertEquals(1000, log.packets.size)
        for (i in 0 until 1000) {
            assertEquals(pkt(i).characteristic, log.packets[i].characteristic)
            assertEquals(pkt(i).phoneNanos, log.packets[i].phoneNanos)
            assertArrayEquals(pkt(i).bytes, log.packets[i].bytes)
        }
        assertEquals("gat \"vanaf\" 1\nnieuwe regel \\ en é", log.notes.single().second)
        assertEquals(Triple(1L, "firmware", "8200-000468-459.037"), log.infos.single())
        // kopregel: apparaat, firmware, mogelijkheden en begintijden
        assertEquals("header", log.header["type"])
        assertEquals("PM5 430000000", log.header["device"])
        assertEquals("8200-000468-459.037", log.header["firmware"])
        assertEquals("123456789", log.header["startPhoneNanos"])
        assertEquals("1780000000000", log.header["startEpochMillis"])
        assertEquals("true", log.header["capabilities.forceCurve"])
        assertEquals("EXACT", log.header["capabilities.syncMode"])
        assertEquals("2.0", log.header["capabilities.updateRateHz"])
    }

    @Test
    fun nietAfgeslotenLogIsLeesbaarEnMarkeertHetAfgebrokenEinde() {
        val f = File(dir, "crash.jsonl.gz")
        val r = ErgRecorder(f, header)
        for (i in 0 until 300) r.write(pkt(i))
        // GEEN close: het proces "crasht"; elke regel is al sync-geflusht, dus alles is te lezen
        val log = ErgLog.read(f)
        assertEquals(300, log.packets.size)
        assertFalse(log.complete)
        assertTrue(log.truncated)
        assertEquals("PM5 430000000", log.header["device"])
        r.close()
    }

    @Test
    fun afgekaptBestandGeeftDeHeleBerichtenTotHetAfbreken() {
        val f = File(dir, "cut.jsonl.gz")
        ErgRecorder(f, header).use { r -> for (i in 0 until 500) r.write(pkt(i)) }
        val bytes = f.readBytes()
        for (cut in listOf(7, 40, 500, bytes.size / 2)) {
            val g = File(dir, "cut-$cut.jsonl.gz")
            g.writeBytes(bytes.copyOf(bytes.size - cut))
            val log = ErgLog.read(g)
            assertTrue(log.truncated)
            if (cut >= 40) assertFalse(log.complete) // alleen de gzip-staart (8 bytes) kwijt: de data zijn dan nog compleet
            assertTrue(log.packets.size in 1..500, "cut $cut -> ${log.packets.size}")
            // wat er is, is exact de voorloper van het origineel
            for (i in log.packets.indices) assertArrayEquals(pkt(i).bytes, log.packets[i].bytes)
        }
    }

    @Test
    fun naSluitenGebeurtErNietsMeerEnDubbelSluitenKan() {
        val f = File(dir, "x.jsonl.gz")
        val r = ErgRecorder(f, header)
        r.write(pkt(1))
        r.close(); r.close()
        r.write(pkt(2))
        val log = ErgLog.read(f)
        assertEquals(1, log.packets.size)
        assertTrue(log.complete)
    }

    @Test
    fun pakketVanNulBytesEnOnbekendeRegelsWordenVerwerkt() {
        val f = File(dir, "empty.jsonl.gz")
        ErgRecorder(f, header).use { it.write(RawErgPacket(0x35, ByteArray(0), 9L)) }
        assertEquals(0, ErgLog.read(f).packets.single().bytes.size)
        assertEquals(null, ErgLog.parseFlat("{\"type\":\"packet\",\"t\":12,\"c\":5,\"d\":\"ab"))
    }

    @Test
    fun logIsAaneengeslotenGzipLedenEnEenKopieVoorHetDelenIsAltijdGeldig() {
        val f = File(dir, "live.jsonl.gz")
        val r = ErgRecorder(f, header)
        for (i in 0 until 130) r.write(pkt(i)) // meer dan twee leden van 50 regels
        // delen terwijl de opname loopt: een kopie met het lopende lid afgesloten, door een strikte gzip-lezer zonder fout te lezen
        val copy = File(dir, "share/copy.jsonl.gz")
        assertTrue(r.snapshotTo(copy))
        val raw = java.util.zip.GZIPInputStream(copy.inputStream().buffered()).readBytes() // gooit bij een onaf bestand
        assertTrue(String(raw).lines().count { it.contains("\"type\":\"packet\"") } == 130)
        assertEquals(130, ErgLog.read(copy).packets.size)
        assertFalse(ErgLog.read(copy).truncated)
        // de opname schrijft door (nieuw lid), het eigen bestand blijft leesbaar en groeit; de kopie is ongewijzigd
        for (i in 130 until 200) r.write(pkt(i))
        r.close()
        assertEquals(200, ErgLog.read(f).packets.size)
        assertTrue(ErgLog.read(f).complete)
        assertEquals(130, ErgLog.read(copy).packets.size)
        // gewoon gzip -t: alle leden van het afgesloten bestand lezen zonder fout
        java.util.zip.GZIPInputStream(f.inputStream().buffered()).readBytes()
    }
}

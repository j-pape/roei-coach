package nl.roeicoach.erg

import nl.roeicoach.core.erg.ErgCapabilities
import nl.roeicoach.core.erg.ErgDeviceKind
import nl.roeicoach.core.erg.RawErgPacket
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.util.zip.GZIPInputStream

/**
 * The iOS log writer (`OkioErgRecorder`, :storage) writes the same log as the Android `ErgRecorder` (`java.util.zip`): the same text lines, the same number of gzip members at the same places.
 * (The gzip header bytes of the two libraries differ in unimportant fields, so the comparison is on the decompressed text and on the member boundaries.)
 */
class ErgLogParityTest {
    @TempDir lateinit var dir: File

    private val header = ErgLogHeader("PM5 430000000", "PM5", "8200-000468-459.037", ErgCapabilities.of(ErgDeviceKind.PM5), 123_456_789L, 1_780_000_000_000L, "0.6.2")
    private fun pkt(i: Int) = RawErgPacket(listOf(0x80, 0x3D, 0x14, 0x2AD1)[i % 4], ByteArray(i % 20 + 1) { (i * 7 + it).toByte() }, 1_000_000L * i)

    private fun members(f: File): Int {
        val b = f.readBytes()
        var n = 0
        for (i in 0 until b.size - 2) if (b[i] == 0x1f.toByte() && b[i + 1] == 0x8b.toByte() && b[i + 2] == 8.toByte()) n++
        return n
    }

    private fun text(f: File) = GZIPInputStream(f.inputStream()).use { it.readBytes().decodeToString() }

    private fun drive(sink: ErgLogSink, clock: () -> Long, advance: (Long) -> Unit) {
        sink.info(1, "firmware", "8200-000468-459.037")
        for (i in 0 until 400) {
            advance(if (i % 97 == 0) 1600 else 13) // now and then a pause longer than the member time
            sink.write(pkt(i))
            if (i % 50 == 7) sink.note(i.toLong(), "gat \"vanaf\" $i\nregel \\ é \u0001")
        }
        assertTrue(clock() > 0)
        sink.close()
    }

    @Test
    fun theTwoWritersProduceTheSameLinesAndTheSameMembers() {
        var tA = 1000L; var tB = 1000L
        val a = File(dir, "android.jsonl.gz"); val b = File(dir, "ios.jsonl.gz")
        drive(ErgRecorder(a, header) { tA }, { tA }) { tA += it }
        drive(OkioErgRecorder(FileSystem.SYSTEM, b.toOkioPath(), header) { tB }, { tB }) { tB += it }
        assertEquals(text(a), text(b))
        assertEquals(members(a), members(b))
        assertTrue(members(a) > 8)
        // and both read back through the same reader
        val ra = ErgLog.read(a); val rb = ErgLog.read(b)
        assertEquals(400, ra.packets.size); assertEquals(400, rb.packets.size)
        assertTrue(ra.complete && rb.complete)
        assertEquals(ra.notes, rb.notes)
        assertEquals(ra.header, rb.header)
    }

    @Test
    fun aSnapshotOfTheTwoWritersIsTheSame() {
        var tA = 1000L; var tB = 1000L
        val ra = ErgRecorder(File(dir, "a.gz"), header) { tA }
        val rb = OkioErgRecorder(FileSystem.SYSTEM, File(dir, "b.gz").toOkioPath(), header) { tB }
        for (i in 0 until 120) { tA += 20; tB += 20; ra.write(pkt(i)); rb.write(pkt(i)) }
        assertTrue(ra.snapshotTo(File(dir, "sa.gz"))); assertTrue(rb.snapshotTo(File(dir, "sb.gz").path))
        assertEquals(text(File(dir, "sa.gz")), text(File(dir, "sb.gz")))
        ra.close(); rb.close()
    }
}

package nl.roeicoach.erg

import nl.roeicoach.core.erg.ErgCapabilities
import nl.roeicoach.core.erg.ErgDeviceKind
import nl.roeicoach.core.erg.RawErgPacket
import nl.roeicoach.data.freshTempDir
import okio.FileSystem
import okio.Path.Companion.toPath
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The iOS erg log writer (Okio) on a fake file system: the same format and crash safety as the Android `ErgRecorder`. Runs on jvm, linuxX64 and the iOS simulator. */
class OkioErgRecorderTest {
    private val header = ErgLogHeader("PM5 430000000", "PM5", "8200-000468-459.037", ErgCapabilities.of(ErgDeviceKind.PM5), 123_456_789L, 1_780_000_000_000L, "0.6.2")
    private fun pkt(i: Int) = RawErgPacket(listOf(0x80, 0x3D, 0x14, 0x2AD1)[i % 4], ByteArray(i % 20 + 1) { (i * 7 + it).toByte() }, 1_000_000L * i)
    private var clock = 0L
    private val root = freshTempDir("erg-recorder-fake")
    @kotlin.test.AfterTest fun cleanUp() { FileSystem.SYSTEM.deleteRecursively(root) }
    private fun recorder(fs: FileSystem, name: String = "$root/erg/log.jsonl.gz") = OkioErgRecorder(fs, name.toPath(), header) { clock }
    private val logPath = "$root/erg/log.jsonl.gz".toPath()

    @Test fun writingAndReadingBackGivesEverythingBack() {
        val fs = FileSystem.SYSTEM
        val r = recorder(fs)
        r.info(1, "firmware", "8200-000468-459.037")
        for (i in 0 until 1000) { clock += 7; r.write(pkt(i)) }
        r.note(5, "gat \"vanaf\" 1\nnieuwe regel \\ en é \u0001")
        assertEquals(1000, r.packetCount)
        r.close()
        val log = ErgLog.read(fs, logPath)
        assertTrue(log.complete)
        assertFalse(log.truncated)
        assertEquals(1000, log.packets.size)
        for (i in 0 until 1000) {
            assertEquals(pkt(i).characteristic, log.packets[i].characteristic)
            assertEquals(pkt(i).phoneNanos, log.packets[i].phoneNanos)
            assertContentEquals(pkt(i).bytes, log.packets[i].bytes)
        }
        assertEquals("gat \"vanaf\" 1\nnieuwe regel \\ en é \u0001", log.notes.single().second)
        assertEquals(Triple(1L, "firmware", "8200-000468-459.037"), log.infos.single())
        assertEquals("PM5 430000000", log.header["device"])
        assertEquals("123456789", log.header["startPhoneNanos"])
        assertEquals("true", log.header["capabilities.forceCurve"])
        assertEquals("EXACT", log.header["capabilities.syncMode"])
    }

    @Test fun anUnclosedLogIsReadableUpToTheLastMessage() {
        val fs = FileSystem.SYSTEM
        val r = recorder(fs)
        for (i in 0 until 300) { clock += 3; r.write(pkt(i)) }
        // NO close: the process "crashes"; every line is already sync-flushed to the file
        val log = ErgLog.read(fs, logPath)
        assertEquals(300, log.packets.size)
        assertFalse(log.complete)
        assertTrue(log.truncated)
        assertEquals("PM5 430000000", log.header["device"])
        r.close()
    }

    @Test fun theFileIsSeveralGzipMembersAndStillReadsAsOne() {
        val fs = FileSystem.SYSTEM
        val r = recorder(fs)
        for (i in 0 until 500) r.write(pkt(i)) // a member is closed every 50 lines
        r.close()
        val bytes = fs.read(logPath) { readByteArray() }
        var magics = 0
        for (i in 0 until bytes.size - 2) if (bytes[i] == 0x1f.toByte() && bytes[i + 1] == 0x8b.toByte() && bytes[i + 2] == 8.toByte()) magics++
        assertTrue(magics >= 10, "members: $magics")
        assertEquals(500, ErgLog.read(fs, logPath).packets.size)
    }

    @Test fun aMemberIsAlsoClosedByTime() {
        val fs = FileSystem.SYSTEM
        val r = recorder(fs)
        r.write(pkt(0))
        clock += OkioErgRecorder.MEMBER_MS + 1
        r.write(pkt(1)) // the member with the header and packet 0 is older than 1.5 s: closed after this line
        clock += 10
        r.write(pkt(2))
        val log = ErgLog.read(fs, logPath) // not closed: the last member is unfinished, everything is there
        assertEquals(3, log.packets.size)
        r.close()
        assertEquals(3, ErgLog.read(fs, logPath).packets.size)
    }

    @Test fun aSnapshotIsAValidCompleteCopyWhileTheRecordingKeepsWriting() {
        val fs = FileSystem.SYSTEM
        val r = recorder(fs)
        for (i in 0 until 120) r.write(pkt(i))
        assertTrue(r.snapshotTo("$root/erg/share/ruwe-data.jsonl.gz"))
        val snap = ErgLog.read(fs, "$root/erg/share/ruwe-data.jsonl.gz".toPath())
        assertEquals(120, snap.packets.size)
        assertFalse(snap.truncated, "the running member is closed with a trailer")
        for (i in 120 until 200) r.write(pkt(i))
        r.close()
        assertEquals(200, ErgLog.read(fs, logPath).packets.size)
        assertEquals(120, ErgLog.read(fs, "$root/erg/share/ruwe-data.jsonl.gz".toPath()).packets.size)
    }

    @Test fun renamingWhileOpenKeepsWritingToTheSameFile() {
        val fs = FileSystem.SYSTEM
        val r = recorder(fs, "$root/sidecars/pending-erg-1.erg-raw.jsonl.gz")
        for (i in 0 until 10) r.write(pkt(i))
        assertTrue(r.renameTo("$root/sidecars/Roei-coach-1.erg-raw.jsonl.gz"))
        assertEquals("$root/sidecars/Roei-coach-1.erg-raw.jsonl.gz", r.path)
        for (i in 10 until 20) r.write(pkt(i))
        r.close()
        assertFalse(fs.exists("$root/sidecars/pending-erg-1.erg-raw.jsonl.gz".toPath()))
        assertEquals(20, ErgLog.read(fs, "$root/sidecars/Roei-coach-1.erg-raw.jsonl.gz".toPath()).packets.size)
    }

    @Test fun closingTwiceAndWritingAfterCloseAreHarmless() {
        val fs = FileSystem.SYSTEM
        val r = recorder(fs)
        r.write(pkt(0))
        r.close(); r.close()
        r.write(pkt(1)); r.note(1, "x")
        assertFalse(r.renameTo("$root/erg/other.gz"))
        assertEquals(1, ErgLog.read(fs, logPath).packets.size)
    }

    @Test fun theLinesAreExactlyTheAndroidLines() {
        val caps = ErgCapabilities.of(ErgDeviceKind.PM5)
        assertEquals(
            "{\"type\":\"header\",\"format\":1,\"device\":\"PM5 430000000\",\"kind\":\"PM5\",\"firmware\":\"8200-000468-459.037\",\"startPhoneNanos\":123456789,\"startEpochMillis\":1780000000000,\"app\":\"0.6.2\"," +
                "\"capabilities\":{\"forceCurve\":${caps.forceCurve},\"strokeEvents\":${caps.strokeEvents},\"power\":${caps.power},\"strokeRate\":${caps.strokeRate},\"heartRate\":${caps.heartRate}," +
                "\"splitPace\":${caps.splitPace},\"dragFactor\":${caps.dragFactor},\"updateRateHz\":${caps.updateRateHz},\"syncMode\":\"${caps.syncMode.name}\"}}",
            ErgLogLines.header(header),
        )
        assertEquals("{\"type\":\"packet\",\"t\":42,\"c\":128,\"d\":\"00ff10\"}", ErgLogLines.packet(RawErgPacket(0x80, byteArrayOf(0, -1, 16), 42)))
        assertEquals("{\"type\":\"note\",\"t\":1,\"text\":\"a\\\"b\\\\c\\n\\u0001\"}", ErgLogLines.note(1, "a\"b\\c\n\u0001"))
        assertEquals("{\"type\":\"end\",\"t\":9}", ErgLogLines.end(9))
    }

    /** Same on a second folder (on the iOS simulator: Darwin files, `fsync`, rename of an open file, copy); a clock that jumps a second per line also drives the `fsync` every 2 s. */
    @Test fun realFilesWithFsyncRenameAndSnapshot() {
        val dir = freshTempDir("erg-recorder")
        try {
            val fs = FileSystem.SYSTEM
            val pending = dir / "sidecars" / "pending-erg-1.erg-raw.jsonl.gz"
            val r = OkioErgRecorder(fs, pending, header) { clock }
            for (i in 0 until 60) { clock += 1000; r.write(pkt(i)) }
            assertTrue(r.renameTo((dir / "sidecars" / "Roei-coach-1.erg-raw.jsonl.gz").toString()))
            for (i in 60 until 90) { clock += 1000; r.write(pkt(i)) }
            val snapPath = dir / "share" / "ruwe-data.jsonl.gz"
            assertTrue(r.snapshotTo(snapPath.toString()))
            val snap = ErgLog.read(fs, snapPath)
            assertEquals(90, snap.packets.size)
            assertFalse(snap.truncated)
            for (i in 90 until 100) { clock += 1000; r.write(pkt(i)) }
            r.close()
            assertFalse(fs.exists(pending))
            val log = ErgLog.read(fs, dir / "sidecars" / "Roei-coach-1.erg-raw.jsonl.gz")
            assertEquals(100, log.packets.size)
            assertTrue(log.complete)
            assertFalse(log.truncated)
            for (i in 0 until 100) assertContentEquals(pkt(i).bytes, log.packets[i].bytes)
        } finally {
            FileSystem.SYSTEM.deleteRecursively(dir)
        }
    }
}

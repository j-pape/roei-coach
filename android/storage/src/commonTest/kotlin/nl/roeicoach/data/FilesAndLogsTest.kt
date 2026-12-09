package nl.roeicoach.data

import nl.roeicoach.erg.ErgLog
import nl.roeicoach.live.SidecarClock
import nl.roeicoach.live.SidecarReader
import nl.roeicoach.live.SidecarWriter
import okio.Buffer
import okio.GzipSink
import okio.Path.Companion.toPath
import okio.buffer
import okio.fakefilesystem.FakeFileSystem
import okio.use
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Okio-opslag zonder database: het ruwe bestand, het zijspoor en het erg-log, op een nepbestandssysteem (draait op jvm en op de iOS-simulator). */
class FilesAndLogsTest {
    @Test fun rawStoreRoundTripKeepsFramesGpsAndMeta() {
        val fs = FakeFileSystem()
        val raw = SyntheticRaw.raw(seconds = 6, withRois = true)
        val p = "/sessions/x/raw.json.gz".toPath()
        RawStore.write(fs, p, RawBundle(raw, SyntheticRaw.gps()))
        assertFalse(fs.exists("/sessions/x/raw.json.gz.tmp".toPath()))
        val back = RawStore.read(fs, p)
        assertEquals(raw.frames.size, back.raw.frames.size)
        assertEquals(raw.video.width, back.raw.video.width)
        assertEquals(raw.fps, back.raw.fps)
        assertEquals(raw.timing.decoderName, back.raw.timing.decoderName)
        assertEquals(1000.5, back.raw.footTapPx!!.x)
        assertNull(back.raw.stoppedAtSec)
        assertEquals(3, back.gps.size)
        assertNull(back.gps[1].speedMps)
        assertEquals(4.5, back.gps[0].speedMps)
        for (i in listOf(0, 7, 100, raw.frames.size - 1)) {
            val a = raw.frames[i]; val b = back.raw.frames[i]
            assertEquals(a.index, b.index)
            assertTrue(abs(a.timeSec - b.timeSec) < 1e-9)
            val pa = a.persons.first(); val pb = b.persons.first()
            assertEquals(33, pb.size)
            for (k in pa.indices) { assertTrue(abs(pa[k].x - pb[k].x) < 1e-6); assertTrue(abs(pa[k].y - pb[k].y) < 1e-6) }
            assertEquals(a.rois?.isNotEmpty() ?: false, b.rois?.isNotEmpty() ?: false)
            assertEquals(a.boat?.ok, b.boat?.ok)
            assertEquals(a.tap == null, b.tap == null)
        }
    }

    @Test fun sidecarRoundTripWithClockAndGps() {
        val fs = FakeFileSystem()
        val p = "/sidecars/v.roei.json".toPath()
        val raw = SyntheticRaw.raw(seconds = 3)
        val clock = SidecarClock(1_000_000_000L, "REALTIME", 5_000L, 7_000L)
        val w = SidecarWriter(fs, p)
        w.begin(SidecarWriter.Header("Roei-coach", "0.8.1", "b1", "toestel", "15", "v.mp4", 1920, 1080, 90, 30.0, null, null, "CPU", clock))
        for (f in raw.frames.take(20)) w.addFrame(f)
        assertEquals(20, w.frameCount)
        w.finish(SidecarWriter.Footer(emptyList(), SyntheticRaw.gps(), "hull", "none", null, 0, 3.0, "info", mapOf("fps" to 29.5)))
        val d = SidecarReader.read(fs, p)
        assertEquals(20, d.frames.size)
        assertEquals(3, d.gps.size)
        assertEquals(1920, d.width); assertEquals(90, d.rotation); assertEquals(2, d.schemaVersion)
        assertEquals("0.8.1", d.appVersion)
        assertNotNull(d.clock); assertEquals("REALTIME", d.clock!!.timestampSource); assertEquals(1_000_000_000L, d.clock!!.frame0CameraNs)
        val light = SidecarReader.readGpsOnly(fs, p)
        assertEquals(0, light.frames.size); assertEquals(3, light.gps.size)
    }

    @Test fun abortedSidecarLeavesNoFile() {
        val fs = FakeFileSystem()
        val p = "/sidecars/weg.roei.json".toPath()
        val w = SidecarWriter(fs, p)
        w.begin(SidecarWriter.Header("a", "1", "b", "d", "15", "v.mp4", 10, 10, 0, 30.0, null, null, "CPU"))
        w.abort()
        assertFalse(fs.exists(p))
    }

    private fun member(text: String): ByteArray = Buffer().also { b -> GzipSink(b).buffer().use { it.writeUtf8(text) } }.readByteArray()

    private val header = "{\"type\":\"header\",\"format\":1,\"device\":\"PM5 4300\",\"kind\":\"PM5\",\"firmware\":null,\"startPhoneNanos\":100,\"startEpochMillis\":1700000000000,\"app\":\"0.8.1\"," +
        "\"capabilities\":{\"forceCurve\":true,\"strokeEvents\":true,\"power\":true,\"strokeRate\":true,\"heartRate\":false,\"splitPace\":true,\"dragFactor\":true,\"updateRateHz\":10,\"syncMode\":\"EXACT\"}}"

    @Test fun ergLogReadsConcatenatedGzipMembers() {
        val fs = FakeFileSystem()
        val p = "/s/erg-raw.jsonl.gz".toPath()
        fs.createDirectories(p.parent!!)
        val bytes = member(header + "\n{\"type\":\"packet\",\"t\":1000,\"c\":5,\"d\":\"0aff10\"}\n") + member("{\"type\":\"note\",\"t\":2000,\"text\":\"hallo \\\"x\\\"\"}\n{\"type\":\"end\",\"t\":3000}\n")
        fs.write(p) { write(bytes) }
        val log = ErgLog.read(fs, p)
        assertTrue(log.complete)
        assertFalse(log.truncated)
        assertEquals("PM5 4300", log.header["device"])
        assertEquals("true", log.header["capabilities.forceCurve"])
        assertEquals(1, log.packets.size)
        assertEquals(listOf<Byte>(0x0a, 0xff.toByte(), 0x10), log.packets[0].bytes.toList())
        assertEquals(1000L, log.packets[0].phoneNanos)
        assertEquals(listOf(2000L to "hallo \"x\""), log.notes)
    }

    @Test fun ergLogOfACutOffFileKeepsTheCompleteLines() {
        val fs = FakeFileSystem()
        val p = "/s/erg-raw.jsonl.gz".toPath()
        fs.createDirectories(p.parent!!)
        val whole = member(header + "\n") + member((1..200).joinToString("") { "{\"type\":\"packet\",\"t\":$it,\"c\":5,\"d\":\"0a\"}\n" })
        fs.write(p) { write(whole.copyOf(whole.size - 5)) } // staart van het laatste lid weg
        val log = ErgLog.read(fs, p)
        assertTrue(log.truncated)
        assertFalse(log.complete)
        assertTrue(log.packets.size in 1..200)
        assertEquals("PM5 4300", log.header["device"])
        assertNull(ErgLog.parseFlat("{\"type\":\"packet\",\"t\":12,\"c\":5,\"d\":\"ab"))
    }
}

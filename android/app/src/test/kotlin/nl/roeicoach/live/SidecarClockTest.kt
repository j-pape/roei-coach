package nl.roeicoach.live

import nl.roeicoach.core.RawFrame
import nl.roeicoach.core.erg.CameraTimestampSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** Zijspoor schemaVersion 2 (klokgegevens) en 1 (zonder): schrijven en lezen, en oude bestanden blijven leesbaar. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SidecarClockTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun header(clock: SidecarClock?) = SidecarWriter.Header("Roei-coach", "0.7.0", "b", "dev", "15", "v.mp4", 1920, 1080, 0, 30.0, null, null, "CPU", clock)
    private fun footer() = SidecarWriter.Footer(emptyList(), emptyList(), null, "none", null, 0, 1.0, "info", emptyMap())

    private fun write(f: File, clock: SidecarClock?) {
        val w = SidecarWriter(f)
        w.begin(header(clock))
        for (i in 0 until 3) w.addFrame(RawFrame(i, 100.0 + i / 30.0, emptyList(), null, null, null))
        w.finish(footer())
    }

    @Test
    fun v2BewaartDeKlokgegevensEnLeestZeTerug() {
        val f = tmp.newFile("a.roei.json")
        write(f, SidecarClock(7_100_000_000_000L, "REALTIME", 8_000_000_000_000L, 7_000_000_000_000L))
        val d = SidecarReader.read(f)
        assertEquals(2, d.schemaVersion)
        assertEquals(3, d.frames.size)
        val c = d.clock!!
        assertEquals(7_100_000_000_000L, c.frame0CameraNs)
        assertEquals("REALTIME", c.timestampSource)
        assertEquals(8_000_000_000_000L, c.refElapsedRealtimeNs)
        assertEquals(7_000_000_000_000L, c.refNanoTimeNs)
        // mapping: REALTIME -> camerastempel = telefoontijd
        val m = c.mapping()
        assertEquals(CameraTimestampSource.REALTIME, m.source)
        assertEquals(1.5, m.videoSecOfPhoneNanos(7_101_500_000_000L), 1e-9)
        // ook alleen kopgegevens (readGpsOnly) lezen de klok
        assertNotNull(SidecarReader.readGpsOnly(f).clock)
    }

    @Test
    fun onbekendeBronWordtGeleesdEnGemapptViaHetReferentiepaar() {
        val f = tmp.newFile("b.roei.json")
        write(f, SidecarClock(7_100_000_000_000L, "UNKNOWN", 8_000_000_000_000L, 7_000_000_000_000L))
        val m = SidecarReader.read(f).clock!!.mapping()
        assertEquals(CameraTimestampSource.UNKNOWN, m.source)
        assertEquals(0.0, m.videoSecOfPhoneNanos(8_100_000_000_000L), 1e-9)
        assertTrue(m.uncertaintyMs >= 100.0)
    }

    @Test
    fun zonderKlokBlijftHetSchemaEenEnIsDeKlokNull() {
        val f = tmp.newFile("c.roei.json")
        write(f, null)
        val d = SidecarReader.read(f)
        assertEquals(1, d.schemaVersion)
        assertNull(d.clock)
        assertEquals(3, d.frames.size)
    }

    @Test
    fun eenBestaandV1BestandLeestNogGewoon() {
        // zoals de app het voor 0.7 schreef: schemaVersion 1, geen "clock"
        val f = tmp.newFile("old.roei.json")
        f.writeText(
            """{"format":"roei-coach-live-sidecar","schemaVersion":1,"app":{"name":"Roei-coach","version":"0.6.2","build":"x"},"device":"d","android":"15",
            "video":{"fileName":"v.mp4","width":1920,"height":1080,"rotation":0,"analysisFps":30.0,"cameraView":"side"},"model":"pose_landmarker_full","delegate":"CPU","rowerTap":null,
            "frames":[{"i":0,"t":0.0,"p":[]},{"i":1,"t":0.0333,"p":[]}],"durationSec":1.0,"strokes":[],"gps":[],"boatReference":{"source":null,"footTap":"none","footSeed":null,"footReseeds":0},
            "stats":{},"device":[],"analysisInfo":"x"}""",
        )
        val d = SidecarReader.read(f)
        assertEquals(1, d.schemaVersion)
        assertEquals("0.6.2", d.appVersion)
        assertEquals(2, d.frames.size)
        assertNull(d.clock)
    }
}

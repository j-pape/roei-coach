package nl.roeicoach.demo

import nl.roeicoach.analysis.AnalysisResult
import nl.roeicoach.analysis.CrewRaw
import nl.roeicoach.analysis.CrewResult
import nl.roeicoach.analysis.RawExtraction
import nl.roeicoach.analysis.Timing
import nl.roeicoach.core.AnalysisMode
import nl.roeicoach.core.BoatSample
import nl.roeicoach.core.DEFAULT_PARAMS
import nl.roeicoach.core.Landmark
import nl.roeicoach.core.OarSide
import nl.roeicoach.core.PersonRoi
import nl.roeicoach.core.Pt
import nl.roeicoach.core.RawFrame
import nl.roeicoach.core.Roi
import nl.roeicoach.core.erg.ErgCapabilities
import nl.roeicoach.core.erg.ErgDeviceKind
import nl.roeicoach.core.erg.RawErgPacket
import nl.roeicoach.data.SessionSettings
import nl.roeicoach.data.SessionStore
import nl.roeicoach.erg.DemoPm5Generator
import nl.roeicoach.live.SidecarClock
import nl.roeicoach.storage.writeGzipAtomic
import nl.roeicoach.video.VideoInfo
import okio.Path.Companion.toPath
import kotlin.math.PI
import kotlin.math.cos

/**
 * Fake data for the screenshots and the first introduction to the iOS app (phase 9b-6): landmarks of a stick figure made in code (no images or videos of people),
 * an analysis derived from them with the regular computation core, and a few sessions in storage (two single rowers, an erg session and a crew session). To be used only with a
 * debug launch argument (`-demo`); a regular start does not touch the storage.
 */
object DemoData {
    /** The "file" of the fake sessions: there is no real video (the player then shows the overlay on a plain background). */
    const val VIDEO_URI = "demo://stokfiguur.mp4"

    /** A stick figure in side view (feet on the right) with a clean stroke motion. `s`: 1 = catch (legs compressed, arms forward), 0 = finish (legs extended, trunk leaning back). */
    fun pose(s: Double): List<Landmark> {
        val hipX = 0.40 + 0.14 * s
        val hipY = 0.55
        val ankle = Pt(0.74, 0.66)
        val kneeX = hipX + 0.45 * (ankle.x - hipX)
        val kneeY = 0.55 - 0.12 * s
        val shX = hipX - 0.16 * (1 - s) + 0.07 * s
        val shY = hipY - 0.20
        val handX = shX + 0.06 + 0.16 * s
        val handY = shY + 0.12
        val pts = Array(33) { Landmark(0.5, 0.5, 0.0, 0.9) }
        fun set(i: Int, x: Double, y: Double) { pts[i] = Landmark(x, y, 0.0, 0.95) }
        set(0, shX + 0.04, shY - 0.07)
        for (i in intArrayOf(11, 12)) set(i, shX, shY)
        for (i in intArrayOf(13, 14)) set(i, (shX + handX) / 2, (shY + handY) / 2 + 0.03)
        for (i in intArrayOf(15, 16)) set(i, handX, handY)
        for (i in intArrayOf(23, 24)) set(i, hipX, hipY)
        for (i in intArrayOf(25, 26)) set(i, kneeX, kneeY)
        for (i in intArrayOf(27, 28, 29, 30)) set(i, ankle.x, ankle.y)
        for (i in intArrayOf(31, 32)) set(i, ankle.x + 0.04, ankle.y)
        return pts.toList()
    }

    /** The raw result of a fake recording: `seconds` s at `fps`, with `spm` strokes per minute; `lagSec` shifts the motion (the second rower of a crew). */
    fun raw(seconds: Int = 20, fps: Int = 30, spm: Double = 24.0, lagSec: Double = 0.0): RawExtraction {
        val n = seconds * fps
        val frames = List(n) { i ->
            val t = i.toDouble() / fps
            val s = 0.5 + 0.5 * cos(2 * PI * (t - lagSec) * spm / 60.0)
            RawFrame(
                i, t, listOf(pose(s)), if (i % 2 == 0) listOf(PersonRoi(0, Roi(0.3, 0.2, 0.5, 0.6))) else null,
                BoatSample(0.01 * i, 0.5, i % 5 != 0, 12 + i % 3), if (i % 4 == 0) BoatSample(1.25, -0.5, true, 7) else null,
            )
        }
        val video = VideoInfo(1920, 1080, 0, n.toDouble() / fps, "video/avc", fps.toDouble())
        val timing = Timing(10, 20, 30, 40, "demo", true, false, "CPU", 120.5, 100.0, 300.25, 250.0)
        return RawExtraction(video, fps.toDouble(), frames, Roi(0.3, 0.2, 0.5, 0.6), 1234, n, 0.0, 1920, 1080, 100, 400, 0, 0, timing, null, Pt(1000.5, 700.25), false, 0, null, 1.0)
    }

    fun analyse(name: String, spm: Double = 24.0, seconds: Int = 20): AnalysisResult = AnalysisResult.compute(name, raw(seconds, spm = spm), DEFAULT_PARAMS, AnalysisMode.Live)

    /** A fake crew (2x): two rowers with a small time offset, worked out with the regular crew computation core. */
    fun crew(spm: Double = 22.0, seconds: Int = 20): Pair<CrewRaw, CrewResult> {
        val raw = CrewRaw(listOf(raw(seconds, spm = spm), raw(seconds, spm = spm, lagSec = 0.08)), IntArray(2), IntArray(2), 1)
        return raw to CrewResult.compute("stokfiguren.mp4", raw, DEFAULT_PARAMS, AnalysisMode.Live, emptyList())
    }

    /** The demo erg log (the same bytes as the demo source) that fits the catches of an analysis; `offsetSec` = how much earlier the erg's strokes start. */
    val SYNTHETIC_CLOCK = SidecarClock(1_000_000_000_000L, "REALTIME", 0L, 0L)

    fun ergPackets(catches: List<Double>, offsetSec: Double = 0.25, clock: SidecarClock = SYNTHETIC_CLOCK): List<RawErgPacket> {
        val starts = catches.map { it - offsetSec }.filter { it >= 0.5 }
        return DemoPm5Generator(7, strokeStarts = starts, lateModulo = 3, doublePeakEvery = 3).generate().map { RawErgPacket(it.characteristic, it.bytes, clock.frame0CameraNs + it.atNanos) }
    }

    private fun hex(b: ByteArray): String { val sb = StringBuilder(b.size * 2); for (x in b) { val v = x.toInt() and 0xFF; sb.append("0123456789abcdef"[v ushr 4]).append("0123456789abcdef"[v and 15]) }; return sb.toString() }

    /** Writes the erg log as gz-JSONL in the recorder's format (header line, firmware, messages, end). */
    fun writeErgLog(store: SessionStore, path: String, packets: List<RawErgPacket>, clock: SidecarClock = SYNTHETIC_CLOCK) {
        val caps = ErgCapabilities.of(ErgDeviceKind.DEMO_PM5)
        val header = "{\"type\":\"header\",\"format\":1,\"device\":\"Demo PM5\",\"kind\":\"DEMO_PM5\",\"firmware\":null,\"startPhoneNanos\":${clock.frame0CameraNs},\"startEpochMillis\":0,\"app\":\"demo\"," +
            "\"capabilities\":{\"forceCurve\":${caps.forceCurve},\"strokeEvents\":${caps.strokeEvents},\"power\":${caps.power},\"strokeRate\":${caps.strokeRate}," +
            "\"heartRate\":${caps.heartRate},\"splitPace\":${caps.splitPace},\"dragFactor\":${caps.dragFactor},\"updateRateHz\":${caps.updateRateHz},\"syncMode\":\"${caps.syncMode.name}\"}}"
        store.fileSystem.writeGzipAtomic(path.toPath()) { sink ->
            sink.writeUtf8(header).writeUtf8("\n")
            sink.writeUtf8("{\"type\":\"info\",\"t\":${clock.frame0CameraNs},\"key\":\"firmware\",\"value\":\"8200-000468-459.037 (demo)\"}\n")
            for (p in packets) sink.writeUtf8("{\"type\":\"packet\",\"t\":${p.phoneNanos},\"c\":${p.characteristic},\"d\":\"${hex(p.bytes)}\"}\n")
            sink.writeUtf8("{\"type\":\"end\",\"t\":${packets.lastOrNull()?.phoneNanos ?: clock.frame0CameraNs}}\n")
        }
    }

    private fun settings() = SessionSettings(DEFAULT_PARAMS.strokes.method, AnalysisMode.Live, "CPU", true, DEFAULT_PARAMS.strokes.eventDefinition)

    /**
     * Clears the storage and puts four fake sessions in it: "Demo 20 spm", "Demo 24 spm", "Demo ergometer" (with PM5 data) and "Demo ploeg 2x". Returns the ids in that order.
     * A single rower with the stick figure gives no real measurements: this is only to fill the screens.
     */
    suspend fun seed(store: SessionStore): List<Long> {
        store.deleteAll()
        val ids = ArrayList<Long>()
        ids += store.save(analyse("stokfiguur-20.mp4", 20.0), VIDEO_URI, "gallery", settings(), name = "Demo 20 spm", riderHeightCm = 180)
        ids += store.save(analyse("stokfiguur-24.mp4", 24.0), VIDEO_URI, "gallery", settings(), name = "Demo 24 spm", riderHeightCm = 180)
        val erg = analyse("stokfiguur-erg.mp4", 22.0)
        val ergId = store.save(erg, VIDEO_URI, "live", settings(), name = "Demo ergometer", riderHeightCm = 180)
        val catches = store.strokes(ergId).map { it.catchSec }
        val log = (store.root / "demo-erg-tmp.jsonl.gz").toString()
        writeErgLog(store, log, ergPackets(catches))
        store.attachErg(ergId, log.toPath(), SYNTHETIC_CLOCK, ErgDeviceKind.DEMO_PM5, "Demo PM5", "8200-000468-459.037 (demo)")
        store.fileSystem.delete(log.toPath(), mustExist = false)
        ids += ergId
        val (craw, crew) = crew()
        ids += store.save(crew.stroke.result, VIDEO_URI, "gallery", settings(), name = "Demo ploeg 2x", crewRaw = craw, boatType = "2x", oar = emptyList<OarSide>(), riderHeightCm = 180)
        return ids
    }
}

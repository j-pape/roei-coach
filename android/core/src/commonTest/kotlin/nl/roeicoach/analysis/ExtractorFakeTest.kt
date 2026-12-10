package nl.roeicoach.analysis

import kotlinx.coroutines.test.runTest
import nl.roeicoach.core.AnalysisMode
import nl.roeicoach.core.LM
import nl.roeicoach.core.Landmark
import nl.roeicoach.core.Pose
import nl.roeicoach.core.Roi
import nl.roeicoach.video.RoiSelection
import nl.roeicoach.video.VideoInfo
import nl.roeicoach.video.YuvFrame
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * De orkestratie van :core (volgkader, identiteitspoort, herdetectie, frame-stappen, resultaat) met een nep-[FrameSource] en een nep-[PoseDetector]:
 * draait op JVM en Native (linuxX64, iOS-simulator), zonder MediaPipe of een decoder. De nep-persoon is een heldere balk in het beeld; de nep-herkenner
 * zoekt hem in de uitsnede terug, dus de hele keten (crop, herkennen, terugzetten naar beeldcoördinaten) wordt doorlopen.
 */
class ExtractorFakeTest {
    private val w = 320
    private val h = 240
    private val fps = 30.0

    /** Eén of meer "personen": middelpunt (genormaliseerd) per beeldindex, of null = niet in beeld. */
    private class Scene(val persons: List<(Int) -> Double?>)

    private class FakeSource(private val scene: Scene, private val w: Int, private val h: Int, private val seconds: Double) : FrameSource {
        var decoded = 0
        override fun probe() = VideoInfo(w, h, 0, seconds, "video/fake", 30.0)
        override val decoderName: String get() = "fake"
        override suspend fun decodeRaster(fps: Double, startSec: Double, onFrame: suspend (Int, Double, YuvFrame) -> Unit) {
            val total = (seconds * fps).toInt()
            val first = kotlin.math.ceil(startSec * fps - 1e-6).toInt()
            for (i in first until total) {
                val y = ByteArray(w * h) { 16 }
                for (p in scene.persons) {
                    val cx = p(i) ?: continue
                    val x0 = ((cx - 0.04) * w).toInt().coerceIn(0, w - 1)
                    val x1 = ((cx + 0.04) * w).toInt().coerceIn(0, w)
                    for (yy in (0.30 * h).toInt() until (0.80 * h).toInt()) for (xx in x0 until x1) y[yy * w + xx] = 235.toByte()
                }
                val u = ByteArray(w * h / 4) { 128.toByte() }
                decoded++
                onFrame(i, i / fps, YuvFrame(w, h, 0, 0, y, w, 1, u, w / 2, 1, u, w / 2, 1, bt709 = true, fullRange = false))
            }
        }
    }

    /** Zoekt de heldere balk in de uitsnede en geeft er een pose bij (schouders, heupen); meerdere balken geven meerdere personen (links naar rechts). */
    private class FakeDetector(val mode: DetectMode, val numPoses: Int, val log: MutableList<String>) : PoseDetector {
        var last = -1L
        override val delegateUsed = "CPU"
        override fun detect(image: ArgbImage, timestampMs: Long): List<Pose> {
            if (mode == DetectMode.VIDEO) { assertTrue(timestampMs > last, "tijdstempels moeten strikt oplopen ($last, $timestampMs)"); last = timestampMs }
            val w = image.width
            val h = image.height
            val cols = IntArray(w)
            for (yy in 0 until h) for (xx in 0 until w) if ((image.pixels[yy * w + xx] and 0xFF) > 150) cols[xx]++
            val runs = ArrayList<IntRange>()
            var s = -1
            for (xx in 0..w) {
                val on = xx < w && cols[xx] > h / 8
                if (on && s < 0) s = xx
                if (!on && s >= 0) { runs.add(s until xx); s = -1 }
            }
            return runs.take(numPoses).map { r ->
                val cx = (r.first + r.last + 1) / 2.0 / w
                val half = (r.last - r.first + 1) / 2.0 / w
                List(33) { i ->
                    when (i) {
                        LM.leftShoulder -> Landmark(cx - half, 0.35, 0.0, 1.0)
                        LM.rightShoulder -> Landmark(cx + half, 0.35, 0.0, 1.0)
                        LM.leftHip -> Landmark(cx - half, 0.65, 0.0, 1.0)
                        LM.rightHip -> Landmark(cx + half, 0.65, 0.0, 1.0)
                        else -> Landmark(cx, 0.5, 0.0, 1.0)
                    }
                }
            }.also { log.add("$mode:${it.size}") }
        }
        override fun close() { log.add("close") }
    }

    private val log = ArrayList<String>()
    private val factory = PoseDetectorFactory { model, mode, n, _ ->
        log.add("create:${model.modelName}:$mode:$n")
        FakeDetector(mode, n, log)
    }

    private fun centreX(p: Pose) = (p[LM.leftShoulder].x + p[LM.rightShoulder].x) / 2

    @Test
    fun roeierWordtPerBeeldGevolgdEnHetResultaatWordtOpgebouwd() = runTest {
        val path = { i: Int -> 0.35 + 0.1 * kotlin.math.sin(i / 15.0) }
        val src = FakeSource(Scene(listOf(path)), w, h, 3.0)
        val seed = RoiSelection.initialRoiAt(0.35, 0.55, w, h)
        val progress = ArrayList<Int>()
        val raw = RiderExtractor.extract(src, factory, seed, hullTracking = false) { d, t -> progress.add(d); assertEquals(90, t) }
        assertEquals(90, raw.frames.size)
        assertEquals(90, raw.detectedFrames)
        assertEquals(90, progress.last())
        assertNull(raw.stoppedAtSec)
        assertEquals("fake", raw.timing.decoderName)
        for (f in raw.frames) {
            val p = assertNotNull(f.persons.singleOrNull(), "beeld ${f.index} zonder persoon")
            assertTrue(abs(centreX(p) - path(f.index)) < 0.01, "beeld ${f.index}: ${centreX(p)} tegenover ${path(f.index)}")
            assertEquals(f.index / fps, f.timeSec, 1e-9)
        }
        // het hoofdmodel van de opgenomen-video-analyse is heavy, één persoon, VIDEO-modus
        assertTrue(log.contains("create:pose_landmarker_heavy:VIDEO:1"), log.toString())
        assertTrue(log.contains("close"))
        // het resultaat is op te bouwen uit wat de orkestratie leverde
        val res = AnalysisResult.compute("fake.mp4", raw, RiderExtractor.PARAMS, AnalysisMode.Offline)
        assertEquals(90, res.frames.size)
    }

    @Test
    fun startSecSlaatBeeldenOver() = runTest {
        val src = FakeSource(Scene(listOf { 0.4 }), w, h, 3.0)
        val raw = RiderExtractor.extract(src, factory, RoiSelection.initialRoiAt(0.4, 0.55, w, h), startSec = 1.0, hullTracking = false) { _, _ -> }
        assertEquals(60, raw.frames.size)
        assertEquals(30, raw.frames.first().index)
    }

    @Test
    fun teLangKwijtStoptDeAnalyseNaHerdetectie() = runTest {
        // weg vanaf beeld 20: 10 beelden kwijt -> herdetectie (niets te vinden), na 60 beelden stoppen
        val src = FakeSource(Scene(listOf { i -> if (i < 20) 0.4 else null }), w, h, 6.0)
        val raw = RiderExtractor.extract(src, factory, RoiSelection.initialRoiAt(0.4, 0.55, w, h), hullTracking = false) { _, _ -> }
        assertNotNull(raw.stoppedAtSec)
        assertEquals(20 / fps, raw.stoppedAtSec!!, 1e-9)
        assertEquals(1, raw.lostEpisodes)
        assertEquals(0, raw.refound)
        assertTrue(raw.frames.size < 90)
        assertTrue(log.any { it.startsWith("create:pose_landmarker_heavy:IMAGE:5") }, "herdetectie hoort een IMAGE-herkenner met 5 personen te maken")
    }

    @Test
    fun roeierDieTerugkomtWordtHergevonden() = runTest {
        val src = FakeSource(Scene(listOf { i -> if (i in 20 until 35) null else 0.4 }), w, h, 3.0)
        val raw = RiderExtractor.extract(src, factory, RoiSelection.initialRoiAt(0.4, 0.55, w, h), hullTracking = false) { _, _ -> }
        assertNull(raw.stoppedAtSec)
        assertEquals(90, raw.frames.size)
        assertTrue(raw.frames[40].persons.isNotEmpty())
        assertTrue(raw.frames[25].persons.isEmpty())
    }

    @Test
    fun ploegMetTweePlaatsenVolgtBeidenApart() = runTest {
        val a = { _: Int -> 0.3 }
        val b = { i: Int -> 0.6 + 0.02 * kotlin.math.sin(i / 10.0) }
        val src = FakeSource(Scene(listOf(a, b)), w, h, 2.0)
        val seeds: List<Roi> = listOf(RoiSelection.initialRoiAt(0.6, 0.55, w, h), RoiSelection.initialRoiAt(0.3, 0.55, w, h))
        val lines = ArrayList<String>()
        val crew = CrewExtractor.extract(src, factory, seeds, autoFoot = false, log = { lines.add(it) }) { _, _ -> }
        assertEquals(2, crew.seats.size)
        for ((k, centre) in listOf(0.6, 0.3).withIndex()) {
            val seat = crew.seats[k]
            assertTrue(seat.detectedFrames >= 55, "plaats $k: ${seat.detectedFrames} van ${seat.frames.size} beelden")
            val p = seat.frames.last { it.persons.isNotEmpty() }.persons.single()
            assertTrue(abs(centreX(p) - centre) < 0.05, "plaats $k op ${centreX(p)}")
        }
        assertTrue(lines.isNotEmpty())
    }
}

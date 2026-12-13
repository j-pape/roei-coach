package nl.roeicoach.demo

import nl.roeicoach.analysis.AnalysisResult
import nl.roeicoach.analysis.CrewRaw
import nl.roeicoach.analysis.CrewResult
import nl.roeicoach.analysis.RawExtraction
import nl.roeicoach.analysis.Timing
import nl.roeicoach.core.AnalysisMode
import nl.roeicoach.core.BoatSample
import nl.roeicoach.core.DEFAULT_PARAMS
import nl.roeicoach.core.OarSide
import nl.roeicoach.core.PersonRoi
import nl.roeicoach.core.Pt
import nl.roeicoach.core.RawFrame
import nl.roeicoach.core.Roi
import nl.roeicoach.core.erg.ErgDeviceKind
import nl.roeicoach.data.SessionSettings
import nl.roeicoach.data.SessionStore
import okio.Path.Companion.toPath

/**
 * Synthetic sessions for the App Store screenshots (iOS only; only with the debug launch argument `-screenshotdata YES`, never in a regular start): the rower of [ScreenshotRower]
 * (an animated figure built from joint angles, no photo and no real person) with realistic stroke timing and a slowly drifting stroke rate, worked out with the regular
 * computation core, so the key figures, charts, crew view and erg report show real computed values on a synthetic input. The CI renders the matching cartoon video
 * (`iosApp/scripts/render-demo-rower.py`) so the skeleton sits on the drawn rower. Everything shown is what the app computes; only the input is synthetic.
 */
object ScreenshotData {
    const val SECONDS = 30
    const val FPS = 30

    /** The strokes per minute of the rendered demo video (and of the first session). */
    const val VIDEO_SPM = 24.0

    /** x shift (normalised) of the second rower in the crew video. */
    const val CREW_DX = -0.26

    fun raw(spm: Double, seconds: Int = SECONDS, fps: Int = FPS, lagSec: Double = 0.0, dx: Double = 0.0): RawExtraction {
        val n = seconds * fps
        val frames = List(n) { i ->
            val t = i.toDouble() / fps
            RawFrame(
                i, t, listOf(ScreenshotRower.pose(ScreenshotRower.phase(t, spm, lagSec), dx * ScreenshotRower.W)), if (i % 2 == 0) listOf(PersonRoi(0, Roi(0.3 + dx, 0.2, 0.5, 0.6))) else null,
                BoatSample(0.0, 0.0, true, 40), if (i % 4 == 0) BoatSample(0.0, 0.0, true, 7) else null,
            )
        }
        val video = nl.roeicoach.video.VideoInfo(1280, 720, 0, n.toDouble() / fps, "video/avc", fps.toDouble())
        val timing = Timing(10, 20, 30, 40, "demo", true, false, "CPU", 120.5, 100.0, 300.25, 250.0)
        return RawExtraction(video, fps.toDouble(), frames, Roi(0.3 + dx, 0.2, 0.5, 0.6), 1234, n, 0.0, 1280, 720, 100, 400, 0, 0, timing, null, Pt(1010.0, 470.0), false, 0, null, 1.0)
    }

    fun analyse(name: String, spm: Double): AnalysisResult = AnalysisResult.compute(name, raw(spm), DEFAULT_PARAMS, AnalysisMode.Live)

    fun crew(spm: Double = VIDEO_SPM): Pair<CrewRaw, CrewResult> {
        val raw = CrewRaw(listOf(raw(spm), raw(spm, lagSec = 0.05, dx = CREW_DX)), IntArray(2), IntArray(2), 1)
        return raw to CrewResult.compute("ploeg.mp4", raw, DEFAULT_PARAMS, AnalysisMode.Live, emptyList())
    }

    private fun settings() = SessionSettings(DEFAULT_PARAMS.strokes.method, AnalysisMode.Live, "CPU", true, DEFAULT_PARAMS.strokes.eventDefinition)

    /**
     * Clears the storage and puts four synthetic sessions in it: "Techniek 24 spm" (matches the demo video), "Rustig 20 spm", "Ergometer 22 spm" (with PM5 data from the demo
     * ergometer) and "Ploeg 2x". `videoUri` is the file of the rendered demo video (thumbnails and the player). Returns the ids in that order.
     */
    suspend fun seed(store: SessionStore, videoUri: String, crewVideoUri: String): List<Long> {
        store.deleteAll()
        val ids = ArrayList<Long>()
        ids += store.save(analyse("roeier-24.mp4", VIDEO_SPM), videoUri, "gallery", settings(), name = "Techniek 24 spm", riderHeightCm = 182)
        ids += store.save(analyse("roeier-20.mp4", 20.0), videoUri, "gallery", settings(), name = "Rustig 20 spm", riderHeightCm = 182)
        val erg = analyse("ergometer-22.mp4", 22.0)
        val ergId = store.save(erg, videoUri, "live", settings(), name = "Ergometer 22 spm", riderHeightCm = 182)
        val catches = store.strokes(ergId).map { it.catchSec }
        val log = (store.root / "demo-erg-tmp.jsonl.gz").toString()
        DemoData.writeErgLog(store, log, DemoData.ergPackets(catches))
        store.attachErg(ergId, log.toPath(), DemoData.SYNTHETIC_CLOCK, ErgDeviceKind.DEMO_PM5, "Demo PM5", "8200-000468-459.037 (demo)")
        store.fileSystem.delete(log.toPath(), mustExist = false)
        ids += ergId
        val (craw, crew) = crew()
        ids += store.save(crew.stroke.result, crewVideoUri, "gallery", settings(), name = "Ploeg 2x", crewRaw = craw, boatType = "2x", oar = emptyList<OarSide>(), riderHeightCm = 182)
        return ids
    }
}

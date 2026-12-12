package nl.roeicoach.live

import nl.roeicoach.analysis.DetectMode
import nl.roeicoach.core.EventDefinition
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The live engine in :core with a fake camera and a fake pose detector (phase 9c-4): runs on JVM and Native without MediaPipe, CameraX or AVFoundation.
 * The test steps the pose and snapshot thread itself (see [FakeRuntime]), so it is deterministic.
 */
class LiveEngineFakeTest {
    private val rt = FakeRuntime()
    private val factory = FakeScene.Factory(FakeScene.rower(24.0, 40.0))
    private val views = ArrayList<LiveView>()
    private val events = ArrayList<LiveEvent>()
    private val engine = LiveEngine(rt, factory, { EventDefinition.HAND_EXTREMA }, { views.add(it) }, { events.add(it) })
    private val camera = FakeCamera(rt, engine)

    /** Plays `seconds` of camera time; the pose thread processes every frame as soon as it is offered, the snapshot thread runs about every 0.3 s. */
    private fun play(from: Int, seconds: Double) {
        val n = (seconds * FakeScene.FPS).toInt()
        for (i in from until from + n) {
            camera.push(i)
            engine.pumpFrame()
            if (i % 9 == 0) engine.snapshot()
        }
    }

    @Test
    fun noFramesAreWantedUntilARowerIsChosen() {
        engine.start()
        assertEquals(listOf("live-pose" to LiveThreadKind.Pose, "live-snapshot" to LiveThreadKind.Snapshot), rt.started)
        assertTrue(!engine.wantsFrames)
        camera.push(0)
        assertEquals(0, camera.offered)
        engine.selectRower(0.5, 0.62)
        assertTrue(engine.wantsFrames)
        engine.stop()
    }

    @Test
    fun followsTheRowerAndFindsTempoAndRatio() {
        engine.start()
        engine.selectRower(0.5, 0.62)
        play(0, 30.0)
        assertTrue(engine.tracking)
        assertTrue(events.any { it is LiveEvent.Started })
        // the full model in VIDEO mode, as on Android (docs/fase-9b-plan.md)
        assertTrue(factory.log.contains("create:pose_landmarker_full:VIDEO:1"), factory.log.toString())
        assertEquals("CPU", engine.delegateUsed)
        // 15 fps analysis (LiveParams.FPS_FULL): about half of the 30 fps camera frames are taken, none are dropped because every frame is processed at once
        assertEquals(LiveParams.FPS_FULL, engine.targetFps, 0.0)
        assertTrue(engine.stats.framesDone in 430L..470L, "frames done: ${engine.stats.framesDone}")
        assertEquals(0L, engine.stats.framesDropped)
        val last = views.last()
        assertTrue(last.hasPerson)
        assertNotNull(last.roi)
        assertEquals(SizeLevel.Ok, last.sizeLevel)
        // 24 strokes/min recognised from the poses (the same stroke detection as the gallery)
        val spm = assertNotNull(last.spm, "no tempo after 30 s")
        assertTrue(abs(spm - 24.0) < 1.5, "spm $spm")
        assertTrue(last.strokeCount in 8..12, "strokes ${last.strokeCount}")
        assertTrue(events.any { it is LiveEvent.Catch })
        assertTrue(events.any { it is LiveEvent.Finish })
        assertEquals(last.strokeCount, engine.sessionStrokesSnapshot().size)
        assertTrue(engine.spmTraceSnapshot().isNotEmpty())
        assertEquals(1280, engine.videoInfo!!.width)
        engine.stop()
        assertTrue(factory.log.contains("close"))
        assertTrue(engine.sessionStrokesSnapshot().isEmpty())
        assertTrue(!engine.tracking)
        assertTrue(rt.errors.isEmpty(), rt.errors.toString())
    }

    @Test
    fun aFrameThatIsNotProcessedYetIsReplacedByTheNewestOne() {
        engine.start()
        engine.selectRower(0.5, 0.62)
        // the first frame starts the follower; then two frames arrive while the pose thread is busy: the older one is dropped
        camera.push(0); engine.pumpFrame()
        camera.push(30); camera.push(60)
        assertEquals(2, camera.offered - 1)
        assertEquals(1L, engine.stats.framesDropped)
        engine.pumpFrame()
        assertEquals(2L, engine.stats.framesDone)
        engine.stop()
    }

    @Test
    fun clearingTheSelectionStopsTheFramesAndTheTapStartsThemAgain() {
        engine.start()
        engine.selectRower(0.5, 0.62)
        play(0, 3.0)
        assertTrue(engine.tracking)
        engine.clearSelection()
        assertTrue(!engine.tracking)
        assertTrue(!engine.wantsFrames)
        engine.selectRower(0.5, 0.62)
        play(100, 2.0)
        assertTrue(engine.tracking)
        engine.stop()
    }

    @Test
    fun aRotatedFrameResetsTheTap() {
        engine.start()
        engine.selectRower(0.5, 0.62)
        play(0, 2.0)
        assertTrue(engine.tracking)
        val pf = engine.pool.obtain()!!
        pf.fillFrom(FakeScene.frame(), 90)
        pf.timeSec = 10.0
        engine.offer(pf)
        engine.pumpFrame()
        assertTrue(events.any { it is LiveEvent.ViewChanged })
        assertTrue(!engine.tracking)
        engine.stop()
    }

    @Test
    fun noPersonInTheFrameIsLostAfterTenFramesAndStoppedAfterAMinute() {
        val empty = FakeScene.Factory(emptyList())
        val e = LiveEngine(rt, object : nl.roeicoach.analysis.PoseDetectorFactory {
            override fun create(model: nl.roeicoach.analysis.PoseModel, mode: DetectMode, numPoses: Int, preferGpu: Boolean) = object : nl.roeicoach.analysis.PoseDetector {
                override val delegateUsed = "CPU"
                override fun detect(image: nl.roeicoach.analysis.ArgbImage, timestampMs: Long) = emptyList<nl.roeicoach.core.Pose>()
                override fun close() {}
            }
        }, { EventDefinition.HAND_EXTREMA }, { views.add(it) }, { events.add(it) })
        val cam = FakeCamera(rt, e)
        e.start()
        e.selectRower(0.5, 0.62)
        for (i in 0 until 900) { cam.push(i); e.pumpFrame() }
        assertTrue(views.any { it.lost })
        assertTrue(events.any { it is LiveEvent.Lost }, "the analysis must stop when the rower is lost too long")
        assertTrue(!e.tracking)
        assertNull(views.lastOrNull { it.hasPerson })
        e.stop()
        assertTrue(empty.made.isEmpty())
    }
}

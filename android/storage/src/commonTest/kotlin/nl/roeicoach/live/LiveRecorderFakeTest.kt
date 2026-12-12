package nl.roeicoach.live

import nl.roeicoach.analysis.ArgbImage
import nl.roeicoach.analysis.DetectMode
import nl.roeicoach.analysis.PoseDetector
import nl.roeicoach.analysis.PoseDetectorFactory
import nl.roeicoach.analysis.PoseModel
import nl.roeicoach.core.EventDefinition
import nl.roeicoach.core.Landmark
import nl.roeicoach.core.Pose
import nl.roeicoach.core.Pt
import nl.roeicoach.core.RawFrame
import okio.Path
import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The recording state machine and the sidecar writing of the live mode (phase 9c-4, common code for Android and iOS) with a fake camera, a fake host and an in-memory file system:
 * Idle, Starting, Recording, Saving, Saved (with a session) or Failed, with the sidecar as it is on disk afterwards.
 */
class LiveRecorderFakeTest {
    /** Runs "threads" at once (the sidecar saving), so the test is deterministic. */
    private class InlineRuntime : LiveRuntime {
        var nowNs = 2_000_000_000L
        val infos = ArrayList<String>()
        val errors = ArrayList<String>()
        override fun elapsedMs() = nowNs / 1_000_000
        override fun elapsedNs() = nowNs
        override fun startThread(name: String, kind: LiveThreadKind, daemon: Boolean, body: () -> Unit): LiveThread {
            if (name == "live-sidecar") body()
            return object : LiveThread { override fun interrupt() {}; override fun join(timeoutMs: Long) {} }
        }
        override fun sleep(ms: Long) = true
        override fun newLock() = object : LiveLock { override fun <T> withLock(block: () -> T): T = block() }
        override fun newSignal() = object : LiveSignal { override fun acquire() = true; override fun release() {} }
        override fun logWarn(msg: String, t: Throwable?) {}
        override fun logError(msg: String, t: Throwable?) { errors.add(msg) }
        override fun logInfo(msg: String) { infos.add(msg) }
    }

    private class FakeHost(val fs: FakeFileSystem) : LiveRecorderHost {
        override val fileSystem = fs
        override val sidecarDir: Path = "/sidecars".toPath()
        override fun newName() = "Roei-coach-20261212-101500"
        var audio = true
        override fun hasAudioPermission() = audio
        override val appVersion = "9.9.9"
        override val appBuild = "build-1"
        override val deviceName = "Fake Phone"
        override val osVersion = "FakeOS 1"
        val copied = ArrayList<String>()
        override fun copySidecarToDocuments(file: Path, name: String) { copied.add(name) }
        var saved: SidecarData? = null
        var failSave = false
        override fun saveSession(data: SidecarData, videoName: String, videoUri: String, fps: Double): Long? {
            if (failSave) error("database full")
            saved = data
            lastVideo = videoName to videoUri
            return 7L
        }
        var lastVideo: Pair<String, String>? = null
        val library = ArrayList<String>()
        var libraryAnswer: LibraryResult? = LibraryResult.Saved
        var libraryThrows = false
        override fun addToLibrary(videoUri: String, onResult: (LibraryResult) -> Unit) {
            library.add(videoUri)
            if (libraryThrows) error("photos unavailable")
            libraryAnswer?.let(onResult)
        }
    }

    private class FakeCamera(val rt: InlineRuntime) : CameraSource {
        override val timestampSource = "REALTIME"
        override val clockRef = 111L to 222L
        override var lastFrameSec = 3.0
        override fun cameraNsAt(sec: Double): Long? = 9_000_000_000L + (sec * 1e9).toLong()
        override fun analysisSecOfPhone(phoneNanos: Long): Double? = null
        override fun setZoom(ratio: Float) {}
        private var finished: ((RecordResult) -> Unit)? = null
        override val isRecording get() = finished != null
        var requestedName: String? = null
        var requestedAudio: Boolean? = null
        override fun startRecording(displayName: String, withAudio: Boolean, onStarted: (Double) -> Unit, onFinished: (RecordResult) -> Unit): Boolean {
            requestedName = displayName; requestedAudio = withAudio
            finished = onFinished
            onStarted(lastFrameSec)
            return true
        }
        override fun stopRecording() { /* the result comes through finish() */ }
        fun finish(uri: String?, error: Int = 0, dur: Double = 4.0) { val f = finished!!; finished = null; f(RecordResult(uri, error, dur)) }
    }

    private val noDetector = PoseDetectorFactory { _: PoseModel, _: DetectMode, _: Int, _: Boolean ->
        object : PoseDetector {
            override val delegateUsed = "CPU"
            override fun detect(image: ArgbImage, timestampMs: Long): List<Pose> = emptyList()
            override fun close() {}
        }
    }

    private val rt = InlineRuntime()
    private val fs = FakeFileSystem()
    private val host = FakeHost(fs)
    private val engine = LiveEngine(rt, noDetector, { EventDefinition.HAND_EXTREMA }, {}, {})
    private val monitor = DeviceMonitor(rt, DeviceProbe { t -> DeviceSample(t, 80, 3_000_000, 250.0, 1, null) })
    private val states = ArrayList<RecState>()
    private var gps = emptyList<GpsPoint>()
    private val cb = object : LiveRecorder.Callbacks {
        var noAudio: Boolean? = null
        override fun onState(s: RecState) { states.add(s) }
        override fun onPrepare(noAudio: Boolean) { this.noAudio = noAudio }
        override fun rowerTap(): Pt? = Pt(0.4, 0.5)
        override fun gpsPoints(): List<GpsPoint> = gps
        override fun infoText() = "info"
        val library = ArrayList<LibraryResult>()
        override fun onLibraryResult(r: LibraryResult) { library.add(r) }
    }
    private val recorder = LiveRecorder(rt, host, engine, monitor, cb)
    private val camera = FakeCamera(rt)

    private fun pose(x: Double): Pose = List(33) { Landmark(x, 0.5, 0.0, 0.9) }
    private fun frame(i: Int, t: Double) = RawFrame(i, t, listOf(pose(0.3 + 0.001 * i)))

    @Test
    fun recordingWritesTheSidecarAndSavesTheSession() {
        monitor.start()
        assertTrue(recorder.start(camera, RecState.Idle))
        assertEquals("Roei-coach-20261212-101500", camera.requestedName)
        assertEquals(true, camera.requestedAudio)
        assertTrue(states[0] is RecState.Starting)
        val rec = states[1] as RecState.Recording
        assertEquals(2000L, rec.startMs)
        assertEquals("Roei-coach-20261212-101500", rec.name)
        // a second start while recording does nothing
        assertFalse(recorder.start(camera, rec))
        // frames before the first video frame (3.0 s) are not written; the analysis window may hold older ones
        val sink = assertNotNull(engine.frameSink)
        sink(frame(0, 2.9))
        for (i in 1..20) sink(frame(i, 3.0 + i / 15.0))
        recorder.stop(camera, rec)
        assertTrue(states.last() is RecState.Saving)
        camera.finish("file:///videos/Roei-coach-20261212-101500.mp4")
        val saved = states.last() as RecState.Saved
        assertEquals(20, saved.frames)
        assertEquals(7L, saved.sessionId)
        assertEquals(4.0, saved.durationSec, 0.0)
        assertNull(engine.frameSink)
        assertEquals("Roei-coach-20261212-101500.mp4" to "file:///videos/Roei-coach-20261212-101500.mp4", host.lastVideo)
        assertEquals(listOf("Roei-coach-20261212-101500"), host.copied)
        // the sidecar on disk: the format that the gallery and the sessions read (schemaVersion 2 with clock data)
        val side = host.sidecarDir / "Roei-coach-20261212-101500.roei.json"
        assertTrue(fs.exists(side))
        val data = SidecarReader.read(fs, side)
        assertEquals(20, data.frames.size)
        assertEquals(2, data.schemaVersion)
        assertEquals("9.9.9", data.appVersion)
        assertEquals(0.4, data.rowerTap!!.x, 1e-9)
        val clock = assertNotNull(data.clock)
        assertEquals("REALTIME", clock.timestampSource)
        assertEquals(111L, clock.refElapsedRealtimeNs)
        assertEquals(9_000_000_000L + (3.0 + 1 / 15.0).let { (it * 1e9).toLong() }, clock.frame0CameraNs)
        // the raw text has the fields of the sidecar (device, video file name, device samples)
        val text = fs.read(side) { readUtf8() }
        assertTrue(text.contains("\"fileName\":\"Roei-coach-20261212-101500.mp4\""), text.take(400))
        assertTrue(text.contains("Fake Phone"))
        assertTrue(text.contains("\"batteryPct\":80"))
        assertTrue(rt.errors.isEmpty(), rt.errors.toString())
    }

    @Test
    fun gpsTrackOfAFakeSourceEndsUpInTheSidecar() {
        // the GPS chain of Live: fixes of the platform source, smoothed and recorded as GpsPoints (a boat at 4 m/s)
        val track = GpsTrack()
        for (i in 0 until 5) track.record(GpsFix(i.toDouble(), 4.0, 5.0, 52.0 + i * 3.6e-5, 4.9), i.toDouble())
        gps = track.points()
        monitor.start()
        recorder.start(camera, RecState.Idle)
        val rec = states.last() as RecState.Recording
        val sink = assertNotNull(engine.frameSink)
        for (i in 1..5) sink(frame(i, 3.0 + i / 15.0))
        recorder.stop(camera, rec)
        camera.finish("file:///videos/Roei-coach-20261212-101500.mp4")
        val data = SidecarReader.read(fs, host.sidecarDir / "Roei-coach-20261212-101500.roei.json")
        assertEquals(5, data.gps.size)
        assertEquals(3.0, data.gps[3].t, 1e-9)
        assertEquals(4.0, data.gps[3].speedMps!!, 1e-9)
        assertEquals(5.0, data.gps[3].accuracyM!!, 1e-9)
        assertEquals(52.0 + 3 * 3.6e-5, data.gps[3].lat, 1e-9)
        // the smoothed reading of the same points, as the gallery shows it on playback
        assertEquals(125.0, GpsPlayback.at(data.gps, 4.0).splitSec!!, 1e-9)
    }

    @Test
    fun aRecordingWithoutGpsIsValid() {
        monitor.start()
        recorder.start(camera, RecState.Idle)
        val rec = states.last() as RecState.Recording
        val sink = assertNotNull(engine.frameSink)
        for (i in 1..5) sink(frame(i, 3.0 + i / 15.0))
        recorder.stop(camera, rec)
        camera.finish("file:///videos/Roei-coach-20261212-101500.mp4")
        val data = SidecarReader.read(fs, host.sidecarDir / "Roei-coach-20261212-101500.roei.json")
        assertTrue(data.gps.isEmpty())
        assertEquals(5, data.frames.size)
        assertNull(GpsPlayback.at(data.gps, 1.0).speedMps)
    }

    @Test
    fun theVideoIsAddedToTheLibraryAfterTheSessionIsStored() {
        recorder.start(camera, RecState.Idle)
        camera.finish("file:///v.mp4")
        assertEquals(listOf("file:///v.mp4"), host.library)
        assertEquals(listOf(LibraryResult.Saved), cb.library)
        // after the Saved state, never before
        assertTrue(states.last() is RecState.Saved)
    }

    @Test
    fun aRefusedLibraryDoesNotAffectTheSessionAndIsReported() {
        host.libraryAnswer = LibraryResult.Denied
        recorder.start(camera, RecState.Idle)
        camera.finish("file:///v.mp4")
        assertEquals(7L, (states.last() as RecState.Saved).sessionId)
        assertEquals(listOf(LibraryResult.Denied), cb.library)
    }

    @Test
    fun aLibraryThatThrowsDoesNotBreakTheSavedRecording() {
        host.libraryThrows = true
        recorder.start(camera, RecState.Idle)
        camera.finish("file:///v.mp4")
        assertEquals(7L, (states.last() as RecState.Saved).sessionId)
        assertTrue(rt.errors.any { it.contains("library") })
    }

    @Test
    fun aFailedRecordingIsNotAddedToTheLibrary() {
        recorder.start(camera, RecState.Idle)
        camera.finish(null, error = 5)
        assertTrue(host.library.isEmpty())
    }

    @Test
    fun withoutMicrophonePermissionTheRecordingHasNoSound() {
        host.audio = false
        assertTrue(recorder.start(camera, RecState.Idle))
        assertEquals(false, camera.requestedAudio)
        assertEquals(true, cb.noAudio)
    }

    @Test
    fun aFailedRecordingRemovesTheSidecarAndReportsTheCode() {
        recorder.start(camera, RecState.Idle)
        camera.finish(null, error = 5)
        val failed = states.last() as RecState.Failed
        assertEquals("code 5", failed.reason)
        assertFalse(fs.exists(host.sidecarDir / "Roei-coach-20261212-101500.roei.json"))
    }

    @Test
    fun aSessionThatCannotBeSavedStillGivesASavedRecordingWithoutId() {
        host.failSave = true
        recorder.start(camera, RecState.Idle)
        engine.frameSink!!.invoke(frame(0, 3.5))
        camera.finish("file:///v.mp4")
        val saved = states.last() as RecState.Saved
        assertNull(saved.sessionId)
        assertEquals(1, saved.frames)
        assertTrue(rt.errors.any { it.contains("saving session") })
    }

    @Test
    fun hooksSeeTheStartAndTheEnd() {
        val seen = ArrayList<String>()
        recorder.hooks = object : LiveRecordHooks {
            override fun onStarted(name: String, sidecarDir: Path) { seen.add("start $name $sidecarDir") }
            override fun onFinished(name: String, ok: Boolean, sessionId: Long?) { seen.add("end $name $ok $sessionId") }
        }
        recorder.start(camera, RecState.Idle)
        camera.finish("file:///v.mp4")
        assertEquals(listOf("start Roei-coach-20261212-101500 /sidecars", "end Roei-coach-20261212-101500 true 7"), seen)
    }

    @Test
    fun deviceMonitorSamplesAndComputesConsumption() {
        monitor.start()
        rt.nowNs += 10_000_000_000L
        monitor.sample()
        assertEquals(2, monitor.samplesSnapshot().size)
        assertEquals(0.0, monitor.consumedMah()!!, 1e-9)
        assertEquals("licht", DeviceMonitor.thermalName(monitor.last()!!.thermalStatus))
        assertEquals(10.0, monitor.last()!!.tSec, 1e-9)
    }
}

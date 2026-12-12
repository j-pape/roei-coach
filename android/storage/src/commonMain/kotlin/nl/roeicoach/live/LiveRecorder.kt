package nl.roeicoach.live

import nl.roeicoach.core.Pt
import okio.FileSystem
import okio.Path

sealed interface RecState {
    data object Idle : RecState
    /** Recording requested, the camera does not have the first frame yet (a few seconds on a slow camera). */
    data object Starting : RecState
    class Recording(val startMs: Long, val name: String) : RecState
    data object Saving : RecState
    /** Saved; `sessionId` = the session in the list (null if saving that failed). */
    class Saved(val name: String, val frames: Int, val durationSec: Double = 0.0, val sessionId: Long? = null) : RecState
    class Failed(val reason: String) : RecState
}

/** Hooks for whoever wants to save more besides the video and the sidecar (the Ergometer mode: the erg log under the same name). */
interface LiveRecordHooks {
    /** The recording has started (first video frame); `name` is the file name without extension (also of the sidecar). */
    fun onStarted(name: String, sidecarDir: Path)

    /** The sidecar is there (or the recording failed: `ok` = false); `sessionId` is the saved session, or null. */
    fun onFinished(name: String, ok: Boolean, sessionId: Long?)
}

/** The outcome of adding a recording to the phone's photo library. */
enum class LibraryResult { Saved, Denied, Failed }

/** What the recorder needs from the platform: where the sidecar goes, who the app and the device are, and how a session is saved. */
interface LiveRecorderHost {
    val fileSystem: FileSystem
    /** Folder for the sidecars (`<name>.roei.json`) and the erg logs of live recordings. */
    val sidecarDir: Path
    /** A new recording name without extension, e.g. `Roei-coach-20261202-120000` (local time). */
    fun newName(): String
    fun hasAudioPermission(): Boolean
    val appVersion: String
    val appBuild: String
    /** E.g. "samsung SM-S911B" or "Apple iPhone14,2". */
    val deviceName: String
    /** E.g. "16 (API 36)" or "iOS 17.5". */
    val osVersion: String
    /** A copy of the sidecar where the coach sees it (Android: Documents/Roei-coach); iOS: nothing. */
    fun copySidecarToDocuments(file: Path, name: String)
    /** Turns the sidecar into a session in the list (runs the calculation core; blocking, called on the saving thread). Returns the session id; throws on failure. */
    fun saveSession(data: SidecarData, videoName: String, videoUri: String, fps: Double): Long?
    /**
     * Called after the session is stored: put a copy of the video where the coach sees it in the phone's gallery. Android: nothing (the video is recorded straight into MediaStore);
     * iOS: the Photos library, add-only. May be asynchronous (permission prompt); `onResult` comes at most once. A failure never affects the session.
     */
    fun addToLibrary(videoUri: String, onResult: (LibraryResult) -> Unit) {}
}

/**
 * Recording and sidecar logic of the live mode (extracted from `LiveViewModel` so that the Ergometer mode can share it without a second model): video via the [CameraSource], per frame the
 * sidecar ([SidecarWriter], now with the clock data of schemaVersion 2), then the session in the analysis list. The state goes via `Callbacks`.
 * Common code since phase 9c-4 (Android and iOS record and save the same way).
 */
class LiveRecorder(private val rt: LiveRuntime, private val host: LiveRecorderHost, private val engine: LiveEngine, private val device: DeviceMonitor, private val cb: Callbacks) {
    interface Callbacks {
        fun onState(s: RecState)

        /** Just before starting: `noAudio` = no microphone permission. The caller clears its GPS points here, among other things. */
        fun onPrepare(noAudio: Boolean)
        fun rowerTap(): Pt?
        fun gpsPoints(): List<GpsPoint>
        fun infoText(): String

        /** The outcome of [LiveRecorderHost.addToLibrary]; from any thread. */
        fun onLibraryResult(r: LibraryResult) {}
    }

    var hooks: LiveRecordHooks? = null
    private var writer: SidecarWriter? = null
    private var headerDone = false
    private var camera: CameraSource? = null
    private var startFrameSec: Double? = null

    val sidecarDir: Path get() = host.sidecarDir

    fun start(cam: CameraSource, current: RecState): Boolean {
        if (current is RecState.Recording || current is RecState.Saving || current is RecState.Starting) return false
        val name = host.newName()
        val w = SidecarWriter(host.fileSystem, sidecarDir / "$name.roei.json")
        writer = w
        camera = cam
        headerDone = false
        val audio = host.hasAudioPermission()
        cb.onPrepare(!audio)
        cb.onState(RecState.Starting)
        val ok = cam.startRecording(
            name, audio,
            onStarted = { startFrameSec ->
                this.startFrameSec = startFrameSec
                cb.onState(RecState.Recording(rt.elapsedMs(), name))
                hooks?.onStarted(name, sidecarDir)
                engine.frameSink = { raw ->
                    if (raw.timeSec >= startFrameSec) {
                        if (!headerDone) { headerDone = true; w.begin(header(name, raw.timeSec)) }
                        w.addFrame(raw)
                    }
                }
            },
            onFinished = { res -> finish(res, w, name) },
        )
        if (!ok) { w.abort(); writer = null; cb.onState(RecState.Idle); return false }
        return true
    }

    fun stop(cam: CameraSource, current: RecState) {
        if (current is RecState.Recording) { cb.onState(RecState.Saving); cam.stopRecording() }
    }

    private fun header(name: String, firstFrameSec: Double?): SidecarWriter.Header {
        val vi = engine.videoInfo
        val cam = camera
        val frame0 = if (cam != null && firstFrameSec != null) cam.cameraNsAt(firstFrameSec) else null
        val clock = frame0?.let { SidecarClock(it, cam!!.timestampSource, cam.clockRef.first, cam.clockRef.second) }
        return SidecarWriter.Header(
            "Roei-coach", host.appVersion, host.appBuild, host.deviceName, host.osVersion,
            "$name.mp4", vi?.width ?: 0, vi?.height ?: 0, vi?.rotation ?: 0, engine.targetFps, cb.rowerTap(), null, engine.delegateUsed, clock,
        )
    }

    private fun finish(res: RecordResult, w: SidecarWriter, name: String) {
        engine.frameSink = null
        rt.logInfo("REC_FINALIZE uri=${res.uri} error=${res.error} dur=${res.durationSec}")
        val uri = res.uri
        if (uri == null) {
            w.abort(); writer = null
            cb.onState(RecState.Failed("code ${res.error}"))
            hooks?.onFinished(name, false, null)
            return
        }
        cb.onState(RecState.Saving)
        rt.startThread("live-sidecar", LiveThreadKind.Worker, daemon = false) {
            try {
                // no frame processed at all (e.g. no rower chosen yet): the clock then follows from the start time of the recording
                if (!headerDone) w.begin(header(name, startFrameSec))
                val zero = w.zeroTime ?: 0.0
                val strokes = engine.sessionStrokesSnapshot().filter { it.catchTimeSec >= zero && it.nextCatchTimeSec <= zero + res.durationSec + 1.0 }
                w.finish(
                    SidecarWriter.Footer(
                        strokes, cb.gpsPoints(), null, "none", null, 0, res.durationSec,
                        cb.infoText(), mapOf("avgMsPerFrame" to engine.governor.avgMs, "analysisFps" to engine.governor.fps, "framesDropped" to engine.stats.framesDropped.toDouble()), device.samplesSnapshot(),
                    ),
                )
                val frames = w.frameCount
                val sideFile = sidecarDir / "$name.roei.json"
                host.copySidecarToDocuments(sideFile, name)
                writer = null
                rt.logInfo("REC_SIDECAR_SAVED $name frames=$frames")
                // the recording becomes a session in the analysis list (raw frames through the calculation core, saved in Room)
                var id: Long? = null
                try {
                    val data = SidecarReader.read(host.fileSystem, sideFile)
                    val fps = if (data.frames.size > 1) (data.frames.size - 1) / (data.frames.last().timeSec - data.frames.first().timeSec).coerceAtLeast(1e-3) else 30.0
                    id = host.saveSession(data, "$name.mp4", uri, fps)
                    rt.logInfo("SESSION_SAVED id=$id live=$name")
                } catch (e: Throwable) {
                    rt.logError("saving session (live) failed", e)
                }
                hooks?.onFinished(name, true, id)
                cb.onState(RecState.Saved(name, frames, res.durationSec, id))
                // after the session is stored: the copy for the phone's gallery; whatever happens there, the recording stays saved
                try { host.addToLibrary(uri) { r -> cb.onLibraryResult(r) } } catch (e: Throwable) { rt.logError("adding the recording to the library failed", e) }
            } catch (e: Throwable) {
                rt.logError("saving sidecar failed", e)
                hooks?.onFinished(name, false, null)
                cb.onState(RecState.Failed(e.message ?: "zijspoor"))
            }
        }
    }
}

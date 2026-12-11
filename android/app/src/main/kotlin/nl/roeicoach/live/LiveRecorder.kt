package nl.roeicoach.live

import android.app.Application
import android.content.ContentValues
import android.os.Build
import android.provider.MediaStore
import android.os.SystemClock
import nl.roeicoach.BuildConfig
import nl.roeicoach.core.Pt
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Hooks for whoever wants to save more besides the video and the sidecar (the Ergometer mode: the erg log under the same name). */
interface RecordHooks {
    /** The recording has started (first video frame); `name` is the file name without extension (also of the sidecar). */
    fun onStarted(name: String, sidecarDir: File)

    /** The sidecar is there (or the recording failed: `ok` = false); `sessionId` is the saved session, or null. */
    fun onFinished(name: String, ok: Boolean, sessionId: Long?)
}

/**
 * Recording and sidecar logic of the live mode (extracted from [LiveViewModel] so that the Ergometer mode can share it without a second model): video via [LiveCamera], per frame the
 * sidecar ([SidecarWriter], now with the clock data of schemaVersion 2), then the session in the analysis list. The behaviour of Live is unchanged; the state goes via `Callbacks`.
 */
class LiveRecorder(private val app: Application, private val engine: LiveEngine, private val device: DeviceMonitor, private val cb: Callbacks) {
    interface Callbacks {
        fun onState(s: RecState)

        /** Just before starting: `noAudio` = no microphone permission. The caller clears its GPS points here, among other things. */
        fun onPrepare(noAudio: Boolean)
        fun rowerTap(): Pt?
        fun gpsPoints(): List<GpsPoint>
        fun infoText(): String
    }

    var hooks: RecordHooks? = null
    private var writer: SidecarWriter? = null
    private var headerDone = false
    private var camera: LiveCamera? = null
    private var startFrameSec: Double? = null

    val sidecarDir: File get() = File(app.getExternalFilesDir(null), "sidecars")

    fun start(cam: LiveCamera, current: RecState): Boolean {
        if (current is RecState.Recording || current is RecState.Saving || current is RecState.Starting) return false
        val name = "Roei-coach-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val w = SidecarWriter(File(sidecarDir, "$name.roei.json"))
        writer = w
        camera = cam
        headerDone = false
        val audio = app.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED
        cb.onPrepare(!audio)
        cb.onState(RecState.Starting)
        val ok = cam.startRecording(
            name, audio,
            onStarted = { startFrameSec ->
                this.startFrameSec = startFrameSec
                cb.onState(RecState.Recording(SystemClock.elapsedRealtime(), name))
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

    fun stop(cam: LiveCamera, current: RecState) {
        if (current is RecState.Recording) { cb.onState(RecState.Saving); cam.stopRecording() }
    }

    private fun header(name: String, firstFrameSec: Double?): SidecarWriter.Header {
        val vi = engine.videoInfo
        val cam = camera
        val frame0 = if (cam != null && firstFrameSec != null) cam.cameraNsAt(firstFrameSec) else null
        val clock = frame0?.let { SidecarClock(it, cam!!.timestampSource, cam.clockRef.first, cam.clockRef.second) }
        return SidecarWriter.Header(
            "Roei-coach", BuildConfig.VERSION_NAME, BuildConfig.BUILD_TIME, "${Build.MANUFACTURER} ${Build.MODEL}", "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            "$name.mp4", vi?.width ?: 0, vi?.height ?: 0, vi?.rotation ?: 0, engine.targetFps, cb.rowerTap(), null, engine.delegateUsed, clock,
        )
    }

    private fun finish(res: LiveCamera.RecordResult, w: SidecarWriter, name: String) {
        engine.frameSink = null
        android.util.Log.i("RoeiCoach", "REC_FINALIZE uri=${res.uri} error=${res.error} dur=${res.durationSec}")
        if (res.uri == null) {
            w.abort(); writer = null
            cb.onState(RecState.Failed("code ${res.error}"))
            hooks?.onFinished(name, false, null)
            return
        }
        cb.onState(RecState.Saving)
        Thread({
            try {
                // no frame processed at all (e.g. no rower chosen yet): the clock then follows from the start time of the recording
                if (!headerDone) w.begin(header(name, startFrameSec))
                val zero = w.zeroTime ?: 0.0
                val strokes = synchronized(engine.sessionStrokes) { engine.sessionStrokes.filter { it.catchTimeSec >= zero && it.nextCatchTimeSec <= zero + res.durationSec + 1.0 }.toList() }
                w.finish(
                    SidecarWriter.Footer(
                        strokes, cb.gpsPoints(), null, "none", null, 0, res.durationSec,
                        cb.infoText(), mapOf("avgMsPerFrame" to engine.governor.avgMs, "analysisFps" to engine.governor.fps, "framesDropped" to engine.stats.framesDropped.toDouble()), synchronized(device.samples) { device.samples.toList() },
                    ),
                )
                val frames = w.frameCount
                val sideFile = File(sidecarDir, "$name.roei.json")
                copyToDocuments(sideFile, name)
                writer = null
                android.util.Log.i("RoeiCoach", "REC_SIDECAR_SAVED $name frames=$frames")
                // the recording becomes a session in the analysis list (raw frames through the calculation core, saved in Room)
                var id: Long? = null
                try {
                    val data = SidecarReader.read(sideFile)
                    val fps = if (data.frames.size > 1) (data.frames.size - 1) / (data.frames.last().timeSec - data.frames.first().timeSec).coerceAtLeast(1e-3) else 30.0
                    id = kotlinx.coroutines.runBlocking { nl.roeicoach.data.SessionRecorder.saveLive(app, data, "$name.mp4", res.uri.toString(), fps) }
                    android.util.Log.i("RoeiCoach", "SESSION_SAVED id=$id live=$name")
                } catch (e: Throwable) {
                    android.util.Log.e("RoeiCoach", "saving session (live) failed", e)
                }
                hooks?.onFinished(name, true, id)
                cb.onState(RecState.Saved(name, frames, res.durationSec, id))
            } catch (e: Throwable) {
                android.util.Log.e("RoeiCoach", "saving sidecar failed", e)
                hooks?.onFinished(name, false, null)
                cb.onState(RecState.Failed(e.message ?: "zijspoor"))
            }
        }, "live-sidecar").start()
    }

    /** Copy of the sidecar in Documents/Roei-coach (visible to the coach), next to the MP4 in Movies/Roei-coach. */
    private fun copyToDocuments(file: File, name: String) {
        try {
            val cv = ContentValues().apply {
                put(MediaStore.Files.FileColumns.DISPLAY_NAME, "$name.roei.json")
                put(MediaStore.Files.FileColumns.MIME_TYPE, "application/json")
                put(MediaStore.Files.FileColumns.RELATIVE_PATH, "Documents/Roei-coach")
            }
            val uri = app.contentResolver.insert(MediaStore.Files.getContentUri("external"), cv) ?: return
            app.contentResolver.openOutputStream(uri)?.use { o -> file.inputStream().use { it.copyTo(o) } }
        } catch (e: Exception) {
            android.util.Log.w("RoeiCoach", "copying sidecar to Documents failed", e)
        }
    }
}

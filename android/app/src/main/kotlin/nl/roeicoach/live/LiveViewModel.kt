package nl.roeicoach.live

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import nl.roeicoach.core.Pt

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

/**
 * State of the live mode: engine (analysis), GPS, recording and settings. Survives screen rotation; the camera itself is
 * attached and detached by the screen (lifecycle).
 */
class LiveViewModel(private val app: Application) : AndroidViewModel(app) {
    /** Is the live mode open (like `galleryOpen`). */
    var liveOpen by mutableStateOf(false)

    // ---- display ----
    var view by mutableStateOf<LiveView?>(null)
    var lastCatchMs by mutableLongStateOf(0L)
    var lastFinishMs by mutableLongStateOf(0L)
    var lostNotice by mutableStateOf(false)
    var rowerTap by mutableStateOf<Pt?>(null)
    var gps by mutableStateOf(GpsReading.NONE)
    var gpsDenied by mutableStateOf(false)
    var rec by mutableStateOf<RecState>(RecState.Idle)
    var caps by mutableStateOf<CameraCaps?>(null)
    var cameraError by mutableStateOf<String?>(null)
    var zoom by mutableStateOf(1f)
    var recNoAudio by mutableStateOf(false)
    /** Screen rotation as used by the camera (for the Analyse-info). */
    var displayRotationText = "-"
    /** Debug: a video file plays as the camera source (see [LiveReplay]); the screen then uses no camera. */
    var replay by mutableStateOf(false)
    var replayFrame by mutableStateOf<Bitmap?>(null)

    // ---- settings (SharedPreferences "live") ----
    private val prefs = app.getSharedPreferences("live", Context.MODE_PRIVATE)
    var lensId by mutableStateOf(prefs.getString("lens", null))
    var record4k by mutableStateOf(prefs.getBoolean("4k", false))
    var stabilization by mutableStateOf(prefs.getBoolean("stab", true))
    /** Off by default in this version. */
    var autoZoom by mutableStateOf(prefs.getBoolean("autozoom", false))
    var showDebug by mutableStateOf(prefs.getBoolean("debug", nl.roeicoach.analysis.AnalysisInfo.isDebuggable(app)))
    fun saveSettings() {
        prefs.edit().putString("lens", lensId).putBoolean("4k", record4k).putBoolean("stab", stabilization).putBoolean("autozoom", autoZoom).putBoolean("debug", showDebug).apply()
    }

    // ---- engine, GPS ----
    val engine = LiveEngine(app, ::onView, ::onEvent)
    private val smoother = SpeedSmoother()
    private val gpsTracker = GpsTracker(app) { fix, loc -> onFix(fix, loc) }
    private val gpsPoints = ArrayList<GpsPoint>()
    private var recStartElapsedMs = 0L
    val autoZoomCtl = AutoZoom()
    @Volatile var currentZoom = 1f
    var zoomSetter: ((Float) -> Unit)? = null

    val device = DeviceMonitor(app)
    private var started = false
    fun enter() {
        if (started) return
        started = true
        engine.start()
        device.start()
    }

    fun exit() {
        if (!started) return
        started = false
        stopGps()
        device.stop()
        engine.stop()
        view = null
        rowerTap = null
        lostNotice = false
    }

    override fun onCleared() { exit() }

    private fun onView(v: LiveView) {
        view = v
        if (autoZoom) {
            val z = autoZoomCtl.update(SystemClock.elapsedRealtime(), v.torsoPx, currentZoom.toDouble(), caps?.minZoom?.toDouble() ?: 1.0, caps?.maxZoom?.toDouble() ?: 1.0)
            if (z != null) zoomSetter?.invoke(z.toFloat())
        }
    }

    private fun onEvent(e: LiveEvent) {
        when (e) {
            is LiveEvent.Catch -> lastCatchMs = SystemClock.uptimeMillis()
            is LiveEvent.Finish -> lastFinishMs = SystemClock.uptimeMillis()
            LiveEvent.Lost -> { lostNotice = true; rowerTap = null }
            LiveEvent.Started -> lostNotice = false
            is LiveEvent.AutoSelected -> { rowerTap = Pt(e.x, e.y); lostNotice = false }
            LiveEvent.ViewChanged -> { rowerTap = null; lostNotice = false }
        }
    }

    fun onTapRower(x: Double, y: Double) {
        rowerTap = Pt(x, y)
        lostNotice = false
        engine.selectRower(x, y)
    }

    fun clearRower() { rowerTap = null; engine.clearSelection(); view = null }

    /** Zoom steps and pinch: the analysis then starts over (the boat displacement is no longer comparable). */
    fun onZoomChanged(newZoom: Float) {
        val old = currentZoom
        currentZoom = newZoom
        zoom = newZoom
        if (old > 0 && kotlin.math.abs(newZoom / old - 1f) > 0.02f) engine.viewChanged((newZoom / old).toDouble())
    }

    // ---- GPS ----
    fun startGps(granted: Boolean) {
        gpsDenied = !granted
        if (!granted) { gps = GpsReading.NONE; return }
        gpsTracker.start()
    }

    fun stopGps() { gpsTracker.stop() }

    private fun onFix(fix: GpsFix, loc: android.location.Location) {
        smoother.add(fix)
        gps = smoother.reading(GpsTracker.nowSec())
        if (rec is RecState.Recording) {
            val t = (SystemClock.elapsedRealtime() - recStartElapsedMs) / 1000.0
            synchronized(gpsPoints) { gpsPoints.add(GpsPoint(t, fix.lat, fix.lon, fix.speedMps, fix.accuracyM)) }
        }
    }

    /** Every second: ageing of the GPS value ("GPS zwak" if no new fix arrives). */
    fun tickGps() {
        if (gpsDenied) return
        gps = smoother.reading(GpsTracker.nowSec())
    }

    // ---- recording (logic in LiveRecorder; the state goes via these callbacks) ----
    val recorder = LiveRecorder(app, engine, device, object : LiveRecorder.Callbacks {
        override fun onState(s: RecState) {
            if (s is RecState.Recording) recStartElapsedMs = s.startMs
            rec = s
        }
        override fun onPrepare(noAudio: Boolean) { synchronized(gpsPoints) { gpsPoints.clear() }; recNoAudio = noAudio }
        override fun rowerTap(): Pt? = this@LiveViewModel.rowerTap
        override fun gpsPoints(): List<GpsPoint> = synchronized(this@LiveViewModel.gpsPoints) { this@LiveViewModel.gpsPoints.toList() }
        override fun infoText(): String = LiveInfo.text(app, this@LiveViewModel)
    })

    fun startRecording(cam: LiveCamera): Boolean = recorder.start(cam, rec)

    fun stopRecording(cam: LiveCamera) = recorder.stop(cam, rec)

    fun dismissRec() { if (rec !is RecState.Recording && rec !is RecState.Saving && rec !is RecState.Starting) rec = RecState.Idle }
}

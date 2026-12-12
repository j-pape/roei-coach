package nl.roeicoach.live

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.ViewModel
import nl.roeicoach.analysis.PoseDetectorFactory
import nl.roeicoach.core.Pt
import nl.roeicoach.ui.AppSettings
import nl.roeicoach.ui.KeyValueStore
import kotlin.concurrent.Volatile
import kotlin.math.abs

/** What the platform tells about the app and the device, for the analysis info (Android: BuildConfig and Build; iOS: the Info.plist and uname). */
/** `osApi` = the Android API level; null on iOS (the info line then names iOS instead of Android). */
class LiveDeviceInfo(val appVersion: String, val appBuild: String, val manufacturer: String, val model: String, val osRelease: String, val osApi: Int?)

/** Everything the live ViewModel needs from the platform (phase 9c-4): see the Android and iOS implementations (`AndroidLiveHost`, `IosLiveHost`). */
interface LiveHost {
    val runtime: LiveRuntime
    val detectors: PoseDetectorFactory
    /** The camera settings ("live": lens, 4K, stabilisation, auto-zoom, debug): SharedPreferences on Android, NSUserDefaults on iOS. */
    val prefs: KeyValueStore
    val isDebuggable: Boolean
    val recorderHost: LiveRecorderHost
    val deviceProbe: DeviceProbe
    val deviceInfo: LiveDeviceInfo
    /** Does Live try the GPU for the pose? Android: never (as before); iOS: the setting, which defaults to on. */
    fun livePreferGpu(): Boolean = false
    /** Null if there is no GPS on this platform. */
    fun newGps(onFix: (GpsFix) -> Unit): LiveGps?
}

/**
 * State of the live mode: engine (analysis), GPS, recording and settings. Survives screen rotation; the camera itself is
 * attached and detached by the screen (lifecycle). Common code since phase 9c-4 (before: `AndroidViewModel` in :app).
 */
class LiveViewModel(val host: LiveHost, val settings: AppSettings) : ViewModel() {
    private val rt = host.runtime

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
    /** Debug: a video file plays as the camera source (Android `LiveReplay`, iOS `DebugVideoCameraSource`); the screen then uses no camera. */
    var replay by mutableStateOf(false)
    var replayFrame by mutableStateOf<ImageBitmap?>(null)

    // ---- settings (prefs "live") ----
    private val prefs = host.prefs
    var lensId by mutableStateOf(prefs.getString("lens"))
    var record4k by mutableStateOf(prefs.getBoolean("4k", false))
    var stabilization by mutableStateOf(prefs.getBoolean("stab", true))
    /** Off by default in this version. */
    var autoZoom by mutableStateOf(prefs.getBoolean("autozoom", false))
    var showDebug by mutableStateOf(prefs.getBoolean("debug", host.isDebuggable))
    fun saveSettings() {
        lensId?.let { prefs.putString("lens", it) }
        prefs.putBoolean("4k", record4k); prefs.putBoolean("stab", stabilization); prefs.putBoolean("autozoom", autoZoom); prefs.putBoolean("debug", showDebug)
    }

    // ---- engine, GPS ----
    val engine = LiveEngine(rt, host.detectors, { settings.eventDefinition }, ::onView, ::onEvent) { host.livePreferGpu() }
    private val track = GpsTrack()
    private val gpsTracker: LiveGps? = host.newGps { fix -> onFix(fix) }
    private val gpsLock = rt.newLock()
    private var recStartElapsedMs = 0L
    val autoZoomCtl = AutoZoom()
    @Volatile var currentZoom = 1f
    var zoomSetter: ((Float) -> Unit)? = null

    val device = DeviceMonitor(rt, host.deviceProbe)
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
            val z = autoZoomCtl.update(rt.elapsedMs(), v.torsoPx, currentZoom.toDouble(), caps?.minZoom?.toDouble() ?: 1.0, caps?.maxZoom?.toDouble() ?: 1.0)
            if (z != null) zoomSetter?.invoke(z.toFloat())
        }
    }

    private fun onEvent(e: LiveEvent) {
        when (e) {
            is LiveEvent.Catch -> lastCatchMs = rt.elapsedMs()
            is LiveEvent.Finish -> lastFinishMs = rt.elapsedMs()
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
        if (old > 0 && abs(newZoom / old - 1f) > 0.02f) engine.viewChanged((newZoom / old).toDouble())
    }

    // ---- GPS ----
    fun startGps(granted: Boolean) {
        gpsDenied = !granted
        if (!granted) { gps = GpsReading.NONE; return }
        gpsTracker?.start()
    }

    fun stopGps() { gpsTracker?.stop() }

    private fun nowSec() = rt.elapsedNs() / 1e9

    private fun onFix(fix: GpsFix) {
        gps = track.onFix(fix, nowSec())
        if (rec is RecState.Recording) {
            val t = (rt.elapsedMs() - recStartElapsedMs) / 1000.0
            gpsLock.withLock { track.record(fix, t) }
        }
    }

    /** Every second: ageing of the GPS value ("GPS zwak" if no new fix arrives). */
    fun tickGps() {
        if (gpsDenied) return
        gps = track.reading(nowSec())
    }

    // ---- recording (logic in LiveRecorder; the state goes via these callbacks) ----
    val recorder = LiveRecorder(rt, host.recorderHost, engine, device, object : LiveRecorder.Callbacks {
        override fun onState(s: RecState) {
            if (s is RecState.Recording) recStartElapsedMs = s.startMs
            rec = s
        }
        override fun onPrepare(noAudio: Boolean) { gpsLock.withLock { track.clear() }; recNoAudio = noAudio }
        override fun rowerTap(): Pt? = this@LiveViewModel.rowerTap
        override fun gpsPoints(): List<GpsPoint> = gpsLock.withLock { track.points() }
        override fun infoText(): String = LiveInfo.text(this@LiveViewModel)
        override fun onLibraryResult(r: LibraryResult) { this@LiveViewModel.handleLibraryResult(r) }
    })

    /** The recording could not be added to the photo library because the permission is refused: shown once (not again after it was closed), with a way to the settings. */
    var libraryNotice by mutableStateOf(false)
        private set

    private fun handleLibraryResult(r: LibraryResult) {
        if (r == LibraryResult.Denied && !prefs.getBoolean("photosNoticeShown", false)) { prefs.putBoolean("photosNoticeShown", true); libraryNotice = true }
    }

    fun dismissLibraryNotice() { libraryNotice = false }

    fun startRecording(cam: CameraSource): Boolean = recorder.start(cam, rec)

    fun stopRecording(cam: CameraSource) = recorder.stop(cam, rec)

    fun dismissRec() { if (rec !is RecState.Recording && rec !is RecState.Saving && rec !is RecState.Starting) rec = RecState.Idle }
}

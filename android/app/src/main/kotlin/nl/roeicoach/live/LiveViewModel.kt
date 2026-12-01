package nl.roeicoach.live

import android.app.Application
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.SystemClock
import android.provider.MediaStore
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import nl.roeicoach.BuildConfig
import nl.roeicoach.core.Pt
import nl.roeicoach.gallery.LegMode
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

sealed interface RecState {
    data object Idle : RecState
    /** Opname aangevraagd, de camera heeft nog niet het eerste beeld (op een trage camera enkele seconden). */
    data object Starting : RecState
    class Recording(val startMs: Long, val name: String) : RecState
    data object Saving : RecState
    class Saved(val name: String, val frames: Int, val durationSec: Double = 0.0) : RecState
    class Failed(val reason: String) : RecState
}

/**
 * Toestand van de live-stand: engine (analyse), GPS, opname en instellingen. Leeft over het draaien van het scherm heen; de camera zelf wordt
 * door het scherm aan- en losgekoppeld (lifecycle).
 */
class LiveViewModel(private val app: Application) : AndroidViewModel(app) {
    /** Staat de live-stand open (zoals `galleryOpen`). */
    var liveOpen by mutableStateOf(false)

    // ---- weergave ----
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
    var frozen by mutableStateOf<Bitmap?>(null)
    /** Het zojuist aangewezen voetenbord (genormaliseerd in het getoonde beeld), een paar seconden als richtkruis getoond; null = niets. */
    var footMarker by mutableStateOf<Pt?>(null)
    private var frozenAtSec = 0.0
    var recNoAudio by mutableStateOf(false)
    /** Schermdraaiing zoals de camera die gebruikt (voor de Analyse-info). */
    var displayRotationText = "-"
    /** Debug: benchmark met de echte camera en een vast kader (zie [LiveBench]). */
    var bench by mutableStateOf<BenchConfig?>(null)
    /** Debug: een videobestand speelt als camerabron (zie [LiveReplay]); het scherm gebruikt dan geen camera. */
    var replay by mutableStateOf(false)
    var replayFrame by mutableStateOf<Bitmap?>(null)

    // ---- instellingen (SharedPreferences "live") ----
    private val prefs = app.getSharedPreferences("live", Context.MODE_PRIVATE)
    var lensId by mutableStateOf(prefs.getString("lens", null))
    var record4k by mutableStateOf(prefs.getBoolean("4k", false))
    var stabilization by mutableStateOf(prefs.getBoolean("stab", true))
    /** Standaard uit in deze versie. */
    var autoZoom by mutableStateOf(prefs.getBoolean("autozoom", false))
    var showDebug by mutableStateOf(prefs.getBoolean("debug", nl.roeicoach.analysis.AnalysisInfo.isDebuggable(app)))
    /** Standaard hybride (besluit coach). */
    var legMode by mutableStateOf(LegMode.Hybrid)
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
            LiveEvent.Lost -> { lostNotice = true; rowerTap = null; footMarker = null }
            LiveEvent.Started -> lostNotice = false
            LiveEvent.ViewChanged -> { rowerTap = null; lostNotice = false; footMarker = null }
        }
    }

    fun onTapRower(x: Double, y: Double) {
        frozen?.let {
            // bevroren beeld: deze tik wijst het voetenbord aan
            engine.seedFoot(Pt(x, y), frozenAtSec)
            footMarker = Pt(x, y)
            frozen = null
            return
        }
        rowerTap = Pt(x, y)
        lostNotice = false
        engine.selectRower(x, y)
    }

    fun clearRower() { rowerTap = null; footMarker = null; engine.clearSelection(); view = null }

    fun freeze(bitmap: Bitmap?) { if (bitmap != null) { frozenAtSec = view?.timeSec ?: 0.0; frozen = bitmap } }
    fun unfreeze() { frozen = null }

    /** Zoomstappen en pinch: de analyse begint dan opnieuw (de bootverplaatsing is niet meer vergelijkbaar). */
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

    /** Elke seconde: veroudering van de GPS-waarde ("GPS zwak" als er geen nieuwe fix komt). */
    fun tickGps() {
        if (gpsDenied) return
        gps = smoother.reading(GpsTracker.nowSec())
    }

    // ---- opname ----
    private var writer: SidecarWriter? = null
    private var headerDone = false
    private var recName = ""

    fun startRecording(cam: LiveCamera): Boolean {
        if (rec is RecState.Recording || rec is RecState.Saving || rec is RecState.Starting) return false
        val name = "Roei-coach-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        recName = name
        val dir = File(app.getExternalFilesDir(null), "sidecars")
        val w = SidecarWriter(File(dir, "$name.roei.json"))
        writer = w
        headerDone = false
        synchronized(gpsPoints) { gpsPoints.clear() }
        val audio = app.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED
        recNoAudio = !audio
        rec = RecState.Starting
        val ok = cam.startRecording(
            name, audio,
            onStarted = { startFrameSec ->
                recStartElapsedMs = SystemClock.elapsedRealtime()
                rec = RecState.Recording(recStartElapsedMs, name)
                engine.frameSink = { raw ->
                    if (raw.timeSec >= startFrameSec) {
                        if (!headerDone) { headerDone = true; w.begin(header(name)) }
                        w.addFrame(raw)
                    }
                }
            },
            onFinished = { res -> finishRecording(res, w, name) },
        )
        if (!ok) { w.abort(); writer = null; rec = RecState.Idle; return false }
        return true
    }

    fun stopRecording(cam: LiveCamera) {
        if (rec is RecState.Recording) { rec = RecState.Saving; cam.stopRecording() }
    }

    private fun header(name: String): SidecarWriter.Header {
        val vi = engine.videoInfo
        return SidecarWriter.Header(
            "Roei-coach", BuildConfig.VERSION_NAME, BuildConfig.BUILD_TIME, "${Build.MANUFACTURER} ${Build.MODEL}", "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            "$name.mp4", vi?.width ?: 0, vi?.height ?: 0, vi?.rotation ?: 0, engine.targetFps, rowerTap, null, engine.delegateUsed,
        )
    }

    private fun finishRecording(res: LiveCamera.RecordResult, w: SidecarWriter, name: String) {
        engine.frameSink = null
        android.util.Log.i("RoeiCoach", "REC_FINALIZE uri=${res.uri} error=${res.error} dur=${res.durationSec}")
        if (res.uri == null) {
            w.abort(); writer = null
            rec = RecState.Failed("code ${res.error}")
            return
        }
        rec = RecState.Saving
        Thread({
            try {
                if (!headerDone) w.begin(header(name))
                val zero = w.zeroTime ?: 0.0
                val strokes = synchronized(engine.sessionStrokes) { engine.sessionStrokes.filter { it.catchTimeSec >= zero && it.nextCatchTimeSec <= zero + res.durationSec + 1.0 }.toList() }
                val gpsList = synchronized(gpsPoints) { gpsPoints.toList() }
                val seed = engine.footSeedPx
                w.finish(
                    SidecarWriter.Footer(
                        strokes, gpsList, engine.bootSourceLabel, engine.footMode, seed, engine.footReseeds, res.durationSec,
                        LiveInfo.text(app, this), mapOf("avgMsPerFrame" to engine.governor.avgMs, "analysisFps" to engine.governor.fps, "framesDropped" to engine.stats.framesDropped.toDouble()), synchronized(device.samples) { device.samples.toList() },
                    ),
                )
                val frames = w.frameCount
                copyToDocuments(File(File(app.getExternalFilesDir(null), "sidecars"), "$name.roei.json"), name)
                writer = null
                android.util.Log.i("RoeiCoach", "REC_SIDECAR_SAVED $name frames=$frames")
                // de opname wordt een sessie in de analyse-lijst (ruwe beelden door de rekenkern, bewaard in Room)
                try {
                    val data = SidecarReader.read(File(File(app.getExternalFilesDir(null), "sidecars"), "$name.roei.json"))
                    val fps = if (data.frames.size > 1) (data.frames.size - 1) / (data.frames.last().timeSec - data.frames.first().timeSec).coerceAtLeast(1e-3) else 30.0
                    val id = kotlinx.coroutines.runBlocking { nl.roeicoach.data.SessionRecorder.saveLive(app, data, "$name.mp4", res.uri.toString(), fps) }
                    android.util.Log.i("RoeiCoach", "SESSION_SAVED id=$id live=$name")
                } catch (e: Throwable) {
                    android.util.Log.e("RoeiCoach", "sessie bewaren (live) mislukt", e)
                }
                rec = RecState.Saved(name, frames, res.durationSec)
            } catch (e: Throwable) {
                android.util.Log.e("RoeiCoach", "zijspoor bewaren mislukt", e)
                rec = RecState.Failed(e.message ?: "zijspoor")
            }
        }, "live-sidecar").start()
    }

    /** Kopie van het zijspoor in Documents/Roei-coach (zichtbaar voor de coach), naast de MP4 in Movies/Roei-coach. */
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
            android.util.Log.w("RoeiCoach", "zijspoor kopiëren naar Documents mislukt", e)
        }
    }

    fun dismissRec() { if (rec !is RecState.Recording && rec !is RecState.Saving && rec !is RecState.Starting) rec = RecState.Idle }
}

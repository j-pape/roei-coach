package nl.roeicoach.live

import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.display.DisplayManager
import android.view.Display
import android.net.Uri
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Range
import android.util.Size
import android.view.Surface
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.core.AspectRatio
import androidx.camera.core.Camera
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.UseCaseGroup
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import java.util.concurrent.Executors
import kotlin.math.hypot

/** Een achtercamera die CameraX kent (op veel toestellen is dat alleen de logische hoofdcamera; de tele zit dan in het zoombereik). */
class LensOption(val id: String, val label: String, val equivMm: Double, val selector: CameraSelector)

/** Wat het toestel kan, voor de instellingen. */
class CameraCaps(
    val lenses: List<LensOption>, val supports4k: Boolean, val videoStabilization: Boolean, val previewStabilization: Boolean,
    val minZoom: Float, val maxZoom: Float, val zoom: Float,
    /** De resolutie van het analysebeeld en de opname die CameraX echt koos (na terugval). */
    val analysisSize: Size?, val recordQuality: String,
)

/**
 * CameraX voor de live-stand: Preview + ImageAnalysis (YUV 1080p, KEEP_ONLY_LATEST: de uitsnede voor de analyse komt uit dit volle beeld, niet uit
 * het verkleinde voorbeeld) + VideoCapture (1080p, 4K optioneel, H.264, met geluid). Alle drie 16:9 en liggend.
 * De analyse-callback kopieert het beeld in een buffer uit de [FramePool] en sluit het camerabeeld meteen.
 */
class LiveCamera(private val context: Context, private val engine: LiveEngine) {
    class Config(val lensId: String? = null, val record4k: Boolean = false, val stabilization: Boolean = true)

    private var provider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private var videoCapture: VideoCapture<Recorder>? = null
    private var analysis: ImageAnalysis? = null
    private var recording: Recording? = null
    private var preview: Preview? = null
    private val dm = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
    /** Draaiing van het scherm (niet van de View, die bij het binden nog in de oude stand kan staan): bepaalt `rotationDegrees` van de analysebeelden en de opname. */
    @Volatile var displayRotation = Surface.ROTATION_90; private set
    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) {}
        override fun onDisplayRemoved(displayId: Int) {}
        override fun onDisplayChanged(displayId: Int) { if (displayId == Display.DEFAULT_DISPLAY) applyRotation() }
    }

    private fun readDisplayRotation(): Int = dm.getDisplay(Display.DEFAULT_DISPLAY)?.rotation ?: Surface.ROTATION_90

    /**
     * De gebruiksgevallen krijgen de schermdraaiing als targetRotation. Zonder dit bleef de rotatie op de stand bij het binden staan (de activity draait
     * pas daarna naar liggend): analysebeelden met rotatie 90 (zijwaarts, trage uitsnede, beenmodel werkt niet) en een opname met de verkeerde rotatie.
     */
    private fun applyRotation() {
        val r = readDisplayRotation()
        displayRotation = r
        preview?.targetRotation = r
        analysis?.targetRotation = r
        videoCapture?.targetRotation = r
    }
    private val analysisExec = Executors.newSingleThreadExecutor { Thread(it, "live-camera").apply { priority = Thread.NORM_PRIORITY + 1 } }
    private var t0Ns = Long.MIN_VALUE

    /** Absolute cameratijdstempel (ns) bij analysetijd `sec` (de analysetijd is relatief aan het eerste analysebeeld); null zolang er geen beeld was. */
    fun cameraNsAt(sec: Double): Long? = if (t0Ns == Long.MIN_VALUE) null else t0Ns + Math.round(sec * 1e9)

    /** Analysetijd (s) van een telefoontijd (`elapsedRealtimeNanos`), voor het koppelen van ergometerhalen aan beelden; null zolang er geen beeld was. */
    fun analysisSecOfPhone(phoneNanos: Long): Double? {
        if (t0Ns == Long.MIN_VALUE) return null
        val camNs = if (timestampSource == "REALTIME") phoneNanos else phoneNanos - (SystemClock.elapsedRealtimeNanos() - System.nanoTime())
        return (camNs - t0Ns) / 1e9
    }

    /** SENSOR_INFO_TIMESTAMP_SOURCE van de gebonden camera: REALTIME (stempels in `elapsedRealtimeNanos`) of UNKNOWN (willekeurige monotone klok). */
    @Volatile var timestampSource = "UNKNOWN"; private set

    /** Referentiepaar (`elapsedRealtimeNanos`, `System.nanoTime`) op één ogenblik genomen bij het starten van de opname. */
    @Volatile var clockRef: Pair<Long, Long> = 0L to 0L; private set
    private var lastAcceptedSec = -1.0
    @Volatile var analysisSize: Size? = null; private set
    @Volatile var lastRotation = 0; private set
    var recordQuality = "-"; private set
    val isRecording: Boolean get() = recording != null

    /** Tijd (s) in de tijdbasis van de analyse (camera-tijdstempels sinds de eerste), voor het uitlijnen van de opname. */
    @Volatile var lastFrameSec = 0.0; private set

    fun bind(owner: LifecycleOwner, previewView: PreviewView, cfg: Config, onBound: (CameraCaps) -> Unit, onError: (Throwable) -> Unit) {
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            try {
                val p = future.get()
                provider = p
                bindInternal(p, owner, previewView, cfg, onBound)
            } catch (e: Throwable) {
                onError(e)
            }
        }, ContextCompat.getMainExecutor(context))
    }

    private fun lensList(p: ProcessCameraProvider): List<LensOption> {
        val infos = p.availableCameraInfos.filter { it.lensFacing == CameraSelector.LENS_FACING_BACK }
        val withMm = infos.mapNotNull { info ->
            val c = Camera2CameraInfo.from(info)
            val f = c.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull() ?: return@mapNotNull null
            val sz = c.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE) ?: return@mapNotNull null
            Triple(info, c.cameraId, f * 43.27 / hypot(sz.width.toDouble(), sz.height.toDouble()))
        }
        if (withMm.isEmpty()) return infos.map { LensOption(Camera2CameraInfo.from(it).cameraId, "achter", 0.0, it.cameraSelector) }
        val main = withMm.minByOrNull { kotlin.math.abs(it.third - 26) }!!.third
        return withMm.map { (info, id, mm) ->
            val rel = mm / main
            val label = when {
                rel < 0.75 -> "groothoek ${"%.1f".format(rel).replace('.', ',')}×"
                rel > 1.4 -> "tele ${"%.0f".format(rel)}×"
                else -> "hoofd"
            }
            LensOption(id, label, mm, info.cameraSelector)
        }.sortedBy { it.equivMm }
    }

    private fun bindInternal(p: ProcessCameraProvider, owner: LifecycleOwner, previewView: PreviewView, cfg: Config, onBound: (CameraCaps) -> Unit) {
        p.unbindAll()
        dm.unregisterDisplayListener(displayListener)
        dm.registerDisplayListener(displayListener, null)
        val lenses = lensList(p)
        // standaard de gewone achtercamera van CameraX (kiest de logische hoofdcamera); een andere lens alleen als de coach die koos
        val lens = lenses.firstOrNull { it.id == cfg.lensId }
        var selector = lens?.selector ?: CameraSelector.DEFAULT_BACK_CAMERA
        var info: CameraInfo = runCatching { p.availableCameraInfos.firstOrNull { selector.filter(listOf(it)).isNotEmpty() } }.getOrNull() ?: p.availableCameraInfos.first()
        val rotation = readDisplayRotation()
        displayRotation = rotation
        val ratio = AspectRatioStrategy(AspectRatio.RATIO_16_9, AspectRatioStrategy.FALLBACK_RULE_AUTO)
        val has4k = QualitySelector.isQualitySupported(info, Quality.UHD)
        val previewStab = Preview.getPreviewCapabilities(info).isStabilizationSupported
        val videoStab = Recorder.getVideoCapabilities(info).isStabilizationSupported

        fun build(use4k: Boolean, stab: Boolean): List<androidx.camera.core.UseCase> {
            val pv = Preview.Builder()
                .setResolutionSelector(ResolutionSelector.Builder().setAspectRatioStrategy(ratio).build())
                .setTargetRotation(rotation)
                .also { if (stab && previewStab) it.setPreviewStabilizationEnabled(true) }
                .build().also { it.surfaceProvider = previewView.surfaceProvider }
            preview = pv
            val a = ImageAnalysis.Builder()
                .setResolutionSelector(
                    ResolutionSelector.Builder().setAspectRatioStrategy(ratio)
                        .setResolutionStrategy(ResolutionStrategy(Size(1920, 1080), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)).build(),
                )
                .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .setTargetRotation(rotation)
                .build()
            a.setAnalyzer(analysisExec, ::analyze)
            analysis = a
            val q = if (use4k) Quality.UHD else Quality.FHD
            val recorder = Recorder.Builder()
                .setQualitySelector(QualitySelector.from(q, FallbackStrategy.lowerQualityOrHigherThan(Quality.FHD)))
                .build()
            val v = VideoCapture.Builder(recorder)
                .setTargetFrameRate(Range(30, 30))
                .setVideoStabilizationEnabled(stab && !previewStab && videoStab)
                .setTargetRotation(rotation)
                .build()
            videoCapture = v
            recordQuality = if (use4k) "4K" else "1080p"
            return listOf(pv, a, v)
        }

        var cases = build(cfg.record4k && has4k, cfg.stabilization)
        if (lens != null) {
            // gekozen lens bestaat voor CameraX niet (bijv. verborgen fysieke camera): terug naar de standaard achtercamera
            val ok = runCatching { p.bindToLifecycle(owner, selector, UseCaseGroup.Builder().also { b -> cases.forEach { b.addUseCase(it) } }.build()) }.isSuccess
            if (!ok) { p.unbindAll(); selector = CameraSelector.DEFAULT_BACK_CAMERA; cases = build(cfg.record4k && has4k, cfg.stabilization) }
            else p.unbindAll().also { cases = build(cfg.record4k && has4k, cfg.stabilization) }
        }
        val group = { l: List<androidx.camera.core.UseCase> -> UseCaseGroup.Builder().also { b -> l.forEach { b.addUseCase(it) } }.build() }
        try {
            camera = p.bindToLifecycle(owner, selector, group(cases))
        } catch (e: Exception) {
            // CameraX kan 4K opname + 1080p analyse + voorbeeld op dit toestelniveau niet altijd tegelijk: terug naar 1080p
            android.util.Log.w("RoeiCoach", "live: bind mislukt (${e.message}), terugval op 1080p-opname", e)
            p.unbindAll()
            cases = build(false, cfg.stabilization)
            camera = p.bindToLifecycle(owner, selector, group(cases))
        }
        val cam = camera!!
        timestampSource = runCatching {
            if (Camera2CameraInfo.from(cam.cameraInfo).getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE) == CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME) "REALTIME" else "UNKNOWN"
        }.getOrDefault("UNKNOWN")
        val zs = cam.cameraInfo.zoomState.value
        t0Ns = Long.MIN_VALUE
        lastAcceptedSec = -1.0
        onBound(
            CameraCaps(
                lenses, has4k, videoStab, previewStab, zs?.minZoomRatio ?: 1f, zs?.maxZoomRatio ?: 1f, zs?.zoomRatio ?: 1f,
                analysisSize, recordQuality,
            ),
        )
    }

    fun zoomState() = camera?.cameraInfo?.zoomState

    fun setZoom(ratio: Float) { camera?.cameraControl?.setZoomRatio(ratio) }

    fun release() {
        dm.unregisterDisplayListener(displayListener)
        stopRecording()
        analysis?.clearAnalyzer()
        provider?.unbindAll()
        camera = null
    }

    // ---- analyse ----
    private fun analyze(image: ImageProxy) {
        try {
            if (!engine.wantsFrames) return
            val tsNs = image.imageInfo.timestamp
            if (t0Ns == Long.MIN_VALUE) t0Ns = tsNs
            val sec = (tsNs - t0Ns) / 1e9
            lastFrameSec = sec
            analysisSize = Size(image.width, image.height)
            // 15 fps-terugval: elk 2e beeld laten vallen (de opname blijft 30 fps)
            if (lastAcceptedSec >= 0 && sec - lastAcceptedSec < 0.92 / engine.targetFps) return
            val pf = engine.pool.obtain() ?: run { engine.stats.framesDropped++; return }
            val pl = image.planes
            val c0 = System.nanoTime()
            pf.fill(
                pl[0].buffer, pl[1].buffer, pl[2].buffer, pl[0].rowStride, pl[0].pixelStride, pl[1].rowStride, pl[1].pixelStride, pl[2].rowStride, pl[2].pixelStride,
                image.width, image.height, image.cropRect.left, image.cropRect.top, image.imageInfo.rotationDegrees, bt709 = false, fullRange = true,
            )
            engine.stats.copyMs = engine.stats.mix(engine.stats.copyMs, (System.nanoTime() - c0) / 1e6, engine.stats.framesIn)
            engine.stats.copy.add((System.nanoTime() - c0) / 1e6)
            pf.timeSec = sec
            lastRotation = image.imageInfo.rotationDegrees
            lastAcceptedSec = sec
            engine.offer(pf)
        } finally {
            image.close()
        }
    }

    // ---- opname ----
    class RecordResult(val uri: Uri?, val error: Int, val durationSec: Double)

    /** Start de opname naar MediaStore (Movies/Roei-coach). `onStarted` krijgt de tijd (in de tijdbasis van de analyse) van het eerste videobeeld bij benadering. */
    fun startRecording(displayName: String, withAudio: Boolean, onStarted: (Double) -> Unit, onFinished: (RecordResult) -> Unit): Boolean {
        val v = videoCapture ?: return false
        if (recording != null) return false
        clockRef = SystemClock.elapsedRealtimeNanos() to System.nanoTime()
        val cv = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/Roei-coach")
        }
        val opts = MediaStoreOutputOptions.Builder(context.contentResolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI).setContentValues(cv).build()
        var pending = v.output.prepareRecording(context, opts)
        val audioOk = withAudio && context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (audioOk) pending = pending.withAudioEnabled()
        recording = pending.start(ContextCompat.getMainExecutor(context)) { ev ->
            when (ev) {
                is VideoRecordEvent.Start -> onStarted(lastFrameSec)
                is VideoRecordEvent.Finalize -> {
                    recording = null
                    onFinished(RecordResult(if (ev.hasError()) null else ev.outputResults.outputUri, ev.error, ev.recordingStats.recordedDurationNanos / 1e9))
                }
                else -> {}
            }
        }
        return true
    }

    fun stopRecording() { recording?.stop() }
}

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

/**
 * CameraX for the live mode: Preview + ImageAnalysis (YUV 1080p, KEEP_ONLY_LATEST: the crop for the analysis comes from this full frame, not from
 * the downscaled preview) + VideoCapture (1080p, 4K optional, H.264, with sound). All three 16:9 and landscape.
 * The analysis callback copies the frame into a buffer from the [FramePool] and closes the camera frame immediately.
 */
class LiveCamera(private val context: Context, private val engine: LiveEngine) : CameraSource {
    class Config(val lensId: String? = null, val record4k: Boolean = false, val stabilization: Boolean = true)

    private var provider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private var videoCapture: VideoCapture<Recorder>? = null
    private var analysis: ImageAnalysis? = null
    private var recording: Recording? = null
    private var preview: Preview? = null
    /** CameraX selector per lens id (the shared [LensOption] only carries id and label). */
    private val selectors = HashMap<String, CameraSelector>()
    private val dm = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
    /** Rotation of the screen (not of the View, which may still be in the old orientation at binding time): determines `rotationDegrees` of the analysis frames and the recording. */
    @Volatile var displayRotation = Surface.ROTATION_90; private set
    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) {}
        override fun onDisplayRemoved(displayId: Int) {}
        override fun onDisplayChanged(displayId: Int) { if (displayId == Display.DEFAULT_DISPLAY) applyRotation() }
    }

    private fun readDisplayRotation(): Int = dm.getDisplay(Display.DEFAULT_DISPLAY)?.rotation ?: Surface.ROTATION_90

    /**
     * The use cases get the screen rotation as targetRotation. Without this the rotation stayed at the orientation at binding time (the activity only
     * rotates to landscape afterwards): analysis frames with rotation 90 (sideways, slow crop, leg model does not work) and a recording with the wrong rotation.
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

    /** Absolute camera timestamp (ns) at analysis time `sec` (the analysis time is relative to the first analysis frame); null as long as there was no frame. */
    override fun cameraNsAt(sec: Double): Long? = if (t0Ns == Long.MIN_VALUE) null else t0Ns + Math.round(sec * 1e9)

    /** Analysis time (s) of a phone time (`elapsedRealtimeNanos`), for linking erg strokes to frames; null as long as there was no frame. */
    override fun analysisSecOfPhone(phoneNanos: Long): Double? {
        if (t0Ns == Long.MIN_VALUE) return null
        val camNs = if (timestampSource == "REALTIME") phoneNanos else phoneNanos - (SystemClock.elapsedRealtimeNanos() - System.nanoTime())
        return (camNs - t0Ns) / 1e9
    }

    /** SENSOR_INFO_TIMESTAMP_SOURCE of the bound camera: REALTIME (stamps in `elapsedRealtimeNanos`) or UNKNOWN (arbitrary monotonic clock). */
    @Volatile override var timestampSource = "UNKNOWN"; private set

    /** Reference pair (`elapsedRealtimeNanos`, `System.nanoTime`) taken at a single instant when the recording starts. */
    @Volatile override var clockRef: Pair<Long, Long> = 0L to 0L; private set
    private var lastAcceptedSec = -1.0
    @Volatile var analysisSize: Size? = null; private set
    @Volatile var lastRotation = 0; private set
    var recordQuality = "-"; private set
    override val isRecording: Boolean get() = recording != null

    /** Time (s) in the time base of the analysis (camera timestamps since the first), for aligning the recording. */
    @Volatile override var lastFrameSec = 0.0; private set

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
        if (withMm.isEmpty()) return infos.map { LensOption(Camera2CameraInfo.from(it).cameraId, "achter", 0.0).also { l -> selectors[l.id] = it.cameraSelector } }
        val main = withMm.minByOrNull { kotlin.math.abs(it.third - 26) }!!.third
        return withMm.map { (info, id, mm) ->
            val rel = mm / main
            val label = when {
                rel < 0.75 -> "groothoek ${"%.1f".format(rel).replace('.', ',')}×"
                rel > 1.4 -> "tele ${"%.0f".format(rel)}×"
                else -> "hoofd"
            }
            LensOption(id, label, mm).also { selectors[id] = info.cameraSelector }
        }.sortedBy { it.equivMm }
    }

    private fun bindInternal(p: ProcessCameraProvider, owner: LifecycleOwner, previewView: PreviewView, cfg: Config, onBound: (CameraCaps) -> Unit) {
        p.unbindAll()
        dm.unregisterDisplayListener(displayListener)
        dm.registerDisplayListener(displayListener, null)
        val lenses = lensList(p)
        // by default the ordinary rear camera of CameraX (picks the logical main camera); another lens only if the coach chose it
        val lens = lenses.firstOrNull { it.id == cfg.lensId }
        var selector = lens?.let { selectors[it.id] } ?: CameraSelector.DEFAULT_BACK_CAMERA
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
            // chosen lens does not exist for CameraX (e.g. hidden physical camera): back to the default rear camera
            val ok = runCatching { p.bindToLifecycle(owner, selector, UseCaseGroup.Builder().also { b -> cases.forEach { b.addUseCase(it) } }.build()) }.isSuccess
            if (!ok) { p.unbindAll(); selector = CameraSelector.DEFAULT_BACK_CAMERA; cases = build(cfg.record4k && has4k, cfg.stabilization) }
            else p.unbindAll().also { cases = build(cfg.record4k && has4k, cfg.stabilization) }
        }
        val group = { l: List<androidx.camera.core.UseCase> -> UseCaseGroup.Builder().also { b -> l.forEach { b.addUseCase(it) } }.build() }
        try {
            camera = p.bindToLifecycle(owner, selector, group(cases))
        } catch (e: Exception) {
            // CameraX cannot always do 4K recording + 1080p analysis + preview at once at this device level: back to 1080p
            android.util.Log.w("RoeiCoach", "live: bind failed (${e.message}), falling back to 1080p recording", e)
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
                analysisSize?.let { FrameSize(it.width, it.height) }, recordQuality,
            ),
        )
    }

    fun zoomState() = camera?.cameraInfo?.zoomState

    override fun setZoom(ratio: Float) { camera?.cameraControl?.setZoomRatio(ratio) }

    fun release() {
        dm.unregisterDisplayListener(displayListener)
        stopRecording()
        analysis?.clearAnalyzer()
        provider?.unbindAll()
        camera = null
    }

    // ---- analysis ----
    private fun analyze(image: ImageProxy) {
        try {
            if (!engine.wantsFrames) return
            val tsNs = image.imageInfo.timestamp
            if (t0Ns == Long.MIN_VALUE) t0Ns = tsNs
            val sec = (tsNs - t0Ns) / 1e9
            lastFrameSec = sec
            analysisSize = Size(image.width, image.height)
            // 15 fps fallback: drop every 2nd frame (the recording stays 30 fps)
            if (lastAcceptedSec >= 0 && sec - lastAcceptedSec < 0.92 / engine.targetFps) return
            val pf = engine.pool.obtain() ?: run { engine.stats.framesDropped++; return }
            val pl = image.planes
            val c0 = System.nanoTime()
            pf.fillPlanes(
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

    // ---- recording ----
    /** Starts the recording to MediaStore (Movies/Roei-coach). `onStarted` gets the time (in the time base of the analysis) of the first video frame, approximately. */
    override fun startRecording(displayName: String, withAudio: Boolean, onStarted: (Double) -> Unit, onFinished: (RecordResult) -> Unit): Boolean {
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
                    onFinished(RecordResult(if (ev.hasError()) null else ev.outputResults.outputUri.toString(), ev.error, ev.recordingStats.recordedDurationNanos / 1e9))
                }
                else -> {}
            }
        }
        return true
    }

    override fun stopRecording() { recording?.stop() }
}

private fun copyBuffer(b: java.nio.ByteBuffer, into: ByteArray): ByteArray {
    val d = b.duplicate()
    val a = if (into.size == d.remaining()) into else ByteArray(d.remaining())
    d.get(a)
    return a
}

/** Copies the three camera planes into the buffers of the pooled frame (reused as long as the size stays the same). */
fun PooledFrame.fillPlanes(
    py: java.nio.ByteBuffer, pu: java.nio.ByteBuffer, pv: java.nio.ByteBuffer, yRow: Int, yPix: Int, uRow: Int, uPix: Int, vRow: Int, vPix: Int,
    w: Int, h: Int, cropLeft: Int, cropTop: Int, rotationDeg: Int, bt709: Boolean, fullRange: Boolean,
) {
    y = copyBuffer(py, y); u = copyBuffer(pu, u); v = copyBuffer(pv, v)
    setLayout(yRow, yPix, uRow, uPix, vRow, vPix, w, h, cropLeft, cropTop, rotationDeg, bt709, fullRange)
}

package nl.roeicoach.live

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.interop.UIKitView
import kotlinx.cinterop.ExperimentalForeignApi
import nl.roeicoach.ui.fmt
import nl.roeicoach.ui.logInfo
import nl.roeicoach.ui.logWarn
import platform.AVFoundation.AVAuthorizationStatusAuthorized
import platform.AVFoundation.AVCaptureAudioDataOutput
import platform.AVFoundation.AVCaptureAudioDataOutputSampleBufferDelegateProtocol
import platform.AVFoundation.AVCaptureConnection
import platform.AVFoundation.AVCaptureDevice
import platform.AVFoundation.AVCaptureDeviceDiscoverySession
import platform.AVFoundation.AVCaptureDeviceInput
import platform.AVFoundation.AVCaptureDevicePositionBack
import platform.AVFoundation.AVCaptureDeviceTypeBuiltInTelephotoCamera
import platform.AVFoundation.AVCaptureDeviceTypeBuiltInUltraWideCamera
import platform.AVFoundation.AVCaptureDeviceTypeBuiltInWideAngleCamera
import platform.AVFoundation.AVCaptureOutput
import platform.AVFoundation.AVCaptureSession
import platform.AVFoundation.AVCaptureSessionPreset1920x1080
import platform.AVFoundation.AVCaptureVideoDataOutput
import platform.AVFoundation.AVCaptureVideoDataOutputSampleBufferDelegateProtocol
import platform.AVFoundation.AVCaptureVideoPreviewLayer
import platform.AVFoundation.AVCaptureVideoStabilizationModeAuto
import platform.AVFoundation.AVCaptureVideoStabilizationModeOff
import platform.AVFoundation.AVLayerVideoGravityResizeAspect
import platform.AVFoundation.AVMediaTypeAudio
import platform.AVFoundation.AVMediaTypeVideo
import platform.AVFoundation.authorizationStatusForMediaType
import platform.AVFoundation.deviceType
import platform.AVFoundation.maxAvailableVideoZoomFactor
import platform.AVFoundation.videoZoomFactor
import platform.CoreGraphics.CGRectMake
import platform.CoreMedia.CMSampleBufferRef
import platform.CoreMedia.CMTimeMake
import platform.Foundation.NSNumber
import platform.Foundation.numberWithUnsignedInt
import platform.QuartzCore.CATransaction
import platform.UIKit.UIColor
import platform.UIKit.UIView
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import platform.darwin.dispatch_queue_create
import kotlin.concurrent.Volatile
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.tan
import kotlin.time.TimeSource

/**
 * The live camera on iOS (phase 9c-4): `AVCaptureSession` with one back camera (wide, ultra-wide or telephoto, each as its own lens as far as the device has it), 1080p at 30 fps in 420f,
 * `AVCaptureVideoDataOutput` with `alwaysDiscardsLateVideoFrames` (a frame that arrives while the previous one is still being handled is dropped by the system), the sound via
 * `AVCaptureAudioDataOutput`, and the frames and the recording handled by [IosCaptureCore]. Android's settings: 1080p, 30 fps, stabilisation on, analysis at 15 fps; 4K is not offered on iOS.
 */
@OptIn(ExperimentalForeignApi::class)
class IosLiveCamera(engine: LiveEngine, rt: LiveRuntime) {
    class Config(val lensId: String? = null, val stabilization: Boolean = true)

    val core = IosCaptureCore(engine, rt) { IosLiveOrientation.rotation }
    val session = AVCaptureSession()
    private val queue = dispatch_queue_create("nl.roeicoach.live.camera", null)
    private val sessionQueue = dispatch_queue_create("nl.roeicoach.live.session", null)
    private val videoDelegate = VideoDelegate(core)
    private val audioDelegate = AudioDelegate(core)
    @Volatile private var device: AVCaptureDevice? = null
    private var onZoom: ((Float) -> Unit)? = null

    private class VideoDelegate(val core: IosCaptureCore) : NSObject(), AVCaptureVideoDataOutputSampleBufferDelegateProtocol {
        override fun captureOutput(output: AVCaptureOutput, didOutputSampleBuffer: CMSampleBufferRef?, fromConnection: AVCaptureConnection) {
            if (didOutputSampleBuffer != null) core.onVideo(didOutputSampleBuffer)
        }
    }

    private class AudioDelegate(val core: IosCaptureCore) : NSObject(), AVCaptureAudioDataOutputSampleBufferDelegateProtocol {
        override fun captureOutput(output: AVCaptureOutput, didOutputSampleBuffer: CMSampleBufferRef?, fromConnection: AVCaptureConnection) {
            if (didOutputSampleBuffer != null) core.onAudio(didOutputSampleBuffer)
        }
    }

    /** The back cameras of this device: wide (main), ultra-wide and telephoto where present. */
    private fun backDevices(): List<AVCaptureDevice> {
        val types = listOf<Any?>(AVCaptureDeviceTypeBuiltInWideAngleCamera, AVCaptureDeviceTypeBuiltInUltraWideCamera, AVCaptureDeviceTypeBuiltInTelephotoCamera)
        return AVCaptureDeviceDiscoverySession.discoverySessionWithDeviceTypes(types, AVMediaTypeVideo, AVCaptureDevicePositionBack).devices.filterIsInstance<AVCaptureDevice>()
    }

    /** The lenses with the labels of Android: relative to the main camera (35 mm equivalent closest to 26 mm), "groothoek 0,5×", "hoofd" or "tele 3×". The equivalent comes from the horizontal field of view. */
    private fun lensList(devices: List<AVCaptureDevice>): List<LensOption> {
        val withMm = devices.map { d ->
            val fov = d.activeFormat.videoFieldOfView.toDouble().coerceIn(5.0, 170.0)
            Triple(d, d.uniqueID, 18.0 / tan(fov / 2 * PI / 180))
        }
        if (withMm.isEmpty()) return emptyList()
        val main = withMm.minByOrNull { abs(it.third - 26) }!!.third
        return withMm.map { (_, id, mm) ->
            val rel = mm / main
            val label = when {
                rel < 0.75 -> "groothoek ${fmt(rel, 1).replace('.', ',')}×"
                rel > 1.4 -> "tele ${fmt(rel, 0)}×"
                else -> "hoofd"
            }
            LensOption(id, label, mm)
        }.sortedBy { it.equivMm }
    }

    // all of this lives on the session queue
    private var videoInput: AVCaptureDeviceInput? = null
    private var micInput: AVCaptureDeviceInput? = null
    private var videoOutput: AVCaptureVideoDataOutput? = null
    private var audioOutput: AVCaptureAudioDataOutput? = null
    /** Counts the bind requests: an answer to an older one (the coach tapped another lens meanwhile) is dropped. Main thread. */
    private var generation = 0

    /**
     * Sets up the session for this lens and starts it, without blocking the main thread: the work runs on the session queue and `onBound` / `onError` come back on the main thread.
     * The session is configured once and then only reconfigured: a lens switch swaps the camera input between `beginConfiguration` and `commitConfiguration` and leaves the outputs, the microphone and the
     * running session alone (before: the session was stopped and started again and the outputs were rebuilt, on the main thread, which took seconds).
     */
    fun bind(cfg: Config, withAudio: Boolean, onZoomChanged: (Float) -> Unit, onBound: (CameraCaps) -> Unit, onError: (String) -> Unit) {
        onZoom = onZoomChanged
        core.zoomHandler = { z -> applyZoom(z) }
        // the lens and stabilisation settings are disabled during a recording; this makes sure: swapping the input under a running AVAssetWriter is not done
        if (core.isRecording) { logInfo("RoeiCoach", "LIVE_CAMERA_BIND ignored: recording"); return }
        val gen = ++generation
        dispatch_async(sessionQueue) {
            val started = TimeSource.Monotonic.markNow()
            var caps: CameraCaps? = null
            var error: String? = null
            try { caps = configure(cfg, withAudio) } catch (t: Throwable) { error = t.message ?: "camera" }
            val ms = started.elapsedNow().inWholeMilliseconds
            dispatch_async(dispatch_get_main_queue()) {
                if (gen != generation) return@dispatch_async
                logInfo("RoeiCoach", "LIVE_CAMERA_BOUND ms=$ms lens=${cfg.lensId} ok=${caps != null}")
                val c = caps
                if (c != null) onBound(c) else onError(error ?: "camera")
            }
        }
    }

    private fun configure(cfg: Config, withAudio: Boolean): CameraCaps {
        val devices = backDevices()
        if (devices.isEmpty()) error("geen camera")
        val dev = devices.firstOrNull { it.uniqueID == cfg.lensId } ?: devices.firstOrNull { it.deviceType == AVCaptureDeviceTypeBuiltInWideAngleCamera } ?: devices.first()
        device = dev
        val lenses = lensList(devices)
        session.beginConfiguration()
        try {
            if (session.canSetSessionPreset(AVCaptureSessionPreset1920x1080)) session.sessionPreset = AVCaptureSessionPreset1920x1080
            videoInput?.let { session.removeInput(it) }
            videoInput = null
            val input = AVCaptureDeviceInput.deviceInputWithDevice(dev, null) ?: error("camera kan niet worden geopend")
            check(session.canAddInput(input)) { "camera kan niet worden gebruikt" }
            session.addInput(input)
            videoInput = input
            var video = videoOutput
            if (video == null) {
                video = AVCaptureVideoDataOutput()
                video.alwaysDiscardsLateVideoFrames = true
                // 420f = kCVPixelFormatType_420YpCbCr8BiPlanarFullRange; the key is the value of kCVPixelBufferPixelFormatTypeKey
                video.videoSettings = mapOf<Any?, Any?>("PixelFormatType" to NSNumber.numberWithUnsignedInt(0x34323066u))
                video.setSampleBufferDelegate(videoDelegate, queue)
                check(session.canAddOutput(video)) { "videobeeld kan niet worden gebruikt" }
                session.addOutput(video)
                videoOutput = video
            }
            video.connectionWithMediaType(AVMediaTypeVideo)?.let { c ->
                if (dev.activeFormat.isVideoStabilizationModeSupported(AVCaptureVideoStabilizationModeAuto)) c.preferredVideoStabilizationMode = if (cfg.stabilization) AVCaptureVideoStabilizationModeAuto else AVCaptureVideoStabilizationModeOff
            }
            if (withAudio && micInput == null) {
                AVCaptureDevice.defaultDeviceWithMediaType(AVMediaTypeAudio)?.let { mic ->
                    AVCaptureDeviceInput.deviceInputWithDevice(mic, null)?.let { mi -> if (session.canAddInput(mi)) { session.addInput(mi); micInput = mi } }
                    val ao = AVCaptureAudioDataOutput()
                    ao.setSampleBufferDelegate(audioDelegate, queue)
                    if (session.canAddOutput(ao)) { session.addOutput(ao); audioOutput = ao }
                }
            }
        } finally {
            session.commitConfiguration()
        }
        // 30 fps for the recording (the analysis takes every second frame)
        if (dev.lockForConfiguration(null)) {
            try {
                dev.activeVideoMinFrameDuration = CMTimeMake(1, 30)
                dev.activeVideoMaxFrameDuration = CMTimeMake(1, 30)
                dev.videoZoomFactor = 1.0
            } finally { dev.unlockForConfiguration() }
        }
        if (!session.running) session.startRunning()
        val stab = dev.activeFormat.isVideoStabilizationModeSupported(AVCaptureVideoStabilizationModeAuto)
        val maxZoom = min(dev.maxAvailableVideoZoomFactor.toDouble(), 10.0).toFloat()
        return CameraCaps(lenses, false, stab, false, 1f, maxZoom, 1f, FrameSize(1920, 1080), "1080p")
    }

    private fun applyZoom(ratio: Float) {
        val dev = device ?: return
        val z = ratio.coerceIn(1f, min(dev.maxAvailableVideoZoomFactor.toDouble(), 10.0).toFloat())
        if (dev.lockForConfiguration(null)) {
            try { dev.videoZoomFactor = z.toDouble() } finally { dev.unlockForConfiguration() }
            onZoom?.invoke(z)
        }
    }

    /** Leaving the screen: the session stops (a pending bind is dropped). */
    fun stop() {
        generation++
        core.zoomHandler = null
        if (core.isRecording) core.stopRecording()
        dispatch_async(sessionQueue) { if (session.running) session.stopRunning() }
    }
}

/** UIView with an `AVCaptureVideoPreviewLayer` that fills the whole view on every layout (the UIKitView `onResize` is not called in Compose 1.13: see docs/fase-9b-plan.md) and turns the picture to the interface orientation. */
@OptIn(ExperimentalForeignApi::class)
private class CameraPreviewView(session: AVCaptureSession) : UIView(frame = CGRectMake(0.0, 0.0, 0.0, 0.0)) {
    val previewLayer: AVCaptureVideoPreviewLayer = AVCaptureVideoPreviewLayer.layerWithSession(session)

    init {
        backgroundColor = UIColor.blackColor
        // touch goes to Compose (tap on the rower, pinch to zoom), not to this view
        userInteractionEnabled = false
        // the box in Compose has the aspect ratio of the frames (16:9): the picture fills it exactly, so the follow frame in normalised coordinates sits where the rower is
        previewLayer.videoGravity = AVLayerVideoGravityResizeAspect
        layer.addSublayer(previewLayer)
    }

    private val onRotation: () -> Unit = { applyAngle() }

    /** Turns the picture to the interface orientation, from the real orientation of the window scene (main thread). Called at every layout and whenever the orientation changes. */
    fun applyAngle() {
        val angle = IosLiveOrientation.refresh().toDouble()
        previewLayer.connection?.let { c ->
            if (c.isVideoRotationAngleSupported(angle)) {
                if (c.videoRotationAngle != angle) logInfo("RoeiCoach", "LIVE_PREVIEW_ANGLE angle=${angle.toInt()}")
                c.videoRotationAngle = angle
            }
        }
    }

    override fun didMoveToWindow() {
        super.didMoveToWindow()
        if (window != null) { IosLiveOrientation.addListener(onRotation); applyAngle() } else IosLiveOrientation.removeListener(onRotation)
    }

    override fun layoutSubviews() {
        super.layoutSubviews()
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        previewLayer.setFrame(bounds)
        CATransaction.commit()
        applyAngle()
    }
}

/** The camera of the live screen on iOS behind [LiveCameraUi]: the preview layer in a `UIKitView` and the session bound for as long as the screen is open. */
@OptIn(ExperimentalForeignApi::class)
class IosLiveCameraUi(vm: LiveViewModel, rt: LiveRuntime) : LiveCameraUi {
    private val camera = IosLiveCamera(vm.engine, rt)
    override val source: CameraSource get() = camera.core
    @Volatile private var preview: CameraPreviewView? = null

    @Composable
    override fun Preview(modifier: Modifier) {
        UIKitView(factory = { CameraPreviewView(camera.session).also { preview = it } }, modifier = modifier)
    }

    @Composable
    override fun Bind(vm: LiveViewModel) {
        // the session lives as long as the screen: it is not stopped when the lens changes
        DisposableEffect(Unit) { onDispose { camera.stop(); vm.zoomSetter = null } }
        DisposableEffect(vm.lensId, vm.stabilization) {
            vm.cameraError = null
            val audio = AVCaptureDevice.authorizationStatusForMediaType(AVMediaTypeAudio) == AVAuthorizationStatusAuthorized
            camera.bind(
                IosLiveCamera.Config(vm.lensId, vm.stabilization), audio,
                onZoomChanged = { z -> dispatch_async(dispatch_get_main_queue()) { vm.onZoomChanged(z) } },
                onBound = { caps ->
                    vm.caps = caps
                    vm.displayRotationText = IosLiveOrientation.rotation.toString()
                    vm.zoomSetter = { z -> camera.core.setZoom(z) }
                    vm.onZoomChanged(1f)
                    // swapping the camera input made AVFoundation create new connections with default rotation; neither the bounds nor the orientation changed, so nothing else would set the angle again
                    preview?.applyAngle()
                    preview?.setNeedsLayout()
                },
                onError = { msg -> logWarn("RoeiCoach", "live: camera: $msg"); vm.cameraError = msg },
            )
            onDispose { }
        }
    }
}

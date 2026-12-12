package nl.roeicoach.live

/**
 * What the live engine needs from the platform besides computation: clocks, threads, a blocking signal and a lock (phase 9c-4). Android implements this
 * with `Thread`, `Semaphore`, `synchronized` and `SystemClock` (exactly what `LiveEngine` used directly before); iOS with `NSThread`, `NSCondition` and `NSRecursiveLock`.
 * Tests use a plain JVM version.
 */
interface LiveRuntime {
    /** Monotonic clock in ms (Android: `SystemClock.elapsedRealtime`). */
    fun elapsedMs(): Long

    /** Monotonic clock in ns (Android: `SystemClock.elapsedRealtimeNanos`, the same clock as the camera timestamps). */
    fun elapsedNs(): Long

    /** Starts a thread right away; a daemon thread does not keep the process alive (the sidecar saving does). */
    fun startThread(name: String, kind: LiveThreadKind, daemon: Boolean = true, body: () -> Unit): LiveThread

    /** Sleeps; false if the thread was interrupted (the loop then ends). */
    fun sleep(ms: Long): Boolean

    /** A reentrant lock (`synchronized` on Android). */
    fun newLock(): LiveLock

    /** A counting semaphore for the hand-over between source and pose thread. */
    fun newSignal(): LiveSignal

    fun logWarn(msg: String, t: Throwable? = null)
    fun logError(msg: String, t: Throwable? = null)
    fun logInfo(msg: String)
}

/** Which thread: the priority follows from it (Android: pose slightly above normal and `THREAD_PRIORITY_DISPLAY`, snapshots just above the minimum and `THREAD_PRIORITY_BACKGROUND`). */
enum class LiveThreadKind { Pose, Snapshot, Worker }

interface LiveThread {
    fun interrupt()
    fun join(timeoutMs: Long)
}

interface LiveLock {
    fun <T> withLock(block: () -> T): T
}

interface LiveSignal {
    /** Waits for a permit; false if the thread was interrupted. */
    fun acquire(): Boolean
    fun release()
}

/** A rear camera (on many devices this is only the logical main camera; the telephoto is then within the zoom range). */
class LensOption(val id: String, val label: String, val equivMm: Double)

class FrameSize(val width: Int, val height: Int)

/** What the device can do, for the settings. */
class CameraCaps(
    val lenses: List<LensOption>, val supports4k: Boolean, val videoStabilization: Boolean, val previewStabilization: Boolean,
    val minZoom: Float, val maxZoom: Float, val zoom: Float,
    /** The resolution of the analysis frame and the recording that the camera actually chose (after fallback). */
    val analysisSize: FrameSize?, val recordQuality: String,
)

/** The outcome of a recording: `uri` is the location of the video (null on failure, then `error` is the platform code). */
class RecordResult(val uri: String?, val error: Int, val durationSec: Double)

/**
 * The camera of the live mode, as far as the shared code needs it (phase 9c-4). Android: CameraX (`LiveCamera`); iOS: `AVCaptureSession`
 * (`IosCameraSource`) or, for the CI without a camera, a test video (`DebugVideoCameraSource`). The source delivers frames itself to `LiveEngine.offer`
 * (only when `LiveEngine.wantsFrames`, at most `targetFps`); binding to the screen (preview, lifecycle) is a platform matter.
 */
interface CameraSource {
    /** SENSOR_INFO_TIMESTAMP_SOURCE of the camera: `REALTIME` or `UNKNOWN` (see [SidecarClock]). */
    val timestampSource: String

    /** Reference pair (phone clock in ns, monotonic clock in ns) taken at a single instant when the recording starts. */
    val clockRef: Pair<Long, Long>

    /** Time (s) of the last frame in the time base of the analysis (camera timestamps since the first), for aligning the recording. */
    val lastFrameSec: Double

    /** Absolute camera timestamp (ns) at analysis time `sec`; null as long as there was no frame. */
    fun cameraNsAt(sec: Double): Long?

    /** Analysis time (s) of a phone time (see [LiveRuntime.elapsedNs]), for linking erg strokes to frames; null as long as there was no frame. */
    fun analysisSecOfPhone(phoneNanos: Long): Double?

    fun setZoom(ratio: Float)

    val isRecording: Boolean

    /**
     * Starts recording the video (with sound if `withAudio`). `onStarted` gets the time (in the time base of the analysis) of the first video frame, approximately.
     * `onFinished` comes once, after [stopRecording] or on an error. False if recording cannot start now.
     */
    fun startRecording(displayName: String, withAudio: Boolean, onStarted: (Double) -> Unit, onFinished: (RecordResult) -> Unit): Boolean

    fun stopRecording()
}

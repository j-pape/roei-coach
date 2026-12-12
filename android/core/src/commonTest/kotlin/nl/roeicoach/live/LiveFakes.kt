package nl.roeicoach.live

import nl.roeicoach.analysis.ArgbImage
import nl.roeicoach.analysis.DetectMode
import nl.roeicoach.analysis.PoseDetector
import nl.roeicoach.analysis.PoseDetectorFactory
import nl.roeicoach.core.LM
import nl.roeicoach.core.Landmark
import nl.roeicoach.core.Pose
import nl.roeicoach.core.RawFrame
import nl.roeicoach.core.makeRowerFrames
import nl.roeicoach.video.YuvFrame
import kotlin.math.roundToLong

/** A runtime without threads (the test steps the engine itself), with a clock that the test advances. */
class FakeRuntime : LiveRuntime {
    var nowNs = 1_000_000_000L
    val warnings = ArrayList<String>()
    val errors = ArrayList<String>()
    val infos = ArrayList<String>()
    val started = ArrayList<Pair<String, LiveThreadKind>>()
    val bodies = ArrayList<() -> Unit>()

    override fun elapsedMs(): Long = nowNs / 1_000_000
    override fun elapsedNs(): Long = nowNs
    override fun startThread(name: String, kind: LiveThreadKind, daemon: Boolean, body: () -> Unit): LiveThread {
        started.add(name to kind)
        bodies.add(body)
        return object : LiveThread {
            override fun interrupt() {}
            override fun join(timeoutMs: Long) {}
        }
    }
    override fun sleep(ms: Long): Boolean { nowNs += ms * 1_000_000; return true }
    override fun newLock(): LiveLock = object : LiveLock { override fun <T> withLock(block: () -> T): T = block() }
    override fun newSignal(): LiveSignal = object : LiveSignal {
        override fun acquire(): Boolean = true
        override fun release() {}
    }
    override fun logWarn(msg: String, t: Throwable?) { warnings.add(msg) }
    override fun logError(msg: String, t: Throwable?) { errors.add(msg + (t?.let { ": $it" } ?: "")) }
    override fun logInfo(msg: String) { infos.add(msg) }
}

/**
 * A fake rower for the live engine. The "video" is 1280x720 grey with a small bright block (the person) at the hip; the fake detector finds the block in the crop and
 * places the 33 landmarks of a synthetic rower ([makeRowerFrames], image coordinates) relative to it, so the whole chain (crop, detect, follow window, stroke detection) is exercised
 * without MediaPipe.
 */
object FakeScene {
    const val W = 1280
    const val H = 720
    const val FPS = 30.0
    private const val HIP_X = 0.5
    private const val HIP_Y = 0.62
    private const val HALF_W = 0.02   // block half width (fraction of the image width)
    private const val HALF_H = 0.05   // block half height (fraction of the image height)

    fun rower(spm: Double, seconds: Double): List<RawFrame> = makeRowerFrames(spm, 1, seconds, FPS.toInt(), noise = 0.0, width = W.toDouble(), height = H.toDouble())

    fun frame(): YuvFrame {
        val y = ByteArray(W * H) { 100 }
        for (yy in ((HIP_Y - HALF_H) * H).toInt() until ((HIP_Y + HALF_H) * H).toInt()) for (xx in ((HIP_X - HALF_W) * W).toInt() until ((HIP_X + HALF_W) * W).toInt()) y[yy * W + xx] = 235.toByte()
        val u = ByteArray(W * H / 4) { 128.toByte() }
        return YuvFrame(W, H, 0, 0, y, W, 1, u, W / 2, 1, u, W / 2, 1, bt709 = true, fullRange = false)
    }

    /** Detector that finds the block in the crop and returns the synthetic rower at the time of the timestamp. */
    class Detector(private val rowers: List<RawFrame>, val mode: DetectMode, val numPoses: Int, private val log: MutableList<String>) : PoseDetector {
        override val delegateUsed = "CPU"
        var detected = 0
        override fun detect(image: ArgbImage, timestampMs: Long): List<Pose> {
            val w = image.width
            val h = image.height
            var x0 = w; var x1 = -1; var y0 = h; var y1 = -1
            for (yy in 0 until h) for (xx in 0 until w) if ((image.pixels[yy * w + xx] and 0xFF) > 200) {
                if (xx < x0) x0 = xx; if (xx > x1) x1 = xx; if (yy < y0) y0 = yy; if (yy > y1) y1 = yy
            }
            if (x1 < 0) return emptyList()
            // crop-normalised edges of the block; the image-normalised block is known, so the crop frame (roi) follows from it
            val bl = x0.toDouble() / w; val br = (x1 + 1).toDouble() / w
            val bt = y0.toDouble() / h; val bb = (y1 + 1).toDouble() / h
            val roiW = (2 * HALF_W) / (br - bl)
            val roiH = (2 * HALF_H) / (bb - bt)
            val roiX = (HIP_X - HALF_W) - bl * roiW
            val roiY = (HIP_Y - HALF_H) - bt * roiH
            val k = (((timestampMs / 1000.0) * FPS).roundToLong().toInt()).coerceIn(0, rowers.size - 1)
            val pose = rowers[k].persons[0].map { Landmark((it.x - roiX) / roiW, (it.y - roiY) / roiH, it.z, it.v) }
            detected++
            log.add("$mode:1")
            return listOf(pose)
        }
        override fun close() { log.add("close") }
    }

    class Factory(private val rowers: List<RawFrame>) : PoseDetectorFactory {
        val log = ArrayList<String>()
        val made = ArrayList<Detector>()
        override fun create(model: nl.roeicoach.analysis.PoseModel, mode: DetectMode, numPoses: Int, preferGpu: Boolean): PoseDetector {
            log.add("create:${model.modelName}:$mode:$numPoses")
            return Detector(rowers, mode, numPoses, log).also { made.add(it) }
        }
    }
}

/** A fake camera: delivers frames to the engine with the same rules as the real ones (only when wanted, at most the target fps, only with a free buffer) and records "video" without a file. */
class FakeCamera(private val rt: FakeRuntime, private val engine: LiveEngine) : CameraSource {
    private val frame = FakeScene.frame()
    private var lastAcceptedSec = -1.0
    private var started: ((Double) -> Unit)? = null
    private var finished: ((RecordResult) -> Unit)? = null
    private var recStartSec = 0.0
    var offered = 0
    var zoomSet = 1f
    override val timestampSource = "REALTIME"
    override var clockRef: Pair<Long, Long> = 0L to 0L
    override var lastFrameSec = 0.0
    override fun cameraNsAt(sec: Double): Long = 5_000_000_000L + (sec * 1e9).toLong()
    override fun analysisSecOfPhone(phoneNanos: Long): Double = (phoneNanos - 5_000_000_000L) / 1e9
    override fun setZoom(ratio: Float) { zoomSet = ratio }
    override val isRecording: Boolean get() = finished != null

    /** A camera frame at `index / 30` seconds. */
    fun push(index: Int) {
        val sec = index / FakeScene.FPS
        rt.nowNs = 1_000_000_000L + (sec * 1e9).toLong()
        lastFrameSec = sec
        if (!engine.wantsFrames) return
        if (lastAcceptedSec >= 0 && sec - lastAcceptedSec < 0.92 / engine.targetFps) return
        val pf = engine.pool.obtain() ?: run { engine.stats.framesDropped++; return }
        pf.fillFrom(frame, 0)
        pf.timeSec = sec
        lastAcceptedSec = sec
        offered++
        engine.offer(pf)
    }

    override fun startRecording(displayName: String, withAudio: Boolean, onStarted: (Double) -> Unit, onFinished: (RecordResult) -> Unit): Boolean {
        if (finished != null) return false
        started = onStarted; finished = onFinished
        recStartSec = lastFrameSec
        onStarted(lastFrameSec)
        return true
    }

    override fun stopRecording() {
        val f = finished ?: return
        finished = null
        f(RecordResult("file:///fake/video.mp4", 0, lastFrameSec - recStartSec))
    }
}

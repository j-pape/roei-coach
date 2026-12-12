package nl.roeicoach.live

import nl.roeicoach.video.YuvFrame
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.ExperimentalAtomicApi

/**
 * A camera frame (YUV 4:2:0) in reused buffers. The camera delivers the frame on its own thread; we copy it (1-2 ms for 1080p),
 * close the camera frame immediately and hand this object to the analysis. If there is no free object, the source drops the frame (backpressure).
 * `retain`/`release` count the users.
 */
@OptIn(ExperimentalAtomicApi::class)
class PooledFrame internal constructor(private val pool: FramePool) {
    var y = ByteArray(0); var u = ByteArray(0); var v = ByteArray(0)
    private var ys = 0; private var yp = 0; private var us = 0; private var up = 0; private var vs = 0; private var vp = 0
    var width = 0; private set
    var height = 0; private set
    private var cropL = 0; private var cropT = 0
    private var bt709 = false; private var fullRange = true
    /** Rotation applied when displaying (clockwise, 0/90/180/270). */
    var rotation = 0
    /** Time (s) since the start of the session, from the camera timestamp. */
    var timeSec = 0.0
    /** Time (ns, [LiveRuntime.elapsedNs]) at which the frame arrived at the analysis; for the delay in the analysis info. */
    var arrivedNs = 0L
    internal val refs = AtomicInt(0)

    /** The platform has copied the planes into [y], [u] and [v]; this sets the layout of those arrays. */
    fun setLayout(
        yRow: Int, yPix: Int, uRow: Int, uPix: Int, vRow: Int, vPix: Int,
        w: Int, h: Int, cropLeft: Int, cropTop: Int, rotationDeg: Int, bt709: Boolean, fullRange: Boolean,
    ) {
        ys = yRow; yp = yPix; us = uRow; up = uPix; vs = vRow; vp = vPix
        width = w; height = h; cropL = cropLeft; cropT = cropTop; rotation = rotationDeg
        this.bt709 = bt709; this.fullRange = fullRange
    }

    /** Copy of a decoded video frame (replay source). */
    fun fillFrom(f: YuvFrame, rotationDeg: Int) {
        y = f.y.copyInto(if (y.size == f.y.size) y else ByteArray(f.y.size))
        u = f.u.copyInto(if (u.size == f.u.size) u else ByteArray(f.u.size))
        v = f.v.copyInto(if (v.size == f.v.size) v else ByteArray(f.v.size))
        setLayout(f.yRowStride, f.yPixelStride, f.uRowStride, f.uPixelStride, f.vRowStride, f.vPixelStride, f.width, f.height, f.cropLeft, f.cropTop, rotationDeg, f.bt709, f.fullRange)
    }

    fun yuv() = YuvFrame(width, height, cropL, cropT, y, ys, yp, u, us, up, v, vs, vp, bt709, fullRange)

    fun retain() { refs.addAndFetch(1) }
    fun release() { if (refs.addAndFetch(-1) == 0) pool.giveBack(this) }
}

@OptIn(ExperimentalAtomicApi::class)
class FramePool(private val lock: LiveLock, count: Int = 4) {
    private val free = ArrayDeque<PooledFrame>()
    init { repeat(count) { free.addLast(PooledFrame(this)) } }

    /** A free frame (counter at 1), or null if all buffers are in use. */
    fun obtain(): PooledFrame? = lock.withLock { free.removeFirstOrNull() }?.also { it.refs.store(1) }

    internal fun giveBack(f: PooledFrame) { lock.withLock { free.addLast(f) } }
}

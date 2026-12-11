package nl.roeicoach.live

import nl.roeicoach.video.YuvFrame
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicInteger

/**
 * A camera frame (YUV 4:2:0) in reused buffers. The camera delivers the frame on its own thread; we copy it (1-2 ms for 1080p),
 * close the camera frame immediately and hand this object to the analysis. If there is no free object, the source drops the frame (backpressure).
 * The frame is used by the pose thread and the hull thread: `retain`/`release` count.
 */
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
    /** Time (ns, SystemClock.elapsedRealtimeNanos) at which the frame arrived at the analysis; for the delay in the analysis info. */
    var arrivedNs = 0L
    internal val refs = AtomicInteger(0)

    private fun copy(b: ByteBuffer, into: ByteArray): ByteArray {
        val d = b.duplicate()
        val a = if (into.size == d.remaining()) into else ByteArray(d.remaining())
        d.get(a)
        return a
    }

    fun fill(
        py: ByteBuffer, pu: ByteBuffer, pv: ByteBuffer, yRow: Int, yPix: Int, uRow: Int, uPix: Int, vRow: Int, vPix: Int,
        w: Int, h: Int, cropLeft: Int, cropTop: Int, rotationDeg: Int, bt709: Boolean, fullRange: Boolean,
    ) {
        y = copy(py, y); u = copy(pu, u); v = copy(pv, v)
        ys = yRow; yp = yPix; us = uRow; up = uPix; vs = vRow; vp = vPix
        width = w; height = h; cropL = cropLeft; cropT = cropTop; rotation = rotationDeg
        this.bt709 = bt709; this.fullRange = fullRange
    }

    /** Copy of a decoded video frame (replay source). */
    fun fillFrom(f: YuvFrame, rotationDeg: Int) {
        y = f.y.copyInto(if (y.size == f.y.size) y else ByteArray(f.y.size))
        u = f.u.copyInto(if (u.size == f.u.size) u else ByteArray(f.u.size))
        v = f.v.copyInto(if (v.size == f.v.size) v else ByteArray(f.v.size))
        ys = f.yRowStride; yp = f.yPixelStride; us = f.uRowStride; up = f.uPixelStride; vs = f.vRowStride; vp = f.vPixelStride
        width = f.width; height = f.height; cropL = f.cropLeft; cropT = f.cropTop; rotation = rotationDeg
        bt709 = f.bt709; fullRange = f.fullRange
    }

    fun yuv() = YuvFrame(width, height, cropL, cropT, y, ys, yp, u, us, up, v, vs, vp, bt709, fullRange)

    fun retain() { refs.incrementAndGet() }
    fun release() { if (refs.decrementAndGet() == 0) pool.giveBack(this) }
}

class FramePool(count: Int = 4) {
    private val free = java.util.concurrent.ConcurrentLinkedQueue<PooledFrame>()
    init { repeat(count) { free.add(PooledFrame(this)) } }

    /** A free frame (counter at 1), or null if all buffers are in use. */
    fun obtain(): PooledFrame? = free.poll()?.also { it.refs.set(1) }

    internal fun giveBack(f: PooledFrame) { free.add(f) }
}

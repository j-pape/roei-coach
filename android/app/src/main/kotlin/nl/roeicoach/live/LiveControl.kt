package nl.roeicoach.live

import kotlin.math.max
import kotlin.math.min

/** Level of the rower size warning. */
enum class SizeLevel { Ok, Soft, Hard }

/**
 * Warning "rower too small in frame": median of the hull length (source pixels) over the last [LiveParams.SIZE_MEDIAN_FRAMES] frames with a
 * rower. Soft < [LiveParams.SIZE_SOFT_PX], hard < [LiveParams.SIZE_HARD_PX]; back to a lower level only at the threshold x
 * [LiveParams.SIZE_RECOVER_FACTOR] (hysteresis).
 */
class SizeGuard(
    private val soft: Double = LiveParams.SIZE_SOFT_PX,
    private val hard: Double = LiveParams.SIZE_HARD_PX,
    private val recover: Double = LiveParams.SIZE_RECOVER_FACTOR,
    private val window: Int = LiveParams.SIZE_MEDIAN_FRAMES,
) {
    private val buf = ArrayDeque<Double>()
    var level = SizeLevel.Ok; private set
    var medianPx = 0.0; private set

    fun add(torsoPx: Double): SizeLevel {
        buf.addLast(torsoPx)
        while (buf.size > window) buf.removeFirst()
        if (buf.size < min(window, 8)) return level
        val m = buf.sorted().let { it[it.size / 2] }
        medianPx = m
        level = when (level) {
            SizeLevel.Hard -> if (m >= hard * recover) (if (m >= soft * recover) SizeLevel.Ok else SizeLevel.Soft) else SizeLevel.Hard
            SizeLevel.Soft -> if (m < hard) SizeLevel.Hard else if (m >= soft * recover) SizeLevel.Ok else SizeLevel.Soft
            SizeLevel.Ok -> if (m < hard) SizeLevel.Hard else if (m < soft) SizeLevel.Soft else SizeLevel.Ok
        }
        return level
    }

    fun reset() { buf.clear(); level = SizeLevel.Ok; medianPx = 0.0 }
}

/**
 * Calm zoom control: keeps the hull between [LiveParams.ZOOM_TARGET_MIN_PX] and [LiveParams.ZOOM_TARGET_MAX_PX]. Nothing within that range
 * (dead zone), outside it one step towards the middle (at most [LiveParams.ZOOM_MAX_STEP]) and then wait at least [LiveParams.ZOOM_MIN_INTERVAL_MS],
 * so that the control does not hunt. Returns the new zoom factor or null.
 */
class AutoZoom(
    private val minPx: Double = LiveParams.ZOOM_TARGET_MIN_PX,
    private val maxPx: Double = LiveParams.ZOOM_TARGET_MAX_PX,
    private val minIntervalMs: Long = LiveParams.ZOOM_MIN_INTERVAL_MS,
    private val maxStep: Double = LiveParams.ZOOM_MAX_STEP,
) {
    private var lastStepAtMs = Long.MIN_VALUE / 2

    fun update(nowMs: Long, torsoMedianPx: Double, zoom: Double, minZoom: Double, maxZoom: Double): Double? {
        if (torsoMedianPx <= 0 || nowMs - lastStepAtMs < minIntervalMs) return null
        if (torsoMedianPx in minPx..maxPx) return null
        val mid = (minPx + maxPx) / 2
        var factor = mid / torsoMedianPx
        factor = factor.coerceIn(1.0 / maxStep, maxStep)
        val target = (zoom * factor).coerceIn(minZoom, maxZoom)
        if (kotlin.math.abs(target / zoom - 1) < 0.03) return null
        lastStepAtMs = nowMs
        return target
    }

    fun noteManualChange(nowMs: Long) { lastStepAtMs = nowMs }
}

/**
 * Analysis speed: if the average processing time per frame ([LiveParams.GOVERNOR_WINDOW_FRAMES] frames) goes above [LiveParams.SLOW_MS], the
 * app analyses [LiveParams.FPS_FALLBACK] instead of [LiveParams.FPS_FULL] frames per second (the recording stays 30 fps). Back only after [LiveParams.RECOVER_HOLD_SEC] below
 * [LiveParams.FAST_MS] (hysteresis).
 */
class AnalysisGovernor {
    private val buf = ArrayDeque<Double>()
    var fps = LiveParams.FPS_FULL; private set
    var avgMs = 0.0; private set
    private var fastSinceSec: Double? = null

    /** `costMs`: processing time of this frame (the slowest of the steps, since they run in parallel); `nowSec`: monotonic time. Returns true if the fps changed. */
    fun add(costMs: Double, nowSec: Double): Boolean {
        buf.addLast(costMs)
        while (buf.size > LiveParams.GOVERNOR_WINDOW_FRAMES) buf.removeFirst()
        if (buf.size < LiveParams.GOVERNOR_WINDOW_FRAMES / 2) return false
        avgMs = buf.average()
        if (fps == LiveParams.FPS_FULL) {
            if (avgMs > LiveParams.SLOW_MS) { fps = LiveParams.FPS_FALLBACK; fastSinceSec = null; buf.clear(); return true }
        } else {
            if (avgMs < LiveParams.FAST_MS) {
                val s = fastSinceSec ?: nowSec.also { fastSinceSec = it }
                if (nowSec - s >= LiveParams.RECOVER_HOLD_SEC) { fps = LiveParams.FPS_FULL; fastSinceSec = null; buf.clear(); return true }
            } else fastSinceSec = null
        }
        return false
    }
}

/** Small helper functions for the time distribution. */
internal fun maxOf2(a: Double, b: Double) = max(a, b)

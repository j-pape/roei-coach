package nl.roeicoach.live

import kotlin.math.max
import kotlin.math.min

/** Niveau van de roeiergrootte-waarschuwing. */
enum class SizeLevel { Ok, Soft, Hard }

/**
 * Waarschuwing "roeier te klein in beeld": mediaan van de romplengte (bronpixels) over de laatste [LiveParams.SIZE_MEDIAN_FRAMES] beelden met
 * roeier. Zacht < [LiveParams.SIZE_SOFT_PX], hard < [LiveParams.SIZE_HARD_PX]; terug naar een lager niveau pas bij de drempel x
 * [LiveParams.SIZE_RECOVER_FACTOR] (hysterese).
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
 * Rustige zoomregeling: houdt de romp tussen [LiveParams.ZOOM_TARGET_MIN_PX] en [LiveParams.ZOOM_TARGET_MAX_PX]. Binnen dat gebied niets
 * (dode zone), erbuiten één stap naar het midden (hoogstens [LiveParams.ZOOM_MAX_STEP]) en daarna minstens [LiveParams.ZOOM_MIN_INTERVAL_MS] wachten,
 * zodat de regeling niet pompt. Geeft de nieuwe zoomfactor of null.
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
 * Analyse-snelheid: gaat de gemiddelde verwerkingstijd per beeld ([LiveParams.GOVERNOR_WINDOW_FRAMES] beelden) boven [LiveParams.SLOW_MS], dan
 * analyseert de app [LiveParams.FPS_FALLBACK] in plaats van [LiveParams.FPS_FULL] beelden per seconde (de opname blijft 30 fps). Terug pas na [LiveParams.RECOVER_HOLD_SEC] onder
 * [LiveParams.FAST_MS] (hysterese).
 */
class AnalysisGovernor {
    private val buf = ArrayDeque<Double>()
    var fps = LiveParams.FPS_FULL; private set
    var avgMs = 0.0; private set
    private var fastSinceSec: Double? = null

    /** `costMs`: verwerkingstijd van dit beeld (de langzaamste van de stappen, want die lopen parallel); `nowSec`: monotone tijd. Geeft true als de fps veranderde. */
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

/** Kleine hulpfuncties voor de tijdsverdeling. */
internal fun maxOf2(a: Double, b: Double) = max(a, b)

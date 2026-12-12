package nl.roeicoach.live

import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt

/** One GPS measurement: time (s, monotonic), speed (m/s; null = the device gave no speed), accuracy (m; null = unknown), position. */
class GpsFix(val tSec: Double, val speedMps: Double?, val accuracyM: Double?, val lat: Double, val lon: Double)

/** GPS tracking of the platform (Android: Fused Location Provider, iOS: CoreLocation); every fix goes to the callback given at creation. Foreground only. */
interface LiveGps {
    fun start()
    fun stop()
}

/** The displayed GPS values. `speedMps` null = no usable speed (yet). */
class GpsReading(val speedMps: Double?, val weak: Boolean, val hasFix: Boolean) {
    /** Time per 500 m in seconds, or null without speed (or standstill). */
    val splitSec: Double? get() = speedMps?.let { GpsMath.splitSec(it) }
    val kmh: Double? get() = speedMps?.let { it * 3.6 }

    companion object { val NONE = GpsReading(null, false, false) }
}

object GpsMath {
    /** Like toRadians in the JDK (17): degrees x this constant. */
    private const val DEG_TO_RAD = 0.017453292519943295

    /** Time per 500 m (s) at `speedMps`; null at standstill or below [LiveParams.GPS_MIN_SPEED]. 4 m/s -> 125 s. */
    fun splitSec(speedMps: Double): Double? = if (speedMps < LiveParams.GPS_MIN_SPEED) null else 500.0 / speedMps

    /** "m:ss" rounded to whole seconds (2:05). */
    fun formatSplit(sec: Double): String {
        val s = sec.roundToInt()
        val rest = s % 60
        return "${s / 60}:${if (rest < 10) "0" else ""}$rest"
    }

    /** Distance in metres between two positions (equirectangular approximation, more than good enough for 1 s between fixes). */
    fun distanceM(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6_371_000.0
        val x = (lon2 - lon1) * DEG_TO_RAD * cos(((lat1 + lat2) / 2) * DEG_TO_RAD)
        val y = (lat2 - lat1) * DEG_TO_RAD
        return hypot(x, y) * r
    }
}

/**
 * Smoothing of the GPS speed: average over the last [windowSec] seconds (the coach follows the boat, the phone speed is the
 * boat speed). If a fix has no speed, it follows from the distance to the previous fix. "Weak" with poor accuracy or an
 * outdated fix.
 */
class SpeedSmoother(
    private val windowSec: Double = LiveParams.GPS_WINDOW_SEC,
    private val poorAccuracyM: Double = LiveParams.GPS_POOR_ACCURACY_M,
    private val staleSec: Double = LiveParams.GPS_STALE_SEC,
) {
    private class S(val t: Double, val v: Double)
    private val samples = ArrayList<S>()
    private var last: GpsFix? = null
    private var lastAccuracy: Double? = null

    fun add(fix: GpsFix) {
        val prev = last
        val v = fix.speedMps ?: prev?.let { p ->
            val dt = fix.tSec - p.tSec
            if (dt > 0.05) GpsMath.distanceM(p.lat, p.lon, fix.lat, fix.lon) / dt else null
        }
        if (v != null && v >= 0 && v < 30) samples.add(S(fix.tSec, v))
        samples.removeAll { fix.tSec - it.t > windowSec }
        last = fix
        lastAccuracy = fix.accuracyM
    }

    /** The displayed value at time `nowSec` (for the ageing). */
    fun reading(nowSec: Double): GpsReading {
        val l = last ?: return GpsReading.NONE
        val stale = nowSec - l.tSec > staleSec
        val recent = samples.filter { nowSec - it.t <= windowSec }
        val speed = if (recent.isEmpty() || stale) null else recent.map { it.v }.average()
        val poor = lastAccuracy?.let { it > poorAccuracyM } ?: false
        return GpsReading(speed, weak = stale || poor, hasFix = true)
    }
}

/**
 * The GPS state of one live session, platform independent: the smoothed reading for the display and the points for the sidecar.
 * The ViewModel feeds it with the fixes of the platform's [LiveGps] and guards [record]/[points] with its own lock.
 */
class GpsTrack(private val smoother: SpeedSmoother = SpeedSmoother()) {
    private val points = ArrayList<GpsPoint>()

    /** Smooths the fix and returns the reading to display at `nowSec` (the same time base as [GpsFix.tSec]). */
    fun onFix(fix: GpsFix, nowSec: Double): GpsReading { smoother.add(fix); return smoother.reading(nowSec) }

    /** The ageing of the displayed value ("GPS zwak" if no new fix arrives). */
    fun reading(nowSec: Double): GpsReading = smoother.reading(nowSec)

    /** Adds the fix to the track of the recording, `tSec` seconds after the start of the recording (the sidecar format of [GpsPoint]). */
    fun record(fix: GpsFix, tSec: Double) { points.add(GpsPoint(tSec, fix.lat, fix.lon, fix.speedMps, fix.accuracyM)) }

    fun clear() { points.clear() }
    fun points(): List<GpsPoint> = points.toList()
}

/**
 * Maps the values of a platform location to a [GpsFix] with the validity rules of Android's `GpsTracker` (speed only if the device gave one, accuracy only if known).
 * Used by iOS (CLLocation), where the values come as plain numbers so that the mapping can be tested without CoreLocation.
 */
object GpsFixMapper {
    /** A fix older than this is a cached position that CoreLocation hands out right after starting; it says nothing about the speed now. */
    const val MAX_AGE_SEC = 10.0

    /**
     * `nowSec` is the monotonic clock of the live runtime (the time base of [GpsFix.tSec], like `elapsedRealtimeNanos` on Android); `ageSec` is how long ago the location was measured
     * (the wall-clock difference between now and the timestamp of the location), so the fix gets the time of the measurement, not of its delivery.
     * Negative speed or accuracy are CoreLocation's "invalid" (null here); a negative horizontal accuracy also means that the position itself is invalid: no fix.
     * Not used: the course (not in the sidecar) and the speed accuracy (Android has no such value either).
     */
    fun fromLocation(nowSec: Double, ageSec: Double, lat: Double, lon: Double, speedMps: Double, horizontalAccuracyM: Double): GpsFix? {
        if (horizontalAccuracyM < 0 || horizontalAccuracyM.isNaN() || lat.isNaN() || lon.isNaN()) return null
        if (ageSec > MAX_AGE_SEC) return null
        val speed = if (speedMps >= 0 && !speedMps.isNaN()) speedMps else null
        return GpsFix(nowSec - ageSec.coerceAtLeast(0.0), speed, horizontalAccuracyM, lat, lon)
    }
}

package nl.roeicoach.live

import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt

/** Eén GPS-meting: tijd (s, monotoon), snelheid (m/s; null = het toestel gaf geen snelheid), nauwkeurigheid (m; null = onbekend), positie. */
class GpsFix(val tSec: Double, val speedMps: Double?, val accuracyM: Double?, val lat: Double, val lon: Double)

/** De getoonde GPS-waarden. `speedMps` null = (nog) geen bruikbare snelheid. */
class GpsReading(val speedMps: Double?, val weak: Boolean, val hasFix: Boolean) {
    /** Tijd per 500 m in seconden, of null zonder snelheid (of stilstand). */
    val splitSec: Double? get() = speedMps?.let { GpsMath.splitSec(it) }
    val kmh: Double? get() = speedMps?.let { it * 3.6 }

    companion object { val NONE = GpsReading(null, false, false) }
}

object GpsMath {
    /** Zoals toRadians in de JDK (17): graden x deze constante. */
    private const val DEG_TO_RAD = 0.017453292519943295

    /** Tijd per 500 m (s) bij `speedMps`; null bij stilstand of onder [LiveParams.GPS_MIN_SPEED]. 4 m/s -> 125 s. */
    fun splitSec(speedMps: Double): Double? = if (speedMps < LiveParams.GPS_MIN_SPEED) null else 500.0 / speedMps

    /** "m:ss" met afronding op hele seconden (2:05). */
    fun formatSplit(sec: Double): String {
        val s = sec.roundToInt()
        val rest = s % 60
        return "${s / 60}:${if (rest < 10) "0" else ""}$rest"
    }

    /** Afstand in meters tussen twee posities (equirectangulaire benadering, ruim goed genoeg voor 1 s tussen fixes). */
    fun distanceM(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6_371_000.0
        val x = (lon2 - lon1) * DEG_TO_RAD * cos(((lat1 + lat2) / 2) * DEG_TO_RAD)
        val y = (lat2 - lat1) * DEG_TO_RAD
        return hypot(x, y) * r
    }
}

/**
 * Gladstrijken van de GPS-snelheid: gemiddelde over de laatste [windowSec] seconden (de coach volgt de boot, de telefoonsnelheid is de
 * bootsnelheid). Heeft een fix geen snelheid, dan volgt die uit de afstand tot de vorige fix. "Zwak" bij een slechte nauwkeurigheid of een
 * verouderde fix.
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

    /** De getoonde waarde op tijdstip `nowSec` (voor de veroudering). */
    fun reading(nowSec: Double): GpsReading {
        val l = last ?: return GpsReading.NONE
        val stale = nowSec - l.tSec > staleSec
        val recent = samples.filter { nowSec - it.t <= windowSec }
        val speed = if (recent.isEmpty() || stale) null else recent.map { it.v }.average()
        val poor = lastAccuracy?.let { it > poorAccuracyM } ?: false
        return GpsReading(speed, weak = stale || poor, hasFix = true)
    }
}

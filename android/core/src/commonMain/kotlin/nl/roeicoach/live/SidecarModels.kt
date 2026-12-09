package nl.roeicoach.live

/**
 * Klokgegevens (sidecar schemaVersion 2): absolute cameratijdstempel (ns) van het eerste beeld in het zijspoor (videotijd 0), de bron van de camerastempels
 * (`REALTIME` of `UNKNOWN`, SENSOR_INFO_TIMESTAMP_SOURCE) en een referentiepaar (`elapsedRealtimeNanos`, `System.nanoTime`) genomen bij het starten van de opname.
 * Zie `nl.roeicoach.core.erg.ErgClock` voor de mapping naar de telefoonklok van het erg-log.
 */
class SidecarClock(val frame0CameraNs: Long, val timestampSource: String, val refElapsedRealtimeNs: Long, val refNanoTimeNs: Long) {
    fun mapping() = nl.roeicoach.core.erg.ErgClock.phoneVideoMap(frame0CameraNs, nl.roeicoach.core.erg.ErgClock.sourceOf(timestampSource), refElapsedRealtimeNs, refNanoTimeNs)
}

/** Eén GPS-punt in het zijspoor: tijd (s) vanaf het begin van de opname, positie, snelheid (m/s) en nauwkeurigheid (m). */
class GpsPoint(val t: Double, val lat: Double, val lon: Double, val speedMps: Double?, val accuracyM: Double?)

/** GPS bij het afspelen van een opname: gladgestreken snelheid (venster [LiveParams.GPS_WINDOW_SEC]) op afspeeltijd `t` uit de GPS-punten van het zijspoor. */
object GpsPlayback {
    fun at(points: List<GpsPoint>, t: Double): GpsReading {
        if (points.isEmpty()) return GpsReading.NONE
        val s = SpeedSmoother()
        for (p in points) {
            if (p.t > t) break
            s.add(GpsFix(p.t, p.speedMps, p.accuracyM, p.lat, p.lon))
        }
        return s.reading(t)
    }
}

package nl.roeicoach.live

/**
 * Clock data (sidecar schemaVersion 2): absolute camera timestamp (ns) of the first frame in the sidecar (video time 0), the source of the camera timestamps
 * (`REALTIME` or `UNKNOWN`, SENSOR_INFO_TIMESTAMP_SOURCE) and a reference pair (`elapsedRealtimeNanos`, `System.nanoTime`) taken when the recording starts.
 * See `nl.roeicoach.core.erg.ErgClock` for the mapping to the phone clock of the erg log.
 */
class SidecarClock(val frame0CameraNs: Long, val timestampSource: String, val refElapsedRealtimeNs: Long, val refNanoTimeNs: Long) {
    fun mapping() = nl.roeicoach.core.erg.ErgClock.phoneVideoMap(frame0CameraNs, nl.roeicoach.core.erg.ErgClock.sourceOf(timestampSource), refElapsedRealtimeNs, refNanoTimeNs)
}

/** One GPS point in the sidecar: time (s) from the start of the recording, position, speed (m/s) and accuracy (m). */
class GpsPoint(val t: Double, val lat: Double, val lon: Double, val speedMps: Double?, val accuracyM: Double?)

/** GPS during playback of a recording: smoothed speed (window [LiveParams.GPS_WINDOW_SEC]) at playback time `t` from the GPS points of the sidecar. */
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

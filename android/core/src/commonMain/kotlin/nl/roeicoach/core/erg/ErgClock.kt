// Clock mapping camera -> phone -> video (step C). Kotlin only, pure. The erg log uses `elapsedRealtimeNanos` (the phone clock); the video has its own time (s from
// the first frame of the sidecar). The sidecar (schemaVersion 2) stores the absolute camera timestamp of that first frame, the source of the camera timestamps and a
// reference pair (elapsedRealtimeNanos, System.nanoTime) taken at the same instant. From this follows `PhoneVideoMap` for `ErgSync`.
package nl.roeicoach.core.erg

/** SENSOR_INFO_TIMESTAMP_SOURCE: REALTIME = timestamps in the `elapsedRealtimeNanos` clock; UNKNOWN = an arbitrary monotonic clock (usually CLOCK_MONOTONIC = `System.nanoTime`). */
enum class CameraTimestampSource { REALTIME, UNKNOWN }

/** Outcome of the mapping: the offset, the estimated uncertainty (ms, uncertain: to be measured on a real device) and a short explanation. */
class ClockMapping(val map: PhoneVideoMap, val uncertaintyMs: Double, val source: CameraTimestampSource, val note: String) {
    /** Video time (s) of a phone time in `elapsedRealtimeNanos`. */
    fun videoSecOfPhoneNanos(phoneNanos: Long): Double = phoneNanos / 1e9 + map.videoMinusPhoneSec
}

object ErgClock {
    /** Uncertainty (ms) for REALTIME: timestamp = start of exposure, the erg log = arrival of the message (the fit and the pairing absorb the rest). Uncertain. */
    const val UNCERTAINTY_REALTIME_MS = 50.0

    /** Uncertainty (ms) for UNKNOWN: the relation of the camera clock to the phone clock is assumed (CLOCK_MONOTONIC), not measured. Uncertain. */
    const val UNCERTAINTY_UNKNOWN_MS = 300.0

    /**
     * `frame0CameraNs`: absolute camera timestamp (ns) of the first frame in the sidecar (video time 0). REALTIME: that is already phone time, so `video = phone - frame0`.
     * UNKNOWN: the camera clock is taken as `System.nanoTime` and mapped to `elapsedRealtimeNanos` with the reference pair (taken at one instant):
     * `phone = camera + (refElapsedRealtimeNs - refNanoTimeNs)`. This differs from REALTIME because `nanoTime` does not keep counting in deep sleep (the screen is on while recording).
     */
    fun phoneVideoMap(frame0CameraNs: Long, source: CameraTimestampSource, refElapsedRealtimeNs: Long, refNanoTimeNs: Long): ClockMapping = when (source) {
        CameraTimestampSource.REALTIME ->
            ClockMapping(PhoneVideoMap(-frame0CameraNs / 1e9), UNCERTAINTY_REALTIME_MS, source, "camerastempels in de telefoonklok (REALTIME)")
        CameraTimestampSource.UNKNOWN -> {
            val phoneOfFrame0 = frame0CameraNs + (refElapsedRealtimeNs - refNanoTimeNs)
            ClockMapping(PhoneVideoMap(-phoneOfFrame0 / 1e9), UNCERTAINTY_UNKNOWN_MS, source, "cameraklok onbekend: aangenomen CLOCK_MONOTONIC, gezet met het referentiepaar; grotere onzekerheid")
        }
    }

    /** Reads the source name from the sidecar ("REALTIME", otherwise UNKNOWN). */
    fun sourceOf(name: String?): CameraTimestampSource = if (name == "REALTIME") CameraTimestampSource.REALTIME else CameraTimestampSource.UNKNOWN
}

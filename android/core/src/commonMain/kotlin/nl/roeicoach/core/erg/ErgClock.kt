// Klokmapping camera -> telefoon -> video (stap C). Alleen Kotlin, puur. Het erg-log gebruikt `elapsedRealtimeNanos` (de telefoonklok); de video heeft zijn eigen tijd (s vanaf
// het eerste beeld van het zijspoor). De sidecar (schemaVersion 2) bewaart de absolute cameratijdstempel van dat eerste beeld, de bron van de camerastempels en een
// referentiepaar (elapsedRealtimeNanos, System.nanoTime) dat op hetzelfde ogenblik is genomen. Hieruit volgt `PhoneVideoMap` voor `ErgSync`.
package nl.roeicoach.core.erg

/** SENSOR_INFO_TIMESTAMP_SOURCE: REALTIME = stempels in de `elapsedRealtimeNanos`-klok; UNKNOWN = een willekeurige monotone klok (meestal CLOCK_MONOTONIC = `System.nanoTime`). */
enum class CameraTimestampSource { REALTIME, UNKNOWN }

/** Uitkomst van de mapping: de verschuiving, de geschatte onzekerheid (ms, onzeker: te meten op een echt toestel) en een korte toelichting. */
class ClockMapping(val map: PhoneVideoMap, val uncertaintyMs: Double, val source: CameraTimestampSource, val note: String) {
    /** Videotijd (s) van een telefoontijd in `elapsedRealtimeNanos`. */
    fun videoSecOfPhoneNanos(phoneNanos: Long): Double = phoneNanos / 1e9 + map.videoMinusPhoneSec
}

object ErgClock {
    /** Onzekerheid (ms) bij REALTIME: stempel = begin belichting, het erg-log = aankomst van het bericht (de fit en de koppeling vangen de rest op). Onzeker. */
    const val UNCERTAINTY_REALTIME_MS = 50.0

    /** Onzekerheid (ms) bij UNKNOWN: de verhouding van de cameraklok tot de telefoonklok is aangenomen (CLOCK_MONOTONIC), niet gemeten. Onzeker. */
    const val UNCERTAINTY_UNKNOWN_MS = 300.0

    /**
     * `frame0CameraNs`: absolute cameratijdstempel (ns) van het eerste beeld in de sidecar (videotijd 0). REALTIME: dat is al telefoontijd, dus `video = phone - frame0`.
     * UNKNOWN: de cameraklok wordt als `System.nanoTime` opgevat en met het referentiepaar (genomen op één ogenblik) naar `elapsedRealtimeNanos` gezet:
     * `phone = camera + (refElapsedRealtimeNs - refNanoTimeNs)`. Dit verschilt van REALTIME doordat `nanoTime` niet doortelt in diepe slaap (bij opname is het scherm aan).
     */
    fun phoneVideoMap(frame0CameraNs: Long, source: CameraTimestampSource, refElapsedRealtimeNs: Long, refNanoTimeNs: Long): ClockMapping = when (source) {
        CameraTimestampSource.REALTIME ->
            ClockMapping(PhoneVideoMap(-frame0CameraNs / 1e9), UNCERTAINTY_REALTIME_MS, source, "camerastempels in de telefoonklok (REALTIME)")
        CameraTimestampSource.UNKNOWN -> {
            val phoneOfFrame0 = frame0CameraNs + (refElapsedRealtimeNs - refNanoTimeNs)
            ClockMapping(PhoneVideoMap(-phoneOfFrame0 / 1e9), UNCERTAINTY_UNKNOWN_MS, source, "cameraklok onbekend: aangenomen CLOCK_MONOTONIC, gezet met het referentiepaar; grotere onzekerheid")
        }
    }

    /** Leest de bronnaam uit de sidecar ("REALTIME", anders UNKNOWN). */
    fun sourceOf(name: String?): CameraTimestampSource = if (name == "REALTIME") CameraTimestampSource.REALTIME else CameraTimestampSource.UNKNOWN
}

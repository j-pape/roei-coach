package nl.roeicoach.live

/** What the camera screens ask of the screen orientation (the same policy as Android: `SENSOR_LANDSCAPE`, `LOCKED` while recording, `UNSPECIFIED` outside the camera screens). */
enum class OrientationRequest { FREE_PORTRAIT, LANDSCAPE_SENSOR, LANDSCAPE_LOCKED }

/**
 * The orientation of the camera screens as a small state machine (used on iOS, where the requests are asynchronous and one stale request after leaving leaves the whole app stuck in landscape):
 * `enter` = landscape with the sensor (both landscape sides), `setRecording(true)` = lock the current landscape, `leave` = back to free/portrait. After `leave`, a late `setRecording`
 * (the recording state flips at the same moment the screen closes) is ignored, so the last request of a visit is always [OrientationRequest.FREE_PORTRAIT]. Requests are only passed on when they change.
 */
class OrientationPolicy(private val apply: (OrientationRequest) -> Unit) {
    private var open = false
    private var recording = false
    var last: OrientationRequest? = null
        private set

    private fun push(r: OrientationRequest) { if (r != last) { last = r; apply(r) } }

    fun enter() { open = true; push(if (recording) OrientationRequest.LANDSCAPE_LOCKED else OrientationRequest.LANDSCAPE_SENSOR) }
    fun setRecording(on: Boolean) { recording = on; if (open) push(if (on) OrientationRequest.LANDSCAPE_LOCKED else OrientationRequest.LANDSCAPE_SENSOR) }
    fun leave() { open = false; recording = false; push(OrientationRequest.FREE_PORTRAIT) }
}

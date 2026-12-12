package nl.roeicoach.live

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import nl.roeicoach.ui.logWarn
import platform.CoreLocation.CLActivityTypeOtherNavigation
import platform.CoreLocation.CLLocation
import platform.CoreLocation.CLLocationManager
import platform.CoreLocation.CLLocationManagerDelegateProtocol
import platform.CoreLocation.kCLAuthorizationStatusAuthorizedAlways
import platform.CoreLocation.kCLAuthorizationStatusAuthorizedWhenInUse
import platform.CoreLocation.kCLAuthorizationStatusNotDetermined
import platform.CoreLocation.kCLDistanceFilterNone
import platform.CoreLocation.kCLLocationAccuracyBest
import platform.Foundation.NSError
import platform.Foundation.timeIntervalSinceNow
import platform.darwin.NSObject

/**
 * CoreLocation for Live (phase 9c-6), one manager for the whole app: the authorisation state (for the permission flow, as Compose state) and the location updates.
 * It must be touched on the main thread first (the delegate callbacks come on the thread that created the manager); Compose and the live ViewModel do that.
 *
 * Choices (the counterpart of Android's `GpsTracker`, foreground only, no background mode in the Info.plist):
 * - `kCLLocationAccuracyBest`: GPS-based, delivers about 1 Hz while moving, and the Doppler speed is the same quality as with `BestForNavigation`. `BestForNavigation` additionally fuses
 *   motion sensors and keeps the radio at full power; that costs battery during a long training and does not make the boat speed better.
 * - `activityType = other navigation`: the documented type for boats, trains and the like; `fitness` assumes a person on foot or on a bike and lets the system filter and pause accordingly.
 * - `pausesLocationUpdatesAutomatically = false`: otherwise iOS can stop the updates when it thinks the user stands still, which would freeze the split.
 */
@OptIn(ExperimentalForeignApi::class)
object IosLocation {
    private val manager = CLLocationManager()
    private var listener: ((GpsFix) -> Unit)? = null

    /** Location may be used while the app is open (the app never asks for "always"). Compose state: the permission flow follows the answer of the dialog. */
    var granted by mutableStateOf(isGranted(manager.authorizationStatus))
        private set

    val notDetermined: Boolean get() = manager.authorizationStatus == kCLAuthorizationStatusNotDetermined

    private val delegate = object : NSObject(), CLLocationManagerDelegateProtocol {
        override fun locationManagerDidChangeAuthorization(manager: CLLocationManager) {
            granted = isGranted(manager.authorizationStatus)
        }

        override fun locationManager(manager: CLLocationManager, didUpdateLocations: List<*>) {
            val cb = listener ?: return
            for (l in didUpdateLocations) (l as? CLLocation)?.let { loc -> fixOf(loc)?.let(cb) }
        }

        override fun locationManager(manager: CLLocationManager, didFailWithError: NSError) {
            // typically "location unknown" for a moment, or denied; the split panel says "Geen GPS" until a fix arrives
            logWarn("RoeiCoach", "location failed: ${didFailWithError.code} ${didFailWithError.localizedDescription}")
        }
    }

    init {
        manager.delegate = delegate
        manager.desiredAccuracy = kCLLocationAccuracyBest
        manager.distanceFilter = kCLDistanceFilterNone
        manager.activityType = CLActivityTypeOtherNavigation
        manager.pausesLocationUpdatesAutomatically = false
        manager.allowsBackgroundLocationUpdates = false
    }

    private fun isGranted(status: Int) = status == kCLAuthorizationStatusAuthorizedWhenInUse || status == kCLAuthorizationStatusAuthorizedAlways

    /** The system dialog "while using the app" (only shows the first time; afterwards the answer stays and nothing happens). */
    fun requestWhenInUse() { manager.requestWhenInUseAuthorization() }

    fun start(onFix: (GpsFix) -> Unit) {
        listener = onFix
        manager.startUpdatingLocation()
    }

    fun stop() {
        manager.stopUpdatingLocation()
        listener = null
    }

    private fun fixOf(loc: CLLocation): GpsFix? {
        val now = IosLiveRuntime.elapsedNs() / 1e9
        val age = -loc.timestamp.timeIntervalSinceNow
        return loc.coordinate.useContents { GpsFixMapper.fromLocation(now, age, latitude, longitude, loc.speed, loc.horizontalAccuracy) }
    }
}

/** The iOS [LiveGps]: starts and stops the location updates of [IosLocation] (the permission is checked by the caller, see [LiveViewModel.startGps]). */
class IosGps(private val onFix: (GpsFix) -> Unit) : LiveGps {
    override fun start() { IosLocation.start(onFix) }
    override fun stop() { IosLocation.stop() }
}

/**
 * CI only (`-livegps debug`): a boat at a steady 4 m/s (a split of 2:05) heading north, one fix per second, because the simulator has no moving location we can rely on.
 * It runs on the main thread like the real updates and uses the same clock.
 */
class SimulatedGps(private val onFix: (GpsFix) -> Unit) : LiveGps {
    private var timer: platform.Foundation.NSTimer? = null
    private var lat = 52.0

    private fun emit() {
        val speed = 4.0
        lat += speed / 111_320.0
        onFix(GpsFix(IosLiveRuntime.elapsedNs() / 1e9, speed, 5.0, lat, 4.9))
    }

    override fun start() {
        if (timer != null) return
        emit()
        timer = platform.Foundation.NSTimer.scheduledTimerWithTimeInterval(1.0, repeats = true) { _ -> emit() }
    }

    override fun stop() { timer?.invalidate(); timer = null }
}

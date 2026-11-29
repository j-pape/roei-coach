package nl.roeicoach.live

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import android.os.SystemClock
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority

/**
 * GPS-snelheid, alleen op de voorgrond (ACCESS_FINE_LOCATION, geen achtergrondlocatie): Fused Location Provider, en zonder Google Play-services
 * (of als die ontbreken) de GPS-provider van het toestel. Elke fix gaat naar [onFix] (op de hoofddraad).
 */
class GpsTracker(private val context: Context, private val onFix: (GpsFix, Location) -> Unit) {
    private var fusedCallback: LocationCallback? = null
    private var listener: LocationListener? = null
    var source = "-"; private set

    private fun fix(l: Location) = GpsFix(
        l.elapsedRealtimeNanos / 1e9, if (l.hasSpeed()) l.speed.toDouble() else null, if (l.hasAccuracy()) l.accuracy.toDouble() else null, l.latitude, l.longitude,
    )

    @SuppressLint("MissingPermission")
    fun start() {
        stop()
        val gms = GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context) == ConnectionResult.SUCCESS
        if (gms) {
            source = "Fused"
            val req = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, LiveParams.GPS_INTERVAL_MS).setMinUpdateIntervalMillis(500).build()
            val cb = object : LocationCallback() {
                override fun onLocationResult(r: LocationResult) { for (l in r.locations) onFix(fix(l), l) }
            }
            fusedCallback = cb
            LocationServices.getFusedLocationProviderClient(context).requestLocationUpdates(req, cb, Looper.getMainLooper())
        } else {
            source = "GPS"
            val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
            val l = LocationListener { loc -> onFix(fix(loc), loc) }
            listener = l
            runCatching { lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, LiveParams.GPS_INTERVAL_MS, 0f, l, Looper.getMainLooper()) }
        }
    }

    fun stop() {
        fusedCallback?.let { LocationServices.getFusedLocationProviderClient(context).removeLocationUpdates(it) }
        fusedCallback = null
        listener?.let { (context.getSystemService(Context.LOCATION_SERVICE) as LocationManager).removeUpdates(it) }
        listener = null
    }

    companion object { fun nowSec() = SystemClock.elapsedRealtimeNanos() / 1e9 }
}

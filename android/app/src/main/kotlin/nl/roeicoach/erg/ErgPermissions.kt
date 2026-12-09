package nl.roeicoach.erg

import nl.roeicoach.ui.str
import android.Manifest
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import androidx.core.content.ContextCompat
import nl.roeicoach.shared.resources.Res
import nl.roeicoach.shared.resources.erg_err_bt_off
import nl.roeicoach.shared.resources.erg_err_location_off
import nl.roeicoach.shared.resources.erg_err_no_ble
import nl.roeicoach.shared.resources.erg_err_perm_29
import nl.roeicoach.shared.resources.erg_err_perm_31

/** Waarom Bluetooth nu niet kan. */
enum class ErgBlock { NO_BLE, BLUETOOTH_OFF, NO_PERMISSION, LOCATION_OFF }

object ErgPermissions {
    /**
     * Runtime-toestemmingen: Android 12+ BLUETOOTH_SCAN (neverForLocation) en BLUETOOTH_CONNECT; Android 10 en 11 de locatie (alleen om te zoeken; de app vraagt hem ook voor gps).
     * Verbinden met een bekend adres heeft op Android 10 en 11 geen extra toestemming nodig (BLUETOOTH en BLUETOOTH_ADMIN zijn normale rechten).
     */
    fun required(sdk: Int = Build.VERSION.SDK_INT): Array<String> =
        if (sdk >= 31) arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT) else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)

    fun missing(ctx: Context): List<String> = required().filter { ContextCompat.checkSelfPermission(ctx, it) != PackageManager.PERMISSION_GRANTED }

    fun check(ctx: Context): ErgBlock? {
        if (!ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE)) return ErgBlock.NO_BLE
        val adapter = (ctx.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
        if (missing(ctx).isNotEmpty()) return ErgBlock.NO_PERMISSION
        if (adapter == null || !adapter.isEnabled) return ErgBlock.BLUETOOTH_OFF
        if (Build.VERSION.SDK_INT < 31) {
            val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            if (lm != null && !lm.isLocationEnabled) return ErgBlock.LOCATION_OFF
        }
        return null
    }

    /** Nederlandse melding bij een blokkade (teksten in strings.xml). */
    fun message(ctx: Context, b: ErgBlock): String = str(
        when (b) {
            ErgBlock.NO_BLE -> Res.string.erg_err_no_ble
            ErgBlock.BLUETOOTH_OFF -> Res.string.erg_err_bt_off
            ErgBlock.NO_PERMISSION -> if (Build.VERSION.SDK_INT >= 31) Res.string.erg_err_perm_31 else Res.string.erg_err_perm_29
            ErgBlock.LOCATION_OFF -> Res.string.erg_err_location_off
        },
    )

    fun toState(ctx: Context, b: ErgBlock): ErgConnState = when (b) {
        ErgBlock.BLUETOOTH_OFF -> ErgConnState.BluetoothOff
        ErgBlock.NO_PERMISSION -> ErgConnState.NoPermission
        else -> ErgConnState.Failed(message(ctx, b))
    }
}

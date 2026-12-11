package nl.roeicoach.live

import android.content.Context
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock

/**
 * Battery (%, charge in µAh, current) and thermal status (PowerManager) every [intervalMs] ms, since the start of the live mode.
 * Consumption = difference in `BATTERY_PROPERTY_CHARGE_COUNTER` (µAh) from the first measurement; on the emulator the battery gives no reliable values.
 */
class DeviceMonitor(private val context: Context, private val intervalMs: Long = 10_000) {
    private val bm = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
    private val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
    private val t0 = SystemClock.elapsedRealtime()
    private var thread: Thread? = null
    @Volatile private var running = false
    val samples = ArrayList<DeviceSample>()

    fun sample(): DeviceSample {
        val cc = bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)
        val cur = bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        val headroom = if (Build.VERSION.SDK_INT >= 30) pm.getThermalHeadroom(10).takeIf { !it.isNaN() } else null
        return DeviceSample(
            (SystemClock.elapsedRealtime() - t0) / 1000.0, bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY),
            if (cc == Long.MIN_VALUE) 0 else cc, if (cur == Long.MIN_VALUE || cur == 0L) null else cur / 1000.0, pm.currentThermalStatus, headroom,
        ).also { synchronized(samples) { samples.add(it) } }
    }

    fun start() {
        if (running) return
        running = true
        sample()
        thread = Thread({ while (running) { try { Thread.sleep(intervalMs) } catch (_: InterruptedException) { break }; sample() } }, "live-device").apply { isDaemon = true; start() }
    }

    fun stop() { running = false; thread?.interrupt() }

    /** Consumption since the first measurement in mAh (positive = discharging); null without a charge counter. */
    fun consumedMah(): Double? = synchronized(samples) {
        val a = samples.firstOrNull()?.chargeUah ?: return null
        val b = samples.lastOrNull()?.chargeUah ?: return null
        if (a == 0L || b == 0L) null else (a - b) / 1000.0
    }

    fun last(): DeviceSample? = synchronized(samples) { samples.lastOrNull() }

    companion object {
        fun thermalName(s: Int) = when (s) {
            PowerManager.THERMAL_STATUS_NONE -> "geen"; PowerManager.THERMAL_STATUS_LIGHT -> "licht"; PowerManager.THERMAL_STATUS_MODERATE -> "matig"
            PowerManager.THERMAL_STATUS_SEVERE -> "ernstig"; PowerManager.THERMAL_STATUS_CRITICAL -> "kritiek"; PowerManager.THERMAL_STATUS_EMERGENCY -> "nood"
            PowerManager.THERMAL_STATUS_SHUTDOWN -> "uit"; else -> "?"
        }
    }
}

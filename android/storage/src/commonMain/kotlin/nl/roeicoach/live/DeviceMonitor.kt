package nl.roeicoach.live

/** Reads battery and temperature of the device (Android: `BatteryManager` and `PowerManager`; iOS: `UIDevice` and `ProcessInfo.thermalState`). `tSec` = seconds since the start of the monitor. */
fun interface DeviceProbe {
    fun read(tSec: Double): DeviceSample
}

/**
 * Battery (%, charge in µAh, current) and thermal status every [intervalMs] ms, since the start of the live mode.
 * Consumption = difference in the charge counter (µAh) from the first measurement; without a counter (iOS, the emulator) it is unknown.
 * The thermal status uses the Android scale (0 none, 1 light, 2 moderate, 3 severe, 4 critical, 5 emergency, 6 shutdown); iOS maps its four levels onto it.
 */
class DeviceMonitor(private val rt: LiveRuntime, private val probe: DeviceProbe, private val intervalMs: Long = 10_000) {
    private val t0 = rt.elapsedMs()
    private val lock = rt.newLock()
    private var thread: LiveThread? = null
    private var running = false
    private val samples = ArrayList<DeviceSample>()

    fun sample(): DeviceSample = probe.read((rt.elapsedMs() - t0) / 1000.0).also { s -> lock.withLock { samples.add(s) } }

    fun start() {
        if (running) return
        running = true
        sample()
        thread = rt.startThread("live-device", LiveThreadKind.Worker) { while (running) { if (!rt.sleep(intervalMs)) break; sample() } }
    }

    fun stop() { running = false; thread?.interrupt() }

    /** All measurements so far (for the sidecar). */
    fun samplesSnapshot(): List<DeviceSample> = lock.withLock { samples.toList() }

    /** Consumption since the first measurement in mAh (positive = discharging); null without a charge counter. */
    fun consumedMah(): Double? {
        val (a, b) = lock.withLock { (samples.firstOrNull()?.chargeUah to samples.lastOrNull()?.chargeUah) }
        if (a == null || b == null) return null
        return if (a == 0L || b == 0L) null else (a - b) / 1000.0
    }

    fun last(): DeviceSample? = lock.withLock { samples.lastOrNull() }

    companion object {
        fun thermalName(s: Int) = when (s) {
            0 -> "geen"; 1 -> "licht"; 2 -> "matig"; 3 -> "ernstig"; 4 -> "kritiek"; 5 -> "nood"; 6 -> "uit"; else -> "?"
        }
    }
}

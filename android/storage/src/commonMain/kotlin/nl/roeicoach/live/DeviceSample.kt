package nl.roeicoach.live

/** One measurement of battery and temperature (for endurance tests of 30-60 min). */
class DeviceSample(
    val tSec: Double, val batteryPct: Int, val chargeUah: Long, val currentMa: Double?, val thermalStatus: Int, val thermalHeadroom: Float?,
)

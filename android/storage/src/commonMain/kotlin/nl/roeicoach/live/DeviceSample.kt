package nl.roeicoach.live

/** Eén meting van batterij en temperatuur (voor duurtests van 30-60 min). */
class DeviceSample(
    val tSec: Double, val batteryPct: Int, val chargeUah: Long, val currentMa: Double?, val thermalStatus: Int, val thermalHeadroom: Float?,
)

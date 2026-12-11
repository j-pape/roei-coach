// Ratio drive : recover for the live display (Kotlin only, no lab twin).
// Definition: drive = finish minus catch, recover = next catch minus finish (see `Stroke`); the displayed value is recover/drive over the sum of the last
// `WINDOW` consecutive strokes ("1 : 2,1"). The same definition of catch and finish as the gallery: Live and the later analysis are therefore comparable.
package nl.roeicoach.core

import kotlin.math.abs

object LiveRatio {
    /** Number of consecutive strokes that are summed over. */
    const val WINDOW = 4

    /** Maximum difference (s) between the next catch of a stroke and the catch of the next one to call them consecutive. */
    private const val ADJACENT_SEC = 0.05

    /** Recovery per drive (sum recover / sum drive) over the last [WINDOW] consecutive strokes; null for too few strokes or invalid times. */
    fun recoveryPerDrive(strokes: List<Stroke>): Double? {
        val last = chainTail(strokes) ?: return null
        return recoveryPerDrive(last.map { it.driveDurationSec }, last.map { it.recoveryDurationSec })
    }

    /** Likewise from separate times (e.g. the PM5: drive and recovery time per stroke); uses the last [WINDOW] values, null if there are fewer or the times are inconsistent. */
    fun recoveryPerDrive(driveSec: List<Double>, recoverySec: List<Double>): Double? {
        if (driveSec.size < WINDOW || recoverySec.size < WINDOW) return null
        val d = driveSec.takeLast(WINDOW)
        val r = recoverySec.takeLast(WINDOW)
        if (d.any { !(it > 0.0) || !it.isFinite() } || r.any { !(it > 0.0) || !it.isFinite() }) return null
        return r.sum() / d.sum()
    }

    /** The last [WINDOW] strokes if they are contiguous (the next catch of one is the catch of the next), otherwise null. */
    private fun chainTail(strokes: List<Stroke>): List<Stroke>? {
        if (strokes.size < WINDOW) return null
        val t = strokes.takeLast(WINDOW)
        for (i in 1 until t.size) if (abs(t[i - 1].nextCatchTimeSec - t[i].catchTimeSec) > ADJACENT_SEC) return null
        return t
    }

    /** "1 : 2,1" (comma as decimal separator, one decimal); without a value (or a nonsensical one) "—". */
    fun format(recoveryPerDrive: Double?): String {
        val r = recoveryPerDrive
        if (r == null || !r.isFinite() || r <= 0.0 || r > 99.0) return "—"
        return "1 : " + formatFixed(r, 1).replace('.', ',')
    }
}

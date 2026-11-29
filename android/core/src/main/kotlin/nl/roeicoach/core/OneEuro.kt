// Correspondeert met lab/src/analysis/oneEuro.ts
package nl.roeicoach.core

import kotlin.math.PI
import kotlin.math.abs

private fun alpha(cutoffHz: Double, dt: Double): Double {
    val tau = 1.0 / (2.0 * PI * cutoffHz)
    return 1.0 / (1.0 + tau / dt)
}

/** One Euro filter (Casiez et al., 2012) voor één scalair signaal met onregelmatige tijdstappen. */
class OneEuroFilter(private val params: OneEuroParams) {
    private var xPrev: Double? = null
    private var dxPrev = 0.0
    private var tPrev = 0.0

    fun reset() {
        xPrev = null
        dxPrev = 0.0
    }

    /** Filtert waarde x op tijdstip t (seconden). Tijd moet oplopen. */
    fun filter(x: Double, t: Double): Double {
        val prev = xPrev
        if (prev == null) {
            xPrev = x
            dxPrev = 0.0
            tPrev = t
            return x
        }
        val dt = t - tPrev
        if (!(dt > 0)) return prev
        val dx = (x - prev) / dt
        val aD = alpha(params.dCutoffHz, dt)
        val dxHat = aD * dx + (1 - aD) * dxPrev
        val cutoff = params.minCutoffHz + params.beta * abs(dxHat)
        val a = alpha(cutoff, dt)
        val xHat = a * x + (1 - a) * prev
        xPrev = xHat
        dxPrev = dxHat
        tPrev = t
        return xHat
    }
}

/** Na zo'n lange onderbreking (s) zonder persoon begint het filter opnieuw. */
const val RESET_GAP_SEC = 0.5

/**
 * Past de One Euro filter toe op x, y en z van alle landmarks van persoon-slot k. Zichtbaarheid wordt niet gefilterd.
 * Per persoon-slot een eigen filterbank. Frames moeten op tijd gesorteerd zijn.
 */
fun smoothFrames(raw: List<RawFrame>, params: OneEuroParams): List<Frame> =
    if (params.twoPass) smoothFramesZeroPhase(raw, params) else smoothFramesForward(raw, params)

/** Zero-phase: vooruit en (op de omgekeerde reeks met negatieve tijd) achteruit filteren en middelen. Zie lab/src/analysis/oneEuro.ts. */
fun smoothFramesZeroPhase(raw: List<RawFrame>, params: OneEuroParams): List<Frame> {
    val fwd = smoothFramesForward(raw, params)
    val rev = raw.reversed().map { RawFrame(it.index, -it.timeSec, it.persons, it.rois, it.boat, it.tap) }
    val bwd = smoothFramesForward(rev, params).reversed()
    return fwd.mapIndexed { i, f ->
        Frame(
            f.index, f.timeSec,
            f.persons.mapIndexed { k, p ->
                val b = bwd[i].persons[k].smoothed
                PersonFrame(p.raw, p.smoothed.mapIndexed { l, lm -> Landmark((lm.x + b[l].x) / 2, (lm.y + b[l].y) / 2, (lm.z + b[l].z) / 2, lm.v) })
            },
            f.rois, f.boat, f.tap,
        )
    }
}

private fun smoothFramesForward(raw: List<RawFrame>, params: OneEuroParams): List<Frame> {
    val banks = ArrayList<List<List<OneEuroFilter>>?>() // [slot][landmark][coord]
    val lastSeen = ArrayList<Double?>()
    val out = ArrayList<Frame>(raw.size)
    for (f in raw) {
        val persons = f.persons.mapIndexed { k, rawPose ->
            while (banks.size <= k) { banks.add(null); lastSeen.add(null) }
            if (banks[k] == null) {
                banks[k] = List(LANDMARK_COUNT) { List(3) { OneEuroFilter(params) } }
            }
            val ls = lastSeen[k]
            if (ls != null && f.timeSec - ls > RESET_GAP_SEC) {
                for (lm in banks[k]!!) for (flt in lm) flt.reset()
            }
            lastSeen[k] = f.timeSec
            val bk = banks[k]!!
            val smoothed = rawPose.mapIndexed { i, lm ->
                val bank = bk[i]
                Landmark(bank[0].filter(lm.x, f.timeSec), bank[1].filter(lm.y, f.timeSec), bank[2].filter(lm.z, f.timeSec), lm.v)
            }
            PersonFrame(rawPose, smoothed)
        }
        out.add(Frame(f.index, f.timeSec, persons, f.rois, f.boat, f.tap))
    }
    return out
}

// Correspondeert met lab/src/drone/oars.ts: rigmodel, lijnscore per hoek, Viterbi-volging en z-score.
// Float32-gedrag van het lab (Float32Array) is nagebootst met FloatArray, zodat de uitkomsten gelijk zijn.
package nl.roeicoach.core.drone

import nl.roeicoach.core.roundHalfUp
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Rigmodel in pixels (bootkader, oorsprong = rompmidden) bij referentieschaal. */
data class RigModel(
    val sigma: Double,
    val seats: Int,
    val rig: Rig,
    /** v (naar de boeg) van de boegplaats, pixels. */
    val v0: Double,
    /** Afstand tussen plaatsen, pixels. */
    val pitch: Double,
    /** Dolafstand tot de middenlijn per kant (pixels). */
    val puStarboard: Double,
    val puPort: Double,
    /** Bij sweep: kant van de boegplaats (daarna wisselend). */
    val bowSide: OarSide,
) {
    fun pu(side: OarSide): Double = if (side == OarSide.STARBOARD) puStarboard else puPort
}

data class OarSpec(val seat: Int, val side: OarSide, val pivot: Vec2)

data class LineScore(val score: Double, val shaft: Double, val blade: Double)

object DroneOars {
    const val ANGLE_MIN = -80
    const val ANGLE_MAX = 75
    const val N_BINS = ANGLE_MAX - ANGLE_MIN + 1
    /** Zijdelingse verschuivingen (eenheden van 0,05 sigma) waarmee de lijn vrij mag liggen. */
    val TRACK_OFFSETS = intArrayOf(0)

    /** Dolposities in bootkader bij schaalfactor `s`. Volgorde: per plaats (boeg eerst); bij scull eerst bakboord, dan stuurboord. */
    fun rigOars(m: RigModel, s: Double = 1.0): List<OarSpec> {
        val out = ArrayList<OarSpec>()
        for (k in 0 until m.seats) {
            val v = (m.v0 - k * m.pitch) * s
            if (m.rig == Rig.SCULL) {
                out.add(OarSpec(k, OarSide.PORT, Vec2(-m.puPort * s, v)))
                out.add(OarSpec(k, OarSide.STARBOARD, Vec2(m.puStarboard * s, v)))
            } else {
                val side = if (k % 2 == 0) m.bowSide else (if (m.bowSide == OarSide.PORT) OarSide.STARBOARD else OarSide.PORT)
                out.add(OarSpec(k, side, Vec2(side.sign * m.pu(side) * s, v)))
            }
        }
        return out
    }

    private fun bil(d: ByteArray, w: Int, h: Int, x: Double, y: Double): Double {
        if (x < 0 || y < 0 || x >= w - 1 || y >= h - 1) return Double.NaN
        val xi = x.toInt()
        val yi = y.toInt()
        val fx = x - xi
        val fy = y - yi
        val i = yi * w + xi
        val a = d[i].toInt() and 0xFF
        val b = d[i + 1].toInt() and 0xFF
        val c = d[i + w].toInt() and 0xFF
        val e = d[i + w + 1].toInt() and 0xFF
        return (a * (1 - fx) + b * fx) * (1 - fy) + (c * (1 - fx) + e * fx) * fy
    }

    /** Gemiddeld |lijncontrast| over de schacht [r0,r1) en het blad [r1,r2] langs een lijn vanaf p0 in richting dir. */
    fun lineScore(f: GrayFrame, p0: Vec2, dir: Vec2, r0: Double, r1: Double, r2: Double, off: Double): LineScore {
        val nx = -dir.y
        val ny = dir.x
        var sa = 0.0; var na = 0; var sb = 0.0; var nb = 0
        var r = r0
        while (r <= r2) {
            val x = p0.x + dir.x * r
            val y = p0.y + dir.y * r
            val c = bil(f.data, f.w, f.h, x, y)
            val a = bil(f.data, f.w, f.h, x + nx * off, y + ny * off)
            val b = bil(f.data, f.w, f.h, x - nx * off, y - ny * off)
            if (!(c.isNaN() || a.isNaN() || b.isNaN())) {
                val v = c - 0.5 * (a + b)
                if (r < r1) { sa += v; na++ } else { sb += v; nb++ }
            }
            r += 1.0
        }
        val shaft = if (na > 0) sa / na else 0.0
        val blade = if (nb > 0) sb / nb else 0.0
        return LineScore(abs(shaft) + abs(blade), shaft, blade)
    }

    /** Scores van alle hoeken voor één dol in één beeld (schrijft in `bins`, optioneel `bladeOut`). */
    fun scoreOarFrame(
        f: GrayFrame, pose: BoatPose, spec: OarSpec, sigma: Double, bins: FloatArray, bladeOut: FloatArray? = null, offsets: IntArray = intArrayOf(0),
    ) {
        val piv = DroneGeometry.fromBoat(spec.pivot, pose)
        val off = if (sigma < 14) 2.0 else 3.0
        val r0 = 0.7 * sigma
        val r1 = 1.55 * sigma
        val r2 = 2.05 * sigma
        for (b in 0 until N_BINS) {
            val deg = (ANGLE_MIN + b).toDouble()
            val dir = DroneGeometry.oarDirectionImage(deg, spec.side, pose.axisRad)
            var best: LineScore? = null
            for (k in offsets) {
                val sh = k * 0.05 * sigma
                val p0 = Vec2(piv.x - dir.y * sh, piv.y + dir.x * sh)
                val s = lineScore(f, p0, dir, r0, r1, r2, off)
                if (best == null || s.score > best.score) best = s
            }
            bins[b] = best!!.score.toFloat()
            if (bladeOut != null) bladeOut[b] = best.blade.toFloat()
        }
    }

    /** Viterbi over hoekbins: unary = z-score (hoger = beter); max. `maxStepBins[t]` bins per frame; kwadratische straf. */
    fun viterbi(unary: List<FloatArray>, maxStepBins: DoubleArray, lambda: Double): Pair<IntArray, DoubleArray> {
        val tn = unary.size
        if (tn == 0) return Pair(IntArray(0), DoubleArray(0))
        val nb = N_BINS
        val back = ArrayList<ShortArray>()
        var prev = FloatArray(nb) { unary[0][it] }
        for (t in 1 until tn) {
            val cur = FloatArray(nb)
            val bk = ShortArray(nb)
            val ms = max(1, roundHalfUp(maxStepBins[t]).toInt())
            for (b in 0 until nb) {
                var best = Double.NEGATIVE_INFINITY
                var bi = b
                val lo = max(0, b - ms)
                val hi = min(nb - 1, b + ms)
                for (q in lo..hi) {
                    val d = (b - q).toDouble() / ms
                    val v = prev[q] - lambda * d * d
                    if (v > best) { best = v; bi = q }
                }
                cur[b] = (best + unary[t][b]).toFloat()
                bk[b] = bi.toShort()
            }
            back.add(bk)
            prev = cur
        }
        var b = 0
        for (q in 1 until nb) if (prev[q] > prev[b]) b = q
        val path = IntArray(tn)
        path[tn - 1] = b
        for (t in tn - 1 downTo 1) { b = back[t - 1][b].toInt(); path[t - 1] = b }
        val z = DoubleArray(tn) { unary[it][path[it]].toDouble() }
        return Pair(path, z)
    }

    /** Score-bins -> z-score per beeld (mediaan/MAD over de hoeken). */
    fun zscore(bins: FloatArray): FloatArray {
        val a = DoubleArray(bins.size) { bins[it].toDouble() }.sortedArray()
        val med = a[a.size shr 1]
        val dev = DoubleArray(a.size) { abs(a[it] - med) }.sortedArray()
        val mad = max(0.5, dev[dev.size shr 1] * 1.4826)
        return FloatArray(bins.size) { ((bins[it] - med) / mad).toFloat() }
    }

    /** Mediaan over de tijd per hoekbin (vaste structuren in het bootkader vallen zo weg). */
    fun medianPerBin(frames: List<FloatArray>): FloatArray {
        val out = FloatArray(N_BINS)
        val col = FloatArray(frames.size)
        for (b in 0 until N_BINS) {
            for (t in frames.indices) col[t] = frames[t][b]
            col.sort()
            out[b] = col[col.size shr 1]
        }
        return out
    }
}

// Correspondeert met lab/src/drone/hull.ts: rompdetectie in bovenaanzicht (lokaal contrast, drempel, componenten, PCA, smalle delen).
// De volgorde van de componentdoorloop en van de sommaties is gelijk aan het lab, zodat de uitkomst op dezelfde frames bit-voor-bit overeenkomt (binnen Double).
package nl.roeicoach.core.drone

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

data class HullOptions(
    val winFracX: Double = 0.18,
    val winFracY: Double = 0.3,
    /** Drempel = gemiddelde + k * sd van het contrast in het venster. */
    val k: Double = 2.5,
    val minArea: Int = 25,
    val minElong: Double = 3.0,
    val blurR: Int = 10,
    val minContrast: Double = 14.0,
) {
    companion object { val DEFAULT = HullOptions() }
}

object DroneHull {
    private class Pca(val mx: Double, val my: Double, val ang: Double, val elong: Double, val l2: Double)

    /** JS Math.round: half omhoog. */
    private fun jsRound(x: Double): Double = floor(x + 0.5)

    private fun pca(pts: IntArray, n: Int, w: Int): Pca {
        var mx = 0.0
        var my = 0.0
        for (q in 0 until n) { val i = pts[q]; mx += (i % w); my += (i / w) }
        mx /= n; my /= n
        var sxx = 0.0
        var syy = 0.0
        var sxy = 0.0
        for (q in 0 until n) { val i = pts[q]; val dx = (i % w) - mx; val dy = (i / w) - my; sxx += dx * dx; syy += dy * dy; sxy += dx * dy }
        sxx /= n; syy /= n; sxy /= n
        val tr = sxx + syy
        val det = sxx * syy - sxy * sxy
        val disc = sqrt(max(0.0, tr * tr / 4 - det))
        val l1 = tr / 2 + disc
        val l2 = max(1e-6, tr / 2 - disc)
        return Pca(mx, my, 0.5 * atan2(2 * sxy, sxx - syy), sqrt(l1 / l2), l2)
    }

    /** Detecteer de romp; `prev` = vorige middelpunt (anders beeldmidden). Null als niets lang en helder genoeg is. */
    fun detect(f: GrayFrame, prev: Vec2?, o: HullOptions = HullOptions.DEFAULT): BoatPose? {
        val pcx = prev?.x ?: (f.w / 2.0)
        val pcy = prev?.y ?: (f.h / 2.0)
        val x0 = max(0, jsRound(pcx - o.winFracX * f.w).toInt())
        val x1 = min(f.w, jsRound(pcx + o.winFracX * f.w).toInt())
        val y0 = max(0, jsRound(pcy - o.winFracY * f.h).toInt())
        val y1 = min(f.h, jsRound(pcy + o.winFracY * f.h).toInt())
        val w = x1 - x0
        val h = y1 - y0
        if (w < 20 || h < 20) return null
        val r = o.blurR
        val iw = w + 1
        val integ = DoubleArray(iw * (h + 1))
        for (y in 0 until h) {
            var row = 0.0
            for (x in 0 until w) { row += f.at((y + y0) * f.w + x + x0); integ[(y + 1) * iw + x + 1] = integ[y * iw + x + 1] + row }
        }
        val g = FloatArray(w * h)
        var s = 0.0
        var s2 = 0.0
        for (y in 0 until h) for (x in 0 until w) {
            val xa = max(0, x - r); val xb = min(w, x + r + 1); val ya = max(0, y - r); val yb = min(h, y + r + 1)
            val m = (integ[yb * iw + xb] - integ[ya * iw + xb] - integ[yb * iw + xa] + integ[ya * iw + xa]) / ((xb - xa) * (yb - ya))
            val v = f.at((y + y0) * f.w + x + x0) - m
            g[y * w + x] = v.toFloat(); s += v; s2 += v * v
        }
        val n = w * h
        val mean = s / n
        val sd = sqrt(max(1.0, s2 / n - mean * mean))
        val thr = max(o.minContrast, mean + o.k * sd)
        val mask = BooleanArray(n) { g[it] > thr }
        val lab = IntArray(n) { -1 }
        var stack = IntArray(256)
        var sp = 0
        var best: IntArray? = null
        var bestN = 0
        var bestScore = 0.0
        for (i0 in 0 until n) {
            if (!mask[i0] || lab[i0] != -1) continue
            var pts = IntArray(64)
            var np = 0
            sp = 0
            stack[sp++] = i0; lab[i0] = i0
            while (sp > 0) {
                val i = stack[--sp]
                if (np == pts.size) pts = pts.copyOf(np * 2)
                pts[np++] = i
                val x = i % w
                val y = i / w
                for (dy in -1..1) for (dx in -1..1) {
                    val xx = x + dx; val yy = y + dy
                    if (xx < 0 || yy < 0 || xx >= w || yy >= h) continue
                    val j = yy * w + xx
                    if (mask[j] && lab[j] == -1) {
                        lab[j] = i0
                        if (sp == stack.size) stack = stack.copyOf(sp * 2)
                        stack[sp++] = j
                    }
                }
            }
            if (np < o.minArea) continue
            val st = pca(pts, np, w)
            if (st.elong < o.minElong) continue
            val dist = hypot(st.mx + x0 - pcx, st.my + y0 - pcy)
            val score = min(np, 4000) * min(st.elong, 10.0) / (1 + (dist / (0.25 * f.h)).pow(2))
            if (best == null || score > bestScore) { best = pts; bestN = np; bestScore = score }
        }
        if (best == null) return null
        var pts: IntArray = best
        var np = bestN
        var st = pca(pts, np, w)
        for (pass in 0 until 5) {
            val c = cos(st.ang)
            val sn = sin(st.ang)
            if (pass == 0) {
                val perp = DoubleArray(np) { q -> val i = pts[q]; abs(-sn * ((i % w) - st.mx) + c * ((i / w) - st.my)) }
                val sorted = perp.sortedArray()
                val lim = max(2.5, 2.5 * sorted[sorted.size shr 1] + 1)
                val keep = IntArray(np)
                var kn = 0
                for (q in 0 until np) if (perp[q] <= lim) keep[kn++] = pts[q]
                if (kn < o.minArea / 2.0) break
                pts = keep; np = kn
            } else if (pass == 2 || pass == 4) {
                val cnt = HashMap<Int, Int>()
                fun kOf(i: Int): Int = jsRound(c * ((i % w) - st.mx) + sn * ((i / w) - st.my)).toInt()
                for (q in 0 until np) { val k = kOf(pts[q]); cnt[k] = (cnt[k] ?: 0) + 1 }
                val vals = cnt.values.sorted()
                val lim = 1.6 * vals[vals.size shr 1] + 1
                val keep = IntArray(np)
                var kn = 0
                for (q in 0 until np) if (cnt[kOf(pts[q])]!! <= lim) keep[kn++] = pts[q]
                if (kn >= o.minArea / 2.0) { pts = keep; np = kn }
            } else {
                val al = DoubleArray(np) { q -> val i = pts[q]; c * ((i % w) - st.mx) + sn * ((i / w) - st.my) }.sortedArray()
                val len = al[al.size - 1] - al[0]
                val half = max(len, 50.0) * 0.9
                val cw = max(3.5, min(8.0, 2 * sqrt(st.l2) + 2))
                val grown = IntArray(n)
                var gn = 0
                for (i in 0 until n) {
                    if (!mask[i]) continue
                    val dx = (i % w) - st.mx
                    val dy = (i / w) - st.my
                    if (abs(-sn * dx + c * dy) <= cw && abs(c * dx + sn * dy) <= half) grown[gn++] = i
                }
                if (gn >= np) { pts = grown; np = gn }
            }
            st = pca(pts, np, w)
        }
        val c = cos(st.ang)
        val sn = sin(st.ang)
        val along = DoubleArray(np) { q -> val i = pts[q]; c * ((i % w) - st.mx) + sn * ((i / w) - st.my) }.sortedArray()
        val lo = along[floor(along.size * 0.02).toInt()]
        val hi = along[floor(along.size * 0.98).toInt()]
        val mid = (lo + hi) / 2
        var sumSq = 0.0
        for (q in 0 until np) { val i = pts[q]; val pp = -sn * ((i % w) - st.mx) + c * ((i / w) - st.my); sumSq += pp * pp }
        val widthPx = 2 * sqrt(sumSq / np)
        val lengthPx = hi - lo
        val cs = DoubleArray(np) { q -> g[pts[q]].toDouble() }.sortedArray()
        val ptsContrast = cs[cs.size shr 1]
        return BoatPose(
            cx = st.mx + x0 + c * mid, cy = st.my + y0 + sn * mid, axisRad = st.ang, lengthPx = lengthPx, widthPx = widthPx,
            quality = min(1.0, st.elong / 12) * min(1.0, np / 400.0), contrast = ptsContrast,
        )
    }
}

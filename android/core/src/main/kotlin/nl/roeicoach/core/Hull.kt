// Correspondeert met lab/src/analysis/hull.ts
// Romp-volgen (translatie-alleen): bootverplaatsing per frame uit het beeld. Neemt grijswaardenbuffers (de luma, Y-plane, van het frame).
// Pyramidale Lucas-Kanade op Shi-Tomasi-punten in een lichte strook rond de heup, lichaam uitgemaskerd, poort bij de voorspelling,
// mediaan-consensus, `ok`-vlag per frame. Zie docs/analyse-algoritmes.md hoofdstuk 14.
//
// Zelfde rekenvolgorde als de TypeScript-versie (waarden in Float32 waar het lab Float32Array gebruikt, sommen in Double), maar met
// herbruikbare buffers en zonder allocaties per frame: dit draait op de telefoon voor elk beeld.
package nl.roeicoach.core

import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Grijswaardenbeeld van een uitsnede (bytes 0..255); (ox, oy) = positie van pixel (0,0) in volledig-frame-pixels. */
class GrayImage(val data: ByteArray, val width: Int, val height: Int, val ox: Int, val oy: Int)

class HullLevel {
    var w = 0
    var h = 0
    var data = FloatArray(0)
    var gx = FloatArray(0)
    var gy = FloatArray(0)

    fun reset(w: Int, h: Int) {
        this.w = w
        this.h = h
        val n = w * h
        if (data.size < n) { data = FloatArray(n); gx = FloatArray(n); gy = FloatArray(n) }
    }

    /** Scharr-gradiënten (genormaliseerd naar intensiteit per pixel); de rand blijft 0. */
    fun computeGradients() {
        val w = w
        val h = h
        java.util.Arrays.fill(gx, 0, w * h, 0f)
        java.util.Arrays.fill(gy, 0, w * h, 0f)
        for (y in 1 until h - 1) {
            var i = y * w + 1
            for (x in 1 until w - 1) {
                gx[i] = ((3 * (data[i - w + 1] - data[i - w - 1]) + 10 * (data[i + 1] - data[i - 1]) + 3 * (data[i + w + 1] - data[i + w - 1])) / 32.0).toFloat()
                gy[i] = ((3 * (data[i + w - 1] - data[i - w - 1]) + 10 * (data[i + w] - data[i - w]) + 3 * (data[i + w + 1] - data[i - w + 1])) / 32.0).toFloat()
                i++
            }
        }
    }
}

/** Beeldpiramide met herbruikbare buffers: `build` hergebruikt de arrays zolang de uitsnede niet groeit. */
class Pyramid(private val maxLevels: Int = 4) {
    val levels: List<HullLevel> = List(maxLevels) { HullLevel() }
    var count = 0
        private set
    var ox = 0
        private set
    var oy = 0
        private set

    fun build(img: GrayImage) {
        ox = img.ox; oy = img.oy
        var w = img.width
        var h = img.height
        var l0 = levels[0]
        l0.reset(w, h)
        for (i in 0 until w * h) l0.data[i] = (img.data[i].toInt() and 0xFF).toFloat()
        var l = 0
        while (true) {
            val lv = levels[l]
            lv.computeGradients()
            l++
            if (w < 16 || h < 16 || l == maxLevels) break
            val nw = w shr 1
            val nh = h shr 1
            val nl = levels[l]
            nl.reset(nw, nh)
            val d = lv.data
            val nd = nl.data
            for (y in 0 until nh) {
                var a = 2 * y * w
                var o = y * nw
                for (x in 0 until nw) {
                    nd[o++] = (0.25 * (d[a] + d[a + 1] + d[a + w] + d[a + w + 1])).toFloat()
                    a += 2
                }
            }
            w = nw; h = nh
        }
        count = l
    }
}

class LkOptions(
    /** Halve venstergrootte in pixels (venster = 2*half+1). */
    val half: Int,
    val maxIter: Int,
    val eps: Double,
    /** Minimale kleinste eigenwaarde (per pixel) van de structuurmatrix. */
    val minEig: Double,
)

val DEFAULT_LK = LkOptions(half = 7, maxIter = 20, eps = 0.01, minEig = 1e-3)

/** Werkbuffers voor `trackPoints` (venster-templates), herbruikt tussen aanroepen. */
class LkWorkspace(half: Int) {
    private val nWin = (2 * half + 1) * (2 * half + 1)
    val tmpI = FloatArray(nWin)
    val tmpX = FloatArray(nWin)
    val tmpY = FloatArray(nWin)
}

/**
 * Pyramidale Lucas-Kanade (alleen translatie). Punten en uitvoer in volledig-frame-pixels; `prev` en `cur` mogen een verschillende
 * uitsnede (oorsprong) hebben. ok=false als het punt buiten het beeld komt of de structuurmatrix slecht conditioneerd is.
 */
fun trackPoints(
    prev: Pyramid, cur: Pyramid, n: Int, px: DoubleArray, py: DoubleArray, o: LkOptions,
    outX: DoubleArray, outY: DoubleArray, okOut: BooleanArray, ws: LkWorkspace,
    /** Optionele startschatting per punt (volledig-frame-pixels), anders het punt zelf. */
    initX: DoubleArray? = null, initY: DoubleArray? = null,
) {
    val half = o.half
    val side = 2 * half + 1
    val nWin = side * side
    val tmpI = ws.tmpI
    val tmpX = ws.tmpX
    val tmpY = ws.tmpY
    val nl = min(prev.count, cur.count)
    for (k in 0 until n) {
        val pxk = px[k]
        val pyk = py[k]
        var dx = if (initX != null) initX[k] - pxk else 0.0
        var dy = if (initY != null) initY[k] - pyk else 0.0
        var ok = true
        var l = nl - 1
        while (l >= 0 && ok) {
            val s = (1 shl l).toDouble()
            val pl = prev.levels[l]
            val cl = cur.levels[l]
            // niveau-coördinaten (pixelmiddens): u = (x - ox + 0.5)/s - 0.5
            val ux = (pxk - prev.ox + 0.5) / s - 0.5
            val uy = (pyk - prev.oy + 0.5) / s - 0.5
            var vx = dx / s
            var vy = dy / s
            // het hele venster moet in het beeld liggen (anders is een sample NaN en is het venster slecht)
            val bad = ux - half < 0 || uy - half < 0 || ux + half > pl.w - 1 || uy + half > pl.h - 1
            if (bad) {
                if (l == 0) ok = false else { dx = vx * s; dy = vy * s }
                l--
                continue
            }
            // structuurmatrix op het vorige beeld
            var gxx = 0.0
            var gxy = 0.0
            var gyy = 0.0
            run {
                val fux = floor(ux)
                val fuy = floor(uy)
                val fx = ux - fux
                val fy = uy - fuy
                val gx0 = fux.toInt() - half
                val gy0 = fuy.toInt() - half
                val w = pl.w
                val wm1 = w - 1
                val hm1 = pl.h - 1
                var idx = 0
                for (j in 0 until side) {
                    val y0 = gy0 + j
                    val y1 = if (y0 + 1 > hm1) hm1 else y0 + 1
                    val r0 = y0 * w
                    val r1 = y1 * w
                    for (i in 0 until side) {
                        val x0 = gx0 + i
                        val x1 = if (x0 + 1 > wm1) wm1 else x0 + 1
                        val a = r0 + x0
                        val b = r0 + x1
                        val c = r1 + x0
                        val d = r1 + x1
                        val ii = ((pl.data[a] * (1 - fx) + pl.data[b] * fx) * (1 - fy) + (pl.data[c] * (1 - fx) + pl.data[d] * fx) * fy)
                        val ix = ((pl.gx[a] * (1 - fx) + pl.gx[b] * fx) * (1 - fy) + (pl.gx[c] * (1 - fx) + pl.gx[d] * fx) * fy)
                        val iy = ((pl.gy[a] * (1 - fx) + pl.gy[b] * fx) * (1 - fy) + (pl.gy[c] * (1 - fx) + pl.gy[d] * fx) * fy)
                        tmpI[idx] = ii.toFloat(); tmpX[idx] = ix.toFloat(); tmpY[idx] = iy.toFloat()
                        gxx += ix * ix; gxy += ix * iy; gyy += iy * iy
                        idx++
                    }
                }
            }
            val det = gxx * gyy - gxy * gxy
            val minEig = (gxx + gyy - sqrt((gxx - gyy) * (gxx - gyy) + 4 * gxy * gxy)) / 2 / nWin
            if (!(det > 1e-9) || minEig < o.minEig) {
                if (l == 0) ok = false
                dx = vx * s; dy = vy * s
                l--
                continue
            }
            val cdata = cl.data
            val cw = cl.w
            val cwm1 = cw - 1
            val chm1 = cl.h - 1
            for (it in 0 until o.maxIter) {
                var bx = 0.0
                var by = 0.0
                // huidige beeld op positie (uitgangspunt in cur-coördinaten)
                val cux = (pxk - cur.ox + 0.5) / s - 0.5 + vx
                val cuy = (pyk - cur.oy + 0.5) / s - 0.5 + vy
                val fail = cux - half < 0 || cuy - half < 0 || cux + half > cwm1 || cuy + half > chm1
                if (fail) { if (l == 0) ok = false; break }
                val fux = floor(cux)
                val fuy = floor(cuy)
                val fx = cux - fux
                val fy = cuy - fuy
                val gx0 = fux.toInt() - half
                val gy0 = fuy.toInt() - half
                var idx = 0
                for (j in 0 until side) {
                    val y0 = gy0 + j
                    val y1 = if (y0 + 1 > chm1) chm1 else y0 + 1
                    val r0 = y0 * cw
                    val r1 = y1 * cw
                    for (i in 0 until side) {
                        val x0 = gx0 + i
                        val x1 = if (x0 + 1 > cwm1) cwm1 else x0 + 1
                        val jv = (cdata[r0 + x0] * (1 - fx) + cdata[r0 + x1] * fx) * (1 - fy) + (cdata[r1 + x0] * (1 - fx) + cdata[r1 + x1] * fx) * fy
                        val err = tmpI[idx] - jv
                        bx += err * tmpX[idx]
                        by += err * tmpY[idx]
                        idx++
                    }
                }
                val ex = (gyy * bx - gxy * by) / det
                val ey = (gxx * by - gxy * bx) / det
                vx += ex; vy += ey
                if (hypot(ex, ey) < o.eps) break
            }
            dx = vx * s; dy = vy * s
            l--
        }
        outX[k] = pxk + dx
        outY[k] = pyk + dy
        okOut[k] = ok
    }
}

/** Werkbuffers voor `detectCorners` (integraalbeelden, eigenwaarden), herbruikt tussen aanroepen. */
class CornerWorkspace {
    var sxx = DoubleArray(0)
    var sxy = DoubleArray(0)
    var syy = DoubleArray(0)
    var eig = FloatArray(0)
    var keys = LongArray(0)
    var grid = IntArray(0)
    var gridN = IntArray(0)
}

/**
 * Shi-Tomasi-hoeken (kleinste eigenwaarde van de structuurtensor over een blok) in de uitsnede; mask: 0 = niet toegestaan.
 * Hergebruikt de gradiënten van niveau 0 van de piramide van dezelfde uitsnede. Resultaat in `outX/outY` (volledig-frame-pixels), geeft het aantal.
 */
fun detectCorners(
    level0: HullLevel, ox: Int, oy: Int, mask: ByteArray, maxCorners: Int, outX: DoubleArray, outY: DoubleArray, ws: CornerWorkspace,
    quality: Double = 0.004, minDistance: Int = 6, block: Int = 7,
): Int {
    val w = level0.w
    val h = level0.h
    if (maxCorners <= 0 || w < block + 4 || h < block + 4) return 0
    val r = block shr 1
    // alleen het kader om de toegestane pixels is nodig (rijen en kolommen waar het masker niet 0 is), plus de blokmarge
    var mx0 = w; var mx1 = -1; var my0 = h; var my1 = -1
    for (y in r + 1 until h - r - 1) {
        val row = y * w
        for (x in r + 1 until w - r - 1) if (mask[row + x].toInt() != 0) {
            if (x < mx0) mx0 = x
            if (x > mx1) mx1 = x
            if (y < my0) my0 = y
            if (y > my1) my1 = y
        }
    }
    if (mx1 < 0) return 0
    val bx0 = max(0, mx0 - r - 1)
    val bx1 = min(w, mx1 + r + 2)
    val by0 = max(0, my0 - r - 1)
    val by1 = min(h, my1 + r + 2)
    val bw = bx1 - bx0
    val bh = by1 - by0
    val W1 = bw + 1
    val need = W1 * (bh + 1)
    if (ws.sxx.size < need) { ws.sxx = DoubleArray(need); ws.sxy = DoubleArray(need); ws.syy = DoubleArray(need) }
    val sxx = ws.sxx; val sxy = ws.sxy; val syy = ws.syy
    // integraalbeelden van Ix^2, IxIy, Iy^2 (rij 0 en kolom 0 zijn 0)
    java.util.Arrays.fill(sxx, 0, W1, 0.0); java.util.Arrays.fill(sxy, 0, W1, 0.0); java.util.Arrays.fill(syy, 0, W1, 0.0)
    for (y in 0 until bh) {
        var rxx = 0.0; var rxy = 0.0; var ryy = 0.0
        val base = (y + 1) * W1
        sxx[base] = 0.0; sxy[base] = 0.0; syy[base] = 0.0
        val src = (by0 + y) * w + bx0
        for (x in 0 until bw) {
            val gx = level0.gx[src + x].toDouble()
            val gy = level0.gy[src + x].toDouble()
            rxx += gx * gx; rxy += gx * gy; ryy += gy * gy
            val i = base + x + 1
            sxx[i] = sxx[i - W1] + rxx; sxy[i] = sxy[i - W1] + rxy; syy[i] = syy[i - W1] + ryy
        }
    }
    if (ws.eig.size < w * h) ws.eig = FloatArray(w * h)
    val eig = ws.eig
    var maxEig = 0.0
    for (y in max(r + 1, my0) .. min(h - r - 2, my1)) {
        val row = y * w
        for (x in max(r + 1, mx0) .. min(w - r - 2, mx1)) {
            if (mask[row + x].toInt() == 0) { eig[row + x] = 0f; continue }
            val lx = x - bx0
            val ly = y - by0
            val ia = (ly + r + 1) * W1 + lx + r + 1
            val ib = (ly - r) * W1 + lx + r + 1
            val ic = (ly + r + 1) * W1 + lx - r
            val id = (ly - r) * W1 + lx - r
            val A = sxx[ia] - sxx[ib] - sxx[ic] + sxx[id]
            val B = sxy[ia] - sxy[ib] - sxy[ic] + sxy[id]
            val C = syy[ia] - syy[ib] - syy[ic] + syy[id]
            val e = (A + C - sqrt((A - C) * (A - C) + 4 * B * B)) / 2
            eig[row + x] = e.toFloat()
            if (e > maxEig) maxEig = e
        }
    }
    if (maxEig <= 0) return 0
    val thr = quality * maxEig
    // Kandidaten in aflopende eigenwaarde (gelijke waarden: lage index eerst, zoals de stabiele sortering in het lab). Eerst een hogere
    // drempel: de gretige keuze stopt bij maxCorners, dus kandidaten onder de laatst bereikte waarde veranderen niets (zelfde uitkomst).
    val cell = max(1, minDistance)
    val gw = ceil(w.toDouble() / cell).toInt()
    val gh = ceil(h.toDouble() / cell).toInt()
    if (ws.grid.size < gw * gh * 4) { ws.grid = IntArray(gw * gh * 4); ws.gridN = IntArray(gw * gh) }
    var thr2 = max(thr, 0.2 * maxEig)
    var count = 0
    while (true) {
        // kandidaten verzamelen
        var nc = 0
        if (ws.keys.size < 1024) ws.keys = LongArray(1024)
        for (y in max(r + 1, my0) .. min(h - r - 2, my1)) {
            val row = y * w
            for (x in max(r + 1, mx0) .. min(w - r - 2, mx1)) {
                val i = row + x
                val ev = eig[i]
                if (ev.toDouble() > thr2) {
                    if (nc == ws.keys.size) ws.keys = ws.keys.copyOf(nc * 2)
                    ws.keys[nc++] = (java.lang.Float.floatToRawIntBits(ev).toLong() shl 32) or (0xFFFFFFFFL - i)
                }
            }
        }
        java.util.Arrays.sort(ws.keys, 0, nc)
        java.util.Arrays.fill(ws.gridN, 0, gw * gh, 0)
        count = 0
        var q = nc - 1
        while (q >= 0 && count < maxCorners) {
            val i = (0xFFFFFFFFL - (ws.keys[q] and 0xFFFFFFFFL)).toInt()
            q--
            val x = i % w
            val y = i / w
            val cx = x / cell
            val cy = y / cell
            var ok = true
            loop@ for (jy in max(0, cy - 1)..min(gh - 1, cy + 1)) {
                for (jx in max(0, cx - 1)..min(gw - 1, cx + 1)) {
                    val g = jy * gw + jx
                    for (m in 0 until ws.gridN[g]) {
                        val pi = ws.grid[g * 4 + m]
                        if (hypot((pi % w - x).toDouble(), (pi / w - y).toDouble()) < minDistance) { ok = false; break@loop }
                    }
                }
            }
            if (!ok) continue
            val g = cy * gw + cx
            if (ws.gridN[g] < 4) ws.grid[g * 4 + ws.gridN[g]++] = i
            outX[count] = (ox + x).toDouble()
            outY[count] = (oy + y).toDouble()
            count++
        }
        if (count >= maxCorners || thr2 <= thr) break
        thr2 = max(thr, thr2 * 0.25)
    }
    return count
}

// ---- tracker ----

/** Omlijning van de lichaamspunten van de roeier (volledig-frame-pixels). */
class BodyBox(val x0: Double, val y0: Double, val x1: Double, val y1: Double)

class HullHint(
    val timeSec: Double,
    /** Heup in volledig-frame-pixels, of null als er geen persoon is (dan geldt de laatste bekende positie). */
    val hip: Pt?,
    /** Romplengte (schouder-heup) in pixels, of null (dan de laatste bekende). */
    val torsoPx: Double?,
    /** Omlijning van de lichaamspunten van de roeier, of null. */
    val body: BodyBox?,
)

data class HullParams(
    val maxPoints: Int,
    /** Rijen van de strook: [heup_y - up*T, heup_y + down*T]; kolommen: heup_x +- half*T. */
    val up: Double,
    val down: Double,
    val half: Double,
    /** Marge (romplengtes) rond de lichaamsomlijning die uit het masker gaat. */
    val bodyMargin: Double,
    /** Percentiel (0..1) van de helderheid in de strook: alleen lichtere pixels (de romp) tellen. */
    val brightPercentile: Double,
    /** Poort (pixels) rond de voorspelling; minimaal, anders 1,5 * romplengte. */
    val gatePx: Double,
    /** Uitbijterdrempel (px) rond de mediaan, aantal rondes, minimaal aantal inliers. */
    val inlierPx: Double,
    val rounds: Int,
    val minInliers: Int,
    /** Minimaal vertrouwen (aandeel inliers/15 * exp(-mad/2)) voor ok. */
    val minConf: Double,
    /** Voor-/achterwaartse controle (px). */
    val fbPx: Double,
    /** Venster (s) van het causale heupgemiddelde als grove voorspelling. */
    val priorWindowSec: Double,
    /** Marge (px) rond de strook in de uitsnede, voor de LK-zoekruimte. */
    val padPx: Int,
    /** Doorgeschoven schatting pas vervangen door de absolute voorspelling na een gat van zoveel seconden (0 = direct). */
    val absFallbackAfterSec: Double,
    /** Aantal niveaus van de beeldpiramide (4 = lab-standaard; minder is sneller). */
    val pyramidLevels: Int,
    /** Achterwaartse controle (fbPx) aan; uit = alleen de voorwaartse meting. */
    val backCheck: Boolean,
    /** Startschatting per punt = de laatste verplaatsing van de boot (constante snelheid): minder iteraties, kleiner zoekbereik. */
    val predictMotion: Boolean,
    /** Alleen bij een getikt bootpunt: straal (romplengtes) van de schijf rond het punt waarin hoeken worden gezocht. */
    val tapRadiusT: Double,
    val lk: LkOptions,
)

val DEFAULT_HULL = HullParams(
    maxPoints = 150, up = 0.3, down = 0.75, half = 6.0, bodyMargin = 0.45, brightPercentile = 0.62, gatePx = 80.0, inlierPx = 2.5, rounds = 3,
    minInliers = 4, minConf = 0.15, fbPx = 1.5, priorWindowSec = 2.4, padPx = 80, absFallbackAfterSec = 0.0, pyramidLevels = 4, backCheck = true, predictMotion = false, tapRadiusT = 0.8, lk = DEFAULT_LK,
)

/** Parameters voor het volgen van een getikt bootpunt: kleine schijf rond het punt, minder punten, kleinere marge. */
val DEFAULT_TAP_TRACK = DEFAULT_HULL.copy(maxPoints = 60, padPx = 48, absFallbackAfterSec = 1.5)

/** Voorinstelling voor de telefoon: 60 punten, 2 piramideniveaus en een startschatting uit de laatste verplaatsing (zelfde uitkomst op de testclips, veel sneller). */
val APP_HULL = DEFAULT_HULL.copy(maxPoints = 60, pyramidLevels = 2, predictMotion = true)
val APP_TAP_TRACK = DEFAULT_TAP_TRACK.copy(pyramidLevels = 2, predictMotion = true)

class HullSample(
    /** Verplaatsing van de boot t.o.v. het eerste frame, in volledig-frame-pixels (ruw, ongladgestreken). */
    val tx: Double,
    val ty: Double,
    /** true = gemeten; false = geen betrouwbare meting (waarde = doorgeschoven schatting). */
    val ok: Boolean,
    val inliers: Int,
)

class CropRegion(val x0: Int, val y0: Int, val x1: Int, val y1: Int)

class HullTracker(private val p: HullParams = DEFAULT_HULL, private val tap: Pt? = null) {
    private var prev = Pyramid(p.pyramidLevels)
    private var cur = Pyramid(p.pyramidLevels)
    private var lastStepX = 0.0
    private var lastStepY = 0.0
    private val cap = p.maxPoints + 8
    // punten: beeldpositie en bootpositie (boot = beeld - t)
    private var nPts = 0
    private var ix = DoubleArray(cap)
    private var iy = DoubleArray(cap)
    private var bx = DoubleArray(cap)
    private var by = DoubleArray(cap)
    private var havePrev = false
    private var tx = 0.0
    private var ty = 0.0
    private var lastGoodX = 0.0
    private var lastGoodY = 0.0
    private var refAtLastGood: Pt? = null
    private var refFirst: Pt? = null
    private var lastGoodTime = 0.0
    private val hipT = ArrayList<Double>()
    private val hipP = ArrayList<Pt>()
    private var lastHip: Pt? = null
    private var lastTorso = 50.0
    private var lastBody: BodyBox? = null
    private var frames = 0
    // werkbuffers
    private val ws = LkWorkspace(p.lk.half)
    private val cws = CornerWorkspace()
    private val fwdX = DoubleArray(cap); private val fwdY = DoubleArray(cap); private val fwdOk = BooleanArray(cap)
    private val backX = DoubleArray(cap); private val backY = DoubleArray(cap); private val backOk = BooleanArray(cap)
    private val dX = DoubleArray(cap); private val dY = DoubleArray(cap)
    private val cand = BooleanArray(cap); private val inl = BooleanArray(cap)
    private val initA = DoubleArray(cap); private val initB = DoubleArray(cap)
    private val tmpA = DoubleArray(cap); private val tmpB = DoubleArray(cap)
    private var maskBuf = ByteArray(0)
    private var brightBuf = ByteArray(0)
    private var tmpMaskBuf = ByteArray(0)
    private val freshX = DoubleArray(cap); private val freshY = DoubleArray(cap)

    /** Uitsnede (volledig-frame) die de aanroeper moet aanleveren voor dit frame, op basis van de laatst bekende heup. */
    fun cropRegion(hip: Pt?, torsoPx: Double?, frameW: Int, frameH: Int): CropRegion? {
        val h = hip ?: lastHip ?: return null
        val T = torsoPx ?: lastTorso
        if (tap != null) {
            val cx = tap.x + tx
            val cy = tap.y + ty
            val r = p.tapRadiusT * T + p.padPx
            return CropRegion(max(0, floor(cx - r).toInt()), max(0, floor(cy - r).toInt()), min(frameW, ceil(cx + r).toInt()), min(frameH, ceil(cy + r).toInt()))
        }
        return CropRegion(
            max(0, floor(h.x - p.half * T - p.padPx).toInt()),
            max(0, floor(h.y - p.up * T - p.padPx).toInt()),
            min(frameW, ceil(h.x + p.half * T + p.padPx).toInt()),
            min(frameH, ceil(h.y + p.down * T + p.padPx).toInt()),
        )
    }

    private fun prior(time: Double): Pt {
        // causaal gemiddelde van de heup over priorWindowSec
        val w = p.priorWindowSec
        var n = 0
        var sx = 0.0
        var sy = 0.0
        for (k in hipT.indices) if (hipT[k] >= time - w) { sx += hipP[k].x; sy += hipP[k].y; n++ }
        if (n == 0) return lastHip ?: Pt(0.0, 0.0)
        return Pt(sx / n, sy / n)
    }

    private fun median(a: DoubleArray, n: Int): Double {
        java.util.Arrays.sort(a, 0, n)
        val m = n shr 1
        return if (n % 2 == 1) a[m] else (a[m - 1] + a[m]) / 2
    }

    /** Tijd (ms) van de laatste `update` in onderdelen, voor de analyse-info. */
    var lastPyramidNs = 0L; private set
    var lastTrackNs = 0L; private set
    var lastSeedNs = 0L; private set

    fun update(img: GrayImage, hint: HullHint): HullSample {
        val p = this.p
        val hip = hint.hip
        if (hip != null) {
            lastHip = hip
            hipT.add(hint.timeSec); hipP.add(hip)
            while (hipT.isNotEmpty() && hipT[0] < hint.timeSec - p.priorWindowSec - 1) { hipT.removeAt(0); hipP.removeAt(0) }
        }
        hint.torsoPx?.let { lastTorso = it }
        hint.body?.let { lastBody = it }
        val T = lastTorso
        val tBeforeX = tx
        val tBeforeY = ty
        val t0 = System.nanoTime()
        cur.build(img)
        val t1 = System.nanoTime()
        lastPyramidNs = t1 - t0
        val ref = prior(hint.timeSec)
        var good = false
        var inliers = 0
        if (frames == 0) {
            refFirst = ref
            refAtLastGood = ref
            good = true
        } else if (havePrev && nPts >= 6) {
            if (p.predictMotion) {
                for (k in 0 until nPts) { initA[k] = ix[k] + lastStepX; initB[k] = iy[k] + lastStepY }
                trackPoints(prev, cur, nPts, ix, iy, p.lk, fwdX, fwdY, fwdOk, ws, initA, initB)
                if (p.backCheck) {
                    for (k in 0 until nPts) { initA[k] = fwdX[k] - lastStepX; initB[k] = fwdY[k] - lastStepY }
                    trackPoints(cur, prev, nPts, fwdX, fwdY, p.lk, backX, backY, backOk, ws, initA, initB)
                }
            } else {
                trackPoints(prev, cur, nPts, ix, iy, p.lk, fwdX, fwdY, fwdOk, ws)
                if (p.backCheck) trackPoints(cur, prev, nPts, fwdX, fwdY, p.lk, backX, backY, backOk, ws)
            }
            var m = 0
            for (k in 0 until nPts) {
                if (!fwdOk[k]) continue
                if (p.backCheck && (!backOk[k] || hypot(backX[k] - ix[k], backY[k] - iy[k]) >= p.fbPx)) continue
                ix[m] = fwdX[k]; iy[m] = fwdY[k]; bx[m] = bx[k]; by[m] = by[k]
                m++
            }
            nPts = m
            if (nPts >= 8) {
                // absolute poort: verplaatsing t.o.v. het eerste frame ligt binnen de poort rond de beweging van het heupgemiddelde (geen drift)
                val r0 = refFirst ?: ref
                val predX = ref.x - r0.x
                val predY = ref.y - r0.y
                val gate = max(p.gatePx, 1.5 * T)
                var nc = 0
                for (k in 0 until nPts) {
                    dX[k] = ix[k] - bx[k]; dY[k] = iy[k] - by[k]
                    cand[k] = hypot(dX[k] - predX, dY[k] - predY) < gate
                    if (cand[k]) nc++
                }
                var tmX = 0.0
                var tmY = 0.0
                var mask = cand
                if (nc >= p.minInliers) {
                    var c = 0
                    for (k in 0 until nPts) if (cand[k]) tmpA[c++] = dX[k]
                    tmX = median(tmpA, c)
                    c = 0
                    for (k in 0 until nPts) if (cand[k]) tmpA[c++] = dY[k]
                    tmY = median(tmpA, c)
                    for (r in 0 until p.rounds) {
                        var ni = 0
                        for (k in 0 until nPts) { inl[k] = cand[k] && hypot(dX[k] - tmX, dY[k] - tmY) < p.inlierPx; if (inl[k]) ni++ }
                        if (ni < p.minInliers) break
                        c = 0
                        for (k in 0 until nPts) if (inl[k]) tmpA[c++] = dX[k]
                        tmX = median(tmpA, c)
                        c = 0
                        for (k in 0 until nPts) if (inl[k]) tmpA[c++] = dY[k]
                        tmY = median(tmpA, c)
                        mask = inl
                    }
                    var nf = 0
                    for (k in 0 until nPts) { inl[k] = cand[k] && hypot(dX[k] - tmX, dY[k] - tmY) < p.inlierPx; if (inl[k]) nf++ }
                    if (nf >= p.minInliers) {
                        mask = inl
                        // mad (mediane afwijking van de inliers; bovenste mediaan) vóór het filteren van de punten
                        var c2 = 0
                        for (k in 0 until nPts) if (mask[k]) tmpB[c2++] = hypot(dX[k] - tmX, dY[k] - tmY)
                        java.util.Arrays.sort(tmpB, 0, c2)
                        val mad = if (c2 > 0) tmpB[c2 shr 1] else 0.0
                        var mm = 0
                        for (k in 0 until nPts) if (mask[k]) { ix[mm] = ix[k]; iy[mm] = iy[k]; bx[mm] = bx[k]; by[mm] = by[k]; mm++ }
                        nPts = mm
                        val conf = min(1.0, nf / 15.0) * exp(-mad / 2)
                        if (conf > p.minConf) {
                            tx = tmX; ty = tmY
                            good = true
                            inliers = nPts
                            lastGoodX = tmX; lastGoodY = tmY
                            lastGoodTime = hint.timeSec
                            refAtLastGood = ref
                        }
                    }
                }
            }
        }
        val t2 = System.nanoTime()
        lastTrackNs = t2 - t1
        if (frames > 0 && !good) {
            // geen betrouwbare meting: extrapoleer met de beweging van het heupgemiddelde en zaai opnieuw
            nPts = 0
            val rg = refAtLastGood ?: ref
            val holdX = lastGoodX + (ref.x - rg.x)
            val holdY = lastGoodY + (ref.y - rg.y)
            // na een lang gat (bijv. roeier uit beeld) is de doorgeschoven schatting verouderd: val dan terug op de absolute voorspelling
            val r0 = refFirst ?: ref
            val absX = ref.x - r0.x
            val absY = ref.y - r0.y
            val longGap = hint.timeSec - lastGoodTime >= p.absFallbackAfterSec
            if (hint.hip != null && longGap && hypot(holdX - absX, holdY - absY) > 0.5 * max(p.gatePx, 1.5 * T)) { tx = absX; ty = absY } else { tx = holdX; ty = holdY }
        }
        // aanvullen
        val lh = lastHip
        if (nPts < 0.7 * p.maxPoints && lh != null) {
            val n = img.width * img.height
            if (maskBuf.size < n) { maskBuf = ByteArray(n); brightBuf = ByteArray(n); tmpMaskBuf = ByteArray(n) }
            if (tap != null) tapMask(img, T) else hullMask(img, lh, T)
            for (k in 0 until nPts) clearDisc(maskBuf, img, ix[k] - img.ox, iy[k] - img.oy, 8.0)
            val nf = detectCorners(cur.levels[0], img.ox, img.oy, maskBuf, p.maxPoints - nPts, freshX, freshY, cws)
            for (k in 0 until nf) {
                ix[nPts] = freshX[k]; iy[nPts] = freshY[k]
                bx[nPts] = freshX[k] - tx; by[nPts] = freshY[k] - ty
                nPts++
            }
        }
        lastSeedNs = System.nanoTime() - t2
        lastStepX = tx - tBeforeX; lastStepY = ty - tBeforeY
        // wissel: de huidige piramide wordt de vorige
        val sw = prev; prev = cur; cur = sw
        havePrev = true
        frames++
        return HullSample(tx, ty, good, inliers)
    }

    private fun clearDisc(mask: ByteArray, img: GrayImage, cx: Double, cy: Double, r: Double) {
        for (y in max(0, floor(cy - r).toInt())..min(img.height - 1, ceil(cy + r).toInt())) {
            for (x in max(0, floor(cx - r).toInt())..min(img.width - 1, ceil(cx + r).toInt())) {
                if ((x - cx) * (x - cx) + (y - cy) * (y - cy) <= r * r) mask[y * img.width + x] = 0
            }
        }
    }

    /** Masker (uitsnede-coördinaten) bij een getikt punt: een schijf rond de voorspelde plek van het punt. */
    private fun tapMask(img: GrayImage, T: Double) {
        java.util.Arrays.fill(maskBuf, 0, img.width * img.height, 0)
        val cx = tap!!.x + tx - img.ox
        val cy = tap.y + ty - img.oy
        val r = p.tapRadiusT * T
        for (y in max(0, floor(cy - r).toInt())..min(img.height - 1, ceil(cy + r).toInt())) {
            for (x in max(0, floor(cx - r).toInt())..min(img.width - 1, ceil(cx + r).toInt())) {
                if ((x - cx) * (x - cx) + (y - cy) * (y - cy) <= r * r) maskBuf[y * img.width + x] = 1
            }
        }
    }

    /** Masker (uitsnede-coördinaten) in `maskBuf`: lichte pixels (de romp) in de strook rond de heup, minus het lichaam van de roeier. */
    private fun hullMask(img: GrayImage, hip: Pt, T: Double) {
        val p = this.p
        val w = img.width
        val h = img.height
        val m = maskBuf
        java.util.Arrays.fill(m, 0, w * h, 0)
        val x0 = max(0, floor(hip.x - p.half * T - img.ox).toInt())
        val x1 = min(w, ceil(hip.x + p.half * T - img.ox).toInt())
        val y0 = max(0, floor(hip.y - p.up * T - img.oy).toInt())
        val y1 = min(h, ceil(hip.y + p.down * T - img.oy).toInt())
        if (x1 <= x0 || y1 <= y0) return
        val hist = IntArray(256)
        var n = 0
        for (y in y0 until y1) for (x in x0 until x1) { hist[img.data[y * w + x].toInt() and 0xFF]++; n++ }
        var acc = 0
        var thr = 0
        for (v in 0 until 256) { acc += hist[v]; if (acc >= p.brightPercentile * n) { thr = v; break } }
        val bright = brightBuf
        val tmp = tmpMaskBuf
        for (y in y0 until y1) for (x in x0 until x1) bright[y * w + x] = if ((img.data[y * w + x].toInt() and 0xFF) > thr) 1 else 0
        // 5x5-dilatie (separabel), begrensd tot de strook
        for (y in y0 until y1) for (x in x0 until x1) {
            var v: Byte = 0
            var k = -2
            while (k <= 2 && v.toInt() == 0) { val xx = x + k; if (xx in x0 until x1 && bright[y * w + xx].toInt() != 0) v = 1; k++ }
            tmp[y * w + x] = v
        }
        for (y in y0 until y1) for (x in x0 until x1) {
            var v: Byte = 0
            var k = -2
            while (k <= 2 && v.toInt() == 0) { val yy = y + k; if (yy in y0 until y1 && tmp[yy * w + x].toInt() != 0) v = 1; k++ }
            m[y * w + x] = v
        }
        val b = lastBody
        if (b != null) {
            val bx0 = max(0, floor(b.x0 - p.bodyMargin * T - img.ox).toInt())
            val bx1 = min(w, ceil(b.x1 + p.bodyMargin * T - img.ox).toInt())
            val by0 = max(0, floor(b.y0 - p.bodyMargin * T - img.oy).toInt())
            val by1 = min(h, ceil(b.y1 + p.bodyMargin * T - img.oy).toInt())
            for (y in by0 until by1) for (x in bx0 until bx1) m[y * w + x] = 0
        }
    }
}

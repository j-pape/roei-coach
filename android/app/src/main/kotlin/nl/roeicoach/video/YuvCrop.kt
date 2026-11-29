package nl.roeicoach.video

import nl.roeicoach.core.Roi
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Eén gedecodeerd videoframe als YUV 4:2:0 (planen met eigen rij- en pixelstap, zoals MediaCodec ze geeft).
 * `width`/`height` = zichtbaar gebied (bronbeeld vóór rotatie), `cropLeft`/`cropTop` = begin daarvan in de planen.
 */
class YuvFrame(
    val width: Int,
    val height: Int,
    val cropLeft: Int,
    val cropTop: Int,
    val y: ByteArray, val yRowStride: Int, val yPixelStride: Int,
    val u: ByteArray, val uRowStride: Int, val uPixelStride: Int,
    val v: ByteArray, val vRowStride: Int, val vPixelStride: Int,
    /** Kleurmatrix: BT.709 (HD) of BT.601, beperkt (16..235) of vol bereik. */
    val bt709: Boolean,
    val fullRange: Boolean,
)

/**
 * Knipt het kader (genormaliseerd in het getoonde beeld) op volle bronresolutie uit het frame en schaalt het naar `outW x outH` (ARGB).
 * Bilineair; bij verkleinen wordt per uitvoerpixel gemiddeld over maximaal 4x4 deelpunten (anders aliasing). Dit vervangt
 * `canvas.drawImage(video, roi..., 0, 0, w, h)` uit het lab.
 */
object YuvCrop {
    /** Traag referentie-algoritme (Double per deelpunt); alleen voor tests (pariteit met `cropToArgb`). */
    fun cropToArgbReference(f: YuvFrame, roi: Roi, rotation: Int, outW: Int, outH: Int, out: IntArray) {
        val rect = CropTransform.sourceRect(roi, f.width, f.height, rotation)
        val rw = rect[2] - rect[0]
        val rh = rect[3] - rect[1]
        val scaleX = rw / outW
        val scaleY = rh / outH
        val sub = max(1, min(4, ceil(max(scaleX, scaleY) - 1e-9).toInt()))
        val rot = ((rotation % 360) + 360) % 360
        val rgb = DoubleArray(3)
        for (oy in 0 until outH) {
            for (ox in 0 until outW) {
                var r = 0.0; var g = 0.0; var b = 0.0
                for (sy in 0 until sub) {
                    for (sx in 0 until sub) {
                        // punt in het getoonde beeld (genormaliseerd binnen het kader), dan naar bronpixels
                        val du = (ox + (sx + 0.5) / sub) / outW
                        val dv = (oy + (sy + 0.5) / sub) / outH
                        val u = roi.x + du * roi.w
                        val v = roi.y + dv * roi.h
                        val nx: Double
                        val ny: Double
                        when (rot) {
                            90 -> { nx = v; ny = 1 - u }
                            180 -> { nx = 1 - u; ny = 1 - v }
                            270 -> { nx = 1 - v; ny = u }
                            else -> { nx = u; ny = v }
                        }
                        val px = nx * f.width - 0.5
                        val py = ny * f.height - 0.5
                        val yy = sample(f.y, f.yRowStride, f.yPixelStride, f.cropLeft, f.cropTop, f.width, f.height, px, py)
                        // chroma: halve resolutie, middelpunt van chroma-sample (cx, cy) ligt op luma (2cx + 0.5, 2cy + 0.5)
                        val cx = (px - 0.5) / 2
                        val cy = (py - 0.5) / 2
                        val uu = sample(f.u, f.uRowStride, f.uPixelStride, f.cropLeft / 2, f.cropTop / 2, (f.width + 1) / 2, (f.height + 1) / 2, cx, cy)
                        val vv = sample(f.v, f.vRowStride, f.vPixelStride, f.cropLeft / 2, f.cropTop / 2, (f.width + 1) / 2, (f.height + 1) / 2, cx, cy)
                        yuvToRgb(yy, uu, vv, f.bt709, f.fullRange, rgb)
                        r += rgb[0]; g += rgb[1]; b += rgb[2]
                    }
                }
                val n = (sub * sub).toDouble()
                out[oy * outW + ox] = (0xFF shl 24) or (clamp8(r / n) shl 16) or (clamp8(g / n) shl 8) or clamp8(b / n)
            }
        }
    }


    /**
     * Zeer snelle versie voor het gewone geval (geen verkleining, rotatie 0 of 180): luma bilineair, chroma dichtstbijzijnde sample (de chroma
     * heeft toch halve resolutie), alles in gehele getallen en per rij vooraf berekend. Valt anders terug op [cropToArgbGeneral].
     */
    /**
     * True als [cropToArgb] voor deze invoer in het trage algemene pad (supersampling, 4-16 deelpunten per pixel) belandt: bij verkleinen
     * (de bron-uitsnede is groter dan de uitvoer) tenzij `allowAlias` het snelle pad toestaat tot [ALIAS_MAX_SCALE] x verkleinen.
     */
    fun usesGeneralPath(f: YuvFrame, roi: Roi, rotation: Int, outW: Int, outH: Int, allowAlias: Boolean = false): Boolean {
        val rect = CropTransform.sourceRect(roi, f.width, f.height, rotation)
        val rot = ((rotation % 360) + 360) % 360
        val scale = if (rot == 90 || rot == 270) max((rect[2] - rect[0]) / outH, (rect[3] - rect[1]) / outW) else max((rect[2] - rect[0]) / outW, (rect[3] - rect[1]) / outH)
        return scale > 1.0 && !(allowAlias && scale <= ALIAS_MAX_SCALE)
    }

    /** Tot deze verkleiningsfactor mag de snelle crop zonder supersampling werken (live): enige aliasing, maar 10-20 x sneller dan het algemene pad. */
    const val ALIAS_MAX_SCALE = 3.0

    fun cropToArgb(f: YuvFrame, roi: Roi, rotation: Int, outW: Int, outH: Int, out: IntArray, allowAlias: Boolean = false) {
        val rect = CropTransform.sourceRect(roi, f.width, f.height, rotation)
        val rot = ((rotation % 360) + 360) % 360
        // bij 90/270 loopt de bronbreedte mee met de getoonde hoogte en omgekeerd
        val scale = if (rot == 90 || rot == 270) max((rect[2] - rect[0]) / outH, (rect[3] - rect[1]) / outW) else max((rect[2] - rect[0]) / outW, (rect[3] - rect[1]) / outH)
        if (scale > 1.0 && !(allowAlias && scale <= ALIAS_MAX_SCALE)) { cropToArgbGeneral(f, roi, rotation, outW, outH, out); return }
        if (rot == 90 || rot == 270) { cropToArgbRotated(f, roi, rot == 270, outW, outH, out, allowAlias); return }
        val flip = rot == 180
        val w = f.width; val h = f.height
        // kolomtabellen: luma x0/x1/gewicht en chroma-offset
        val xo0 = IntArray(outW); val xo1 = IntArray(outW); val xf = IntArray(outW); val xc = IntArray(outW)
        for (ox in 0 until outW) {
            val u = roi.x + (ox + 0.5) / outW * roi.w
            val px = (if (flip) 1 - u else u) * w - 0.5
            val cp = min(w - 1.0, max(0.0, px))
            val a = cp.toInt()
            xo0[ox] = (f.cropLeft + a) * f.yPixelStride
            xo1[ox] = (f.cropLeft + min(w - 1, a + 1)) * f.yPixelStride
            xf[ox] = ((cp - a) * 256).toInt()
            val cx = min((w + 1) / 2 - 1, max(0, ((cp + 0.5) / 2).toInt()))
            xc[ox] = f.cropLeft / 2 + cx
        }
        val full = f.fullRange
        val yMul = if (full) 256 else 298
        val yOff = if (full) 0 else 16
        val rv: Int; val gu: Int; val gv: Int; val bu: Int
        if (f.bt709) { rv = if (full) 403 else 459; gu = if (full) 48 else 55; gv = if (full) 120 else 136; bu = if (full) 475 else 541 }
        else { rv = if (full) 359 else 409; gu = if (full) 88 else 100; gv = if (full) 183 else 208; bu = if (full) 454 else 516 }
        val yp = f.y; val up = f.u; val vp = f.v
        val ch = (h + 1) / 2
        for (oy in 0 until outH) {
            val v = roi.y + (oy + 0.5) / outH * roi.h
            val py = (if (flip) 1 - v else v) * h - 0.5
            val cp = min(h - 1.0, max(0.0, py))
            val a = cp.toInt()
            val r0 = (f.cropTop + a) * f.yRowStride
            val r1 = (f.cropTop + min(h - 1, a + 1)) * f.yRowStride
            val fy = ((cp - a) * 256).toInt()
            val cy = f.cropTop / 2 + min(ch - 1, max(0, ((cp + 0.5) / 2).toInt()))
            val uRow = cy * f.uRowStride; val vRow = cy * f.vRowStride
            val uPix = f.uPixelStride; val vPix = f.vPixelStride
            var o = oy * outW
            for (ox in 0 until outW) {
                val fx = xf[ox]
                val x0 = xo0[ox]; val x1 = xo1[ox]
                val t = (yp[r0 + x0].toInt() and 0xFF) * (256 - fx) + (yp[r0 + x1].toInt() and 0xFF) * fx
                val b = (yp[r1 + x0].toInt() and 0xFF) * (256 - fx) + (yp[r1 + x1].toInt() and 0xFF) * fx
                val yy = (t * (256 - fy) + b * fy) shr 16
                val c = xc[ox]
                val uu = (up[uRow + c * uPix].toInt() and 0xFF) - 128
                val vv = (vp[vRow + c * vPix].toInt() and 0xFF) - 128
                val yl = yMul * (yy - yOff) + 128
                var r = (yl + rv * vv) shr 8; if (r < 0) r = 0 else if (r > 255) r = 255
                var g = (yl - gu * uu - gv * vv) shr 8; if (g < 0) g = 0 else if (g > 255) g = 255
                var bl = (yl + bu * uu) shr 8; if (bl < 0) bl = 0 else if (bl > 255) bl = 255
                out[o++] = (0xFF shl 24) or (r shl 16) or (g shl 8) or bl
            }
        }
    }


    private val scratch = ThreadLocal<IntArray>()

    /**
     * Snelle versie voor 90 en 270 graden (geen verkleining): de uitsnede wordt eerst in bronrichting gemaakt met het snelle pad voor rotatie 0
     * (zelfde kolom- en rijtabellen, alleen opeenvolgende geheugentoegang) en daarna getransponeerd naar het getoonde beeld. Nodig omdat een camera die in
     * een andere stand dan de sensor wordt gehouden (CameraX `rotationDegrees` 90 of 270) anders in het trage algemene pad belandde.
     * 90: getoond (u, v) = bron (nx = v, ny = 1 - u); 270: nx = 1 - v, ny = u.
     */
    private fun cropToArgbRotated(f: YuvFrame, roi: Roi, r270: Boolean, outW: Int, outH: Int, out: IntArray, allowAlias: Boolean) {
        val n = outW * outH
        var s = scratch.get()
        if (s == null || s.size < n) { s = IntArray(n); scratch.set(s) }
        val src = if (r270) Roi(1 - (roi.y + roi.h), roi.x, roi.h, roi.w) else Roi(roi.y, 1 - (roi.x + roi.w), roi.h, roi.w)
        // bronbeeld-uitsnede: breedte outH (loopt mee met de getoonde rij), hoogte outW (loopt mee met de getoonde kolom)
        cropToArgb(f, src, 0, outH, outW, s, allowAlias)
        if (!r270) {
            for (oy in 0 until outH) { var o = oy * outW; for (ox in 0 until outW) out[o++] = s[(outW - 1 - ox) * outH + oy] }
        } else {
            for (oy in 0 until outH) { var o = oy * outW; val col = outH - 1 - oy; for (ox in 0 until outW) out[o++] = s[ox * outH + col] }
        }
    }

    /**
     * Snelle versie van [cropToArgbReference] (zelfde resultaat binnen enkele kleurniveaus): de bronpositie per uitvoerkolom en -rij wordt
     * eenmalig berekend (de afbeelding is gescheiden: hoogstens kolom- en rij-afhankelijk, ook bij 90/270 graden), bilineaire gewichten en
     * kleurconversie in gehele getallen (8 bit), geen allocaties per pixel. Bij verkleinen: gemiddelde over `sub` x `sub` deelpunten.
     */
    fun cropToArgbGeneral(f: YuvFrame, roi: Roi, rotation: Int, outW: Int, outH: Int, out: IntArray) {
        val rect = CropTransform.sourceRect(roi, f.width, f.height, rotation)
        val scale = max((rect[2] - rect[0]) / outW, (rect[3] - rect[1]) / outH)
        val sub = max(1, min(4, ceil(scale - 1e-9).toInt()))
        val rot = ((rotation % 360) + 360) % 360
        val swap = rot == 90 || rot == 270
        val cw = (f.width + 1) / 2
        val ch = (f.height + 1) / 2
        // per deelpunt-index en per uitvoerkolom (u-richting) en -rij (v-richting): bronpositie langs de x-as of y-as van het bronbeeld
        val nU = outW
        val nV = outH
        // plan voor de x-rol en y-rol: lengte nXr / nYr (afhankelijk van rotatie)
        val nXr = if (swap) nV else nU
        val nYr = if (swap) nU else nV
        class Axis(n: Int, size: Int, csize: Int) {
            val l0 = IntArray(n * sub); val l1 = IntArray(n * sub); val lf = IntArray(n * sub)
            val c0 = IntArray(n * sub); val c1 = IntArray(n * sub); val cf = IntArray(n * sub)
            val size = size; val csize = csize
            fun set(i: Int, p: Double) {
                // luma: p in pixels (middens op gehele getallen)
                val cp = min(size - 1.0, max(0.0, p)); val a = floor(cp).toInt(); l0[i] = a; l1[i] = min(size - 1, a + 1); lf[i] = ((cp - a) * 256).toInt()
                val q = (p - 0.5) / 2
                val cq = min(csize - 1.0, max(0.0, q)); val b = floor(cq).toInt(); c0[i] = b; c1[i] = min(csize - 1, b + 1); cf[i] = ((cq - b) * 256).toInt()
            }
        }
        val xr = Axis(nXr, f.width, cw)
        val yr = Axis(nYr, f.height, ch)
        for (si in 0 until sub) {
            val off = (si + 0.5) / sub
            for (o in 0 until nU) {
                val u = roi.x + (o + off) / outW * roi.w
                // u bepaalt: rot0 nx=u, 90: ny=1-u, 180: nx=1-u, 270: ny=u
                when (rot) {
                    0 -> xr.set(o * sub + si, u * f.width - 0.5)
                    90 -> yr.set(o * sub + si, (1 - u) * f.height - 0.5)
                    180 -> xr.set(o * sub + si, (1 - u) * f.width - 0.5)
                    else -> yr.set(o * sub + si, u * f.height - 0.5)
                }
            }
            for (o in 0 until nV) {
                val v = roi.y + (o + off) / outH * roi.h
                // v bepaalt: rot0 ny=v, 90: nx=v, 180: ny=1-v, 270: nx=1-v
                when (rot) {
                    0 -> yr.set(o * sub + si, v * f.height - 0.5)
                    90 -> xr.set(o * sub + si, v * f.width - 0.5)
                    180 -> yr.set(o * sub + si, (1 - v) * f.height - 0.5)
                    else -> xr.set(o * sub + si, (1 - v) * f.width - 0.5)
                }
            }
        }
        // kleurcoëfficiënten (x256)
        val full = f.fullRange
        val yMul = if (full) 256 else 298
        val yOff = if (full) 0 else 16
        val rv: Int; val gu: Int; val gv: Int; val bu: Int
        if (f.bt709) { rv = if (full) 403 else 459; gu = if (full) 48 else 55; gv = if (full) 120 else 136; bu = if (full) 475 else 541 }
        else { rv = if (full) 359 else 409; gu = if (full) 88 else 100; gv = if (full) 183 else 208; bu = if (full) 454 else 516 }
        val yp = f.y; val up = f.u; val vp = f.v
        val yRow = f.yRowStride; val yPix = f.yPixelStride; val uRow = f.uRowStride; val uPix = f.uPixelStride; val vRow = f.vRowStride; val vPix = f.vPixelStride
        val left = f.cropLeft; val top = f.cropTop; val cl = left / 2; val ct = top / 2
        val total = sub * sub
        for (oy in 0 until outH) {
            for (ox in 0 until outW) {
                var sr = 0; var sg = 0; var sb = 0
                for (sj in 0 until sub) {
                    for (si in 0 until sub) {
                        // index in de x-rol en y-rol voor dit deelpunt: de u-richting (kolom) hoort bij si, de v-richting (rij) bij sj
                        val xi: Int; val yi: Int
                        if (swap) { xi = oy * sub + sj; yi = ox * sub + si } else { xi = ox * sub + si; yi = oy * sub + sj }
                        val fx = xr.lf[xi]; val fy = yr.lf[yi]
                        val r0 = (top + yr.l0[yi]) * yRow; val r1 = (top + yr.l1[yi]) * yRow
                        val x0 = (left + xr.l0[xi]) * yPix; val x1 = (left + xr.l1[xi]) * yPix
                        val t = (yp[r0 + x0].toInt() and 0xFF) * (256 - fx) + (yp[r0 + x1].toInt() and 0xFF) * fx
                        val b = (yp[r1 + x0].toInt() and 0xFF) * (256 - fx) + (yp[r1 + x1].toInt() and 0xFF) * fx
                        val yy = (t * (256 - fy) + b * fy) shr 16
                        val cfx = xr.cf[xi]; val cfy = yr.cf[yi]
                        val cr0 = (ct + yr.c0[yi]); val cr1 = (ct + yr.c1[yi]); val cx0 = (cl + xr.c0[xi]); val cx1 = (cl + xr.c1[xi])
                        val ut = (up[cr0 * uRow + cx0 * uPix].toInt() and 0xFF) * (256 - cfx) + (up[cr0 * uRow + cx1 * uPix].toInt() and 0xFF) * cfx
                        val ub = (up[cr1 * uRow + cx0 * uPix].toInt() and 0xFF) * (256 - cfx) + (up[cr1 * uRow + cx1 * uPix].toInt() and 0xFF) * cfx
                        val uu = ((ut * (256 - cfy) + ub * cfy) shr 16) - 128
                        val vt = (vp[cr0 * vRow + cx0 * vPix].toInt() and 0xFF) * (256 - cfx) + (vp[cr0 * vRow + cx1 * vPix].toInt() and 0xFF) * cfx
                        val vb = (vp[cr1 * vRow + cx0 * vPix].toInt() and 0xFF) * (256 - cfx) + (vp[cr1 * vRow + cx1 * vPix].toInt() and 0xFF) * cfx
                        val vv = ((vt * (256 - cfy) + vb * cfy) shr 16) - 128
                        val yl = yMul * (yy - yOff) + 128
                        sr += (yl + rv * vv) shr 8
                        sg += (yl - gu * uu - gv * vv) shr 8
                        sb += (yl + bu * uu) shr 8
                    }
                }
                val r = clamp255(sr / total); val g = clamp255(sg / total); val bl = clamp255(sb / total)
                out[oy * outW + ox] = (0xFF shl 24) or (r shl 16) or (g shl 8) or bl
            }
        }
    }

    private fun clamp255(x: Int): Int = if (x < 0) 0 else if (x > 255) 255 else x

    private fun clamp8(x: Double): Int = min(255, max(0, (x + 0.5).toInt()))

    /** Bilineaire waarde op (x, y) in planecoördinaten (pixelmiddens op gehele getallen), randen vastgeklemd. */
    private fun sample(p: ByteArray, rowStride: Int, pixelStride: Int, left: Int, top: Int, w: Int, h: Int, x: Double, y: Double): Double {
        val cx = min(w - 1.0, max(0.0, x))
        val cy = min(h - 1.0, max(0.0, y))
        val x0 = floor(cx).toInt()
        val y0 = floor(cy).toInt()
        val x1 = min(w - 1, x0 + 1)
        val y1 = min(h - 1, y0 + 1)
        val fx = cx - x0
        val fy = cy - y0
        fun at(xx: Int, yy: Int): Double = (p[(top + yy) * rowStride + (left + xx) * pixelStride].toInt() and 0xFF).toDouble()
        val a = at(x0, y0) * (1 - fx) + at(x1, y0) * fx
        val b = at(x0, y1) * (1 - fx) + at(x1, y1) * fx
        return a * (1 - fy) + b * fy
    }

    fun yuvToRgb(y: Double, u: Double, v: Double, bt709: Boolean, fullRange: Boolean, out: DoubleArray) {
        val yn = if (fullRange) y else (y - 16) * (255.0 / 219.0)
        val un = (if (fullRange) u - 128 else (u - 128) * (255.0 / 224.0))
        val vn = (if (fullRange) v - 128 else (v - 128) * (255.0 / 224.0))
        val kr = if (bt709) 0.2126 else 0.299
        val kb = if (bt709) 0.0722 else 0.114
        val kg = 1 - kr - kb
        val r = yn + 2 * (1 - kr) * vn
        val b = yn + 2 * (1 - kb) * un
        val g = (yn - kr * r - kb * b) / kg
        out[0] = r; out[1] = g; out[2] = b
    }
}

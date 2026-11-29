package nl.roeicoach.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Pariteit van de pixelstap (Hull.kt) met het lab (hull.ts) op een synthetische beeldreeks. De beelden komen uit een deterministische
 * ruisfunctie (alleen +,-,* op doubles en 32-bit-gehele-getalbewerkingen), dezelfde als in lab/eval/golden.mjs; de verwachte uitvoer per frame
 * staat in golden/hull-synthetic.json. De reeks bevat frames waarin het volgen mislukt (andere beelden) en herstelt.
 */
class HullTest {
    private fun hash2(ix: Int, iy: Int, seed: Int): Double {
        var h = ix * 374761393 + iy * 668265263 + seed * 1274126177
        h = (h xor (h ushr 13)) * 1274126177
        h = h xor (h ushr 16)
        return (h.toLong() and 0xFFFFFFFFL) / 4294967296.0
    }

    private fun noise(x: Double, y: Double, seed: Int): Double {
        val xi = floor(x)
        val yi = floor(y)
        val fx = x - xi
        val fy = y - yi
        val sx = fx * fx * (3 - 2 * fx)
        val sy = fy * fy * (3 - 2 * fy)
        val ix = xi.toInt()
        val iy = yi.toInt()
        val a = hash2(ix, iy, seed)
        val b = hash2(ix + 1, iy, seed)
        val c = hash2(ix, iy + 1, seed)
        val d = hash2(ix + 1, iy + 1, seed)
        return (a * (1 - sx) + b * sx) * (1 - sy) + (c * (1 - sx) + d * sx) * sy
    }

    private fun tex(x: Double, y: Double, seed: Int): Int {
        val v = 20 + 90 * noise(x / 5, y / 5, seed) + 80 * noise(x / 11, y / 11, seed + 1) + 60 * noise(x / 27, y / 27, seed + 2)
        return max(0, min(255, floor(v + 0.5).toInt()))
    }

    @Test
    fun pixelStepMatchesLabOnSyntheticSequence() {
        val doc = Golden.load("hull-synthetic")
        val sc = doc["scene"]
        val W = sc["width"].int()
        val H = sc["height"].int()
        val torso = sc["torsoPx"].dbl()
        val tapPt = doc["tap"].let { Pt(it["x"].dbl(), it["y"].dbl()) }
        val trackers = mapOf("hull" to HullTracker(DEFAULT_HULL), "tap" to HullTracker(DEFAULT_TAP_TRACK, tapPt), "hullApp" to HullTracker(APP_HULL), "tapApp" to HullTracker(APP_TAP_TRACK, tapPt))
        var maxDev = 0.0
        var compared = 0
        var okMismatch = 0
        var inlierMismatch = 0
        for (fr in doc["frames"].arr()) {
            val i = fr["i"].int()
            val mtx = 3.2 * i + 25 * sin(i * 0.2)
            val mty = 0.8 * i - 6 * sin(i * 0.13)
            val hint = fr["hint"]
            val hipA = hint["hip"].let { if (it is kotlinx.serialization.json.JsonNull) null else it.arr() }
            val bd = hint["body"].arr()
            val h = HullHint(
                hint["t"].dbl(), hipA?.let { Pt(it[0].dbl(), it[1].dbl()) }, hint["torso"].let { if (it is kotlinx.serialization.json.JsonNull) null else it.dbl() },
                BodyBox(bd[0].dbl(), bd[1].dbl(), bd[2].dbl(), bd[3].dbl()),
            )
            val blank = i in 40..44
            for ((name, tr) in trackers) {
                val e = fr[name]
                val r = tr.cropRegion(h.hip, h.torsoPx, W, H)
                if (e is kotlinx.serialization.json.JsonNull) { assertTrue(r == null, "$name frame $i: lab geen uitsnede"); continue }
                assertTrue(r != null, "$name frame $i: uitsnede")
                val reg = e["region"].arr().map { it.int() }
                assertEquals(reg, listOf(r!!.x0, r.y0, r.x1, r.y1), "$name frame $i uitsnede")
                val w = r.x1 - r.x0
                val hh = r.y1 - r.y0
                val data = ByteArray(w * hh)
                for (y in 0 until hh) for (x in 0 until w) {
                    data[y * w + x] = (if (blank) tex((r.x0 + x).toDouble(), (r.y0 + y).toDouble(), 77) else tex(r.x0 + x - mtx, r.y0 + y - mty, 5)).toByte()
                }
                val s = tr.update(GrayImage(data, w, hh, r.x0, r.y0), h)
                val d = hypot(s.tx - e["tx"].dbl(), s.ty - e["ty"].dbl())
                maxDev = max(maxDev, d)
                compared++
                if (s.ok != (e["ok"].int() == 1)) okMismatch++
                if (s.inliers != e["inliers"].int()) inlierMismatch++
            }
        }
        println("hull-synthetic: $compared metingen vergeleken, max afwijking tx/ty ${"%.2e".format(maxDev)} px, ok-verschillen $okMismatch, inlier-verschillen $inlierMismatch")
        assertEquals(0, okMismatch, "ok-vlag per frame")
        assertTrue(maxDev < 1e-3, "tx/ty gelijk aan lab (max $maxDev px)")
        assertEquals(0, inlierMismatch, "aantal inliers per frame")
    }

    @Test
    fun tracksKnownTranslation() {
        // eenvoudige reeks: de boot schuift 2,5 px per frame naar links; de romp-tracker volgt dat binnen 0,3 px
        val W = 700
        val H = 400
        val tr = HullTracker(DEFAULT_HULL)
        var last = HullSample(0.0, 0.0, false, 0)
        for (i in 0 until 30) {
            val tx = -2.5 * i
            val hip = Pt(350.0 + 0.5 * tx, 200.0)
            val hint = HullHint(i / 30.0, hip, 60.0, BodyBox(hip.x - 30, hip.y - 100, hip.x + 40, hip.y + 20))
            val r = tr.cropRegion(hip, 60.0, W, H)!!
            val w = r.x1 - r.x0
            val hh = r.y1 - r.y0
            val data = ByteArray(w * hh) { k -> tex((r.x0 + k % w) - tx, (r.y0 + k / w).toDouble(), 9).toByte() }
            last = tr.update(GrayImage(data, w, hh, r.x0, r.y0), hint)
        }
        assertTrue(last.ok)
        assertEquals(-2.5 * 29, last.tx, 0.3)
        assertEquals(0.0, last.ty, 0.3)
    }
}

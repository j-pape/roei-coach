package nl.roeicoach.core.drone

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPInputStream
import kotlin.math.abs
import kotlin.math.cos

/**
 * Pariteit van de drone-kern (:core, package drone) met het lab (lab/src/drone). Golden data: `node lab/eval/golden-drone.mjs`.
 *  - geometrie: exact (1e-9)
 *  - cycli/SPM/symmetrie/koers/voorcontrole: exact op synthetische reeksen en op de per-frame metingen van 5 echte clips (06, 02, 03, 11, 09)
 *  - romp en lijnscore: op 4 vaste echte frames (gzip), 1e-6 px en 1e-3 op de score; argmax-hoek binnen 0,5 graad
 *  - Viterbi, z-score, mediaan per bin: op een deterministische pseudo-reeks
 * De clips zelf worden niet als frames bewaard (ca. 700 MB per clip): zie de kop van lab/eval/golden-drone.mjs.
 */
class DroneGoldenTest {
    private fun load(name: String): JsonElement {
        val s = DroneGoldenTest::class.java.getResourceAsStream("/golden/$name") ?: error("golden/$name ontbreekt in de testresources")
        return s.use { Json.parseToJsonElement(it.readBytes().toString(Charsets.UTF_8)) }
    }

    private fun JsonElement.o(k: String): JsonElement = jsonObject[k] ?: error("sleutel '$k' ontbreekt")
    private fun JsonElement.d(): Double = (this as JsonPrimitive).double
    private fun JsonElement.dn(): Double = if (this is JsonNull) Double.NaN else (this as JsonPrimitive).double
    private fun JsonElement.i(): Int = (this as JsonPrimitive).int
    private fun JsonElement.nullable(): JsonElement? = if (this is JsonNull) null else this
    private fun JsonElement.dArr(): DoubleArray = jsonArray.map { it.dn() }.toDoubleArray()
    private fun JsonElement.fArr(): FloatArray = jsonArray.map { it.d().toFloat() }.toFloatArray()
    private fun JsonElement.items(): JsonArray = jsonArray

    private fun near(exp: Double, act: Double, tol: Double, what: String) {
        if (exp.isNaN()) assertTrue(act.isNaN(), "$what: verwacht NaN, kreeg $act") else assertEquals(exp, act, tol, what)
    }

    private fun nearOpt(exp: JsonElement?, act: Double?, tol: Double, what: String) {
        if (exp == null || exp is JsonNull) assertNull(act, what) else {
            assertNotNull(act, what)
            assertEquals(exp.d(), act!!, tol, what)
        }
    }

    private fun checkStrokes(exp: JsonElement, act: List<OarStroke>, tol: Double, what: String) {
        assertEquals(exp.items().size, act.size, "$what: aantal slagen")
        exp.items().forEachIndexed { i, e ->
            val a = act[i]
            assertEquals(e.o("tCatch").d(), a.tCatch, tol, "$what[$i].tCatch")
            assertEquals(e.o("tFinish").d(), a.tFinish, tol, "$what[$i].tFinish")
            assertEquals(e.o("catchDeg").d(), a.catchDeg, tol, "$what[$i].catchDeg")
            assertEquals(e.o("finishDeg").d(), a.finishDeg, tol, "$what[$i].finishDeg")
            assertEquals(e.o("arcDeg").d(), a.arcDeg, tol, "$what[$i].arcDeg")
            nearOpt(e.o("periodSec"), a.periodSec, tol, "$what[$i].periodSec")
        }
    }

    @Test
    fun geometrie() {
        val g = load("drone-geometry.json")
        for (c in g.o("toBoat").items()) {
            val ax = c.o("axisRad").d()
            val p = c.o("p").items()
            val q = DroneGeometry.toBoat(Vec2(p[0].d(), p[1].d()), 100.0, 200.0, ax)
            assertEquals(c.o("q").items()[0].d(), q.x, 1e-9, "toBoat.u")
            assertEquals(c.o("q").items()[1].d(), q.y, 1e-9, "toBoat.v")
            val b = DroneGeometry.fromBoat(q, 100.0, 200.0, ax)
            assertEquals(c.o("back").items()[0].d(), b.x, 1e-9, "fromBoat.x")
            assertEquals(c.o("back").items()[1].d(), b.y, 1e-9, "fromBoat.y")
        }
        for (c in g.o("oar").items()) {
            val side = if (c.o("side").i() == 1) OarSide.STARBOARD else OarSide.PORT
            val ax = c.o("axisRad").d()
            val dir = DroneGeometry.oarDirectionImage(c.o("deg").d(), side, ax)
            assertEquals(c.o("dir").items()[0].d(), dir.x, 1e-9, "oarDir.x")
            assertEquals(c.o("dir").items()[1].d(), dir.y, 1e-9, "oarDir.y")
            assertEquals(c.o("angle").d(), DroneGeometry.oarAngleDeg(dir, side, ax), 1e-9, "oarAngle")
        }
        for (c in g.o("orient").items()) assertEquals(c.o("out").d(), DroneGeometry.orientAxis(c.o("axis").d(), c.o("hint").d()), 1e-12, "orientAxis")
        for (c in g.o("heading").items()) {
            assertEquals(c.o("deg").d(), DroneGeometry.headingDeg(c.o("axisRad").d()), 1e-9, "headingDeg")
            assertEquals(c.o("wrap").d(), DroneGeometry.wrap180(c.o("axisRad").d() * 200), 1e-9, "wrap180")
        }
    }

    @Test
    fun cycliSynthetisch() {
        val g = load("drone-cycles.json")
        for ((n, c) in g.o("synth").items().withIndex()) {
            val fps = c.o("fps").d()
            val angle = c.o("angle").dArr()
            val times = DoubleArray(angle.size) { it / fps }
            val st = DroneCycles.detectStrokes(times, angle)
            checkStrokes(c.o("strokes"), st, 1e-9, "synth[$n]")
            nearOpt(c.o("spm"), DroneCycles.spmFromStrokes(st), 1e-9, "synth[$n].spm")
            nearOpt(c.o("spmAuto"), DroneCycles.spmAutocorr(angle, fps), 1e-9, "synth[$n].spmAuto")
            // timing t.o.v. een referentie
            val ref = c.o("refStrokes").items().map { e ->
                OarStroke(e.o("tCatch").d(), e.o("tFinish").d(), e.o("catchDeg").d(), e.o("finishDeg").d(), e.o("arcDeg").d(), e.o("periodSec").nullable()?.d())
            }
            val tv = DroneCycles.timingVsStroke(ref, st)
            val exp = c.o("timing").items()
            assertEquals(exp.size, tv.size)
            exp.forEachIndexed { i, e ->
                nearOpt(e.o("catchMs"), tv[i].catchMs, 1e-6, "synth[$n].timing[$i].catch")
                nearOpt(e.o("finishMs"), tv[i].finishMs, 1e-6, "synth[$n].timing[$i].finish")
            }
        }
    }

    @Test
    fun cycliEchteClips() {
        val g = load("drone-cycles.json")
        for (c in g.o("clips").items()) {
            val id = c.o("id").jsonPrimitive()
            val fps = c.o("fps").d()
            val oars = c.o("oars").items()
            val port = oars.first { it.o("side").i() == -1 }.o("angle").dArr()
            val star = oars.first { it.o("side").i() == 1 }.o("angle").dArr()
            val n = port.size
            val times = DoubleArray(n) { it / fps }
            val comb = DoubleArray(n) { i -> if (!port[i].isNaN() && !star[i].isNaN()) (port[i] + star[i]) / 2 else if (!port[i].isNaN()) port[i] else star[i] }
            val e = c.o("expected")
            val st = DroneCycles.detectStrokes(times, comb)
            checkStrokes(e.o("strokes"), st, 1e-9, "clip $id")
            checkStrokes(e.o("portStrokes"), DroneCycles.detectStrokes(times, port), 1e-9, "clip $id port")
            val spm = DroneCycles.spmFromStrokes(st)
            val spmAuto = DroneCycles.spmAutocorr(comb, fps)
            nearOpt(e.o("spm"), spm, 1e-9, "clip $id spm")
            nearOpt(e.o("spmAuto"), spmAuto, 1e-9, "clip $id spmAuto")
            val sym = DroneCycles.symmetryRmsDeg(port, star)
            val es = e.o("symmetry")
            assertNotNull(sym)
            assertEquals(es.o("rms").d(), sym!!.rms, 1e-9, "clip $id sym.rms")
            assertEquals(es.o("meanDiff").d(), sym.meanDiff, 1e-9, "clip $id sym.mean")
            val hd = c.o("headingDeg").dArr()
            val h = DroneCycles.headingStats(times, hd)
            assertNotNull(h)
            val eh = e.o("heading")
            assertEquals(eh.o("sdDeg").d(), h!!.sdDeg, 1e-9, "clip $id heading.sd")
            assertEquals(eh.o("p2pDeg").d(), h.p2pDeg, 1e-9, "clip $id heading.p2p")
            assertEquals(eh.o("maxRateDegS").d(), h.maxRateDegS, 1e-9, "clip $id heading.rate")
            val coverage = (port.count { !it.isNaN() } + star.count { !it.isNaN() }).toDouble() / (2.0 * n)
            assertEquals(e.o("coverage").d(), coverage, 1e-12, "clip $id coverage")
            val pre = DronePrecheck.assess(PrecheckInput(c.o("pxPerM").d(), c.o("validShare").d(), coverage, 1, sym, spm, spmAuto, st.size))
            val ep = e.o("precheck")
            assertEquals(ep.o("level").jsonPrimitive().uppercase(), pre.level.name, "clip $id precheck")
            assertEquals(ep.o("reasons").items().map { it.jsonPrimitive() }, pre.reasons, "clip $id precheck reasons")
            // samenvatting van de gebruiksklare clips: 06, 02, 03, 11 zijn 'ok', 09 (schaduw) is 'onzeker'
            val expectOk = id in setOf("06", "02", "03", "11")
            assertEquals(if (expectOk) PrecheckLevel.OK else PrecheckLevel.ONZEKER, pre.level, "clip $id precheck-uitkomst")
            assertTrue(st.size >= 4, "clip $id: halen")
        }
    }

    @Test
    fun voorcontroleGevallen() {
        for (c in load("drone-cycles.json").o("precheck").items()) {
            val i = c.o("input")
            val sym = i.o("symmetry").nullable()?.let { Symmetry(it.o("rms").d(), it.o("meanDiff").d(), it.o("n").i()) }
            val pre = DronePrecheck.assess(
                PrecheckInput(i.o("pxPerM").d(), i.o("validShare").d(), i.o("coverage").d(), i.o("seats").i(), sym, i.o("spm").nullable()?.d(), i.o("spmAuto").nullable()?.d(), i.o("strokes").i()),
            )
            val e = c.o("expected")
            assertEquals(e.o("level").jsonPrimitive().uppercase(), pre.level.name)
            assertEquals(e.o("reasons").items().map { it.jsonPrimitive() }, pre.reasons)
        }
    }

    private fun JsonElement.jsonPrimitive(): String = (this as JsonPrimitive).content

    private fun gunzip(bytes: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPInputStream(bytes.inputStream()).use { it.copyTo(out) }
        return out.toByteArray()
    }

    private fun poseOf(e: JsonElement) = BoatPose(
        e.o("cx").d(), e.o("cy").d(), e.o("axisRad").d(), e.o("lengthPx").d(), e.o("widthPx").d(), e.o("quality").d(), e.o("contrast").d(),
    )

    private fun checkPose(exp: JsonElement, act: BoatPose?, what: String) {
        if (exp is JsonNull) { assertNull(act, what); return }
        assertNotNull(act, what)
        val e = poseOf(exp)
        assertEquals(e.cx, act!!.cx, 1e-6, "$what.cx")
        assertEquals(e.cy, act.cy, 1e-6, "$what.cy")
        assertEquals(e.axisRad, act.axisRad, 1e-9, "$what.axis")
        assertEquals(e.lengthPx, act.lengthPx, 1e-6, "$what.length")
        assertEquals(e.widthPx, act.widthPx, 1e-6, "$what.width")
        assertEquals(e.quality, act.quality, 1e-9, "$what.quality")
        assertEquals(e.contrast, act.contrast, 1e-4, "$what.contrast")
    }

    @Test
    fun rompEnLijnscoreOpEchteFrames() {
        val g = load("drone-oars.json")
        for (c in g.o("cases").items()) {
            val id = c.o("id").jsonPrimitive()
            val raw = DroneGoldenTest::class.java.getResourceAsStream("/golden/" + c.o("file").jsonPrimitive())!!.use { gunzip(it.readBytes()) }
            val f = GrayFrame(c.o("w").i(), c.o("h").i(), raw)
            val fresh = DroneHull.detect(f, null)
            checkPose(c.o("fresh"), fresh, "$id fresh")
            val hinted = DroneHull.detect(f, fresh?.let { Vec2(it.cx, it.cy) })
            checkPose(c.o("hinted"), hinted, "$id hinted")
            val pose = poseOf(c.o("pose"))
            val sigma = c.o("sigma").d()
            for (o in c.o("oars").items()) {
                val side = if (o.o("side").i() == 1) OarSide.STARBOARD else OarSide.PORT
                val pv = o.o("pivot").items()
                val spec = OarSpec(0, side, Vec2(pv[0].d(), pv[1].d()))
                val b0 = FloatArray(DroneOars.N_BINS)
                DroneOars.scoreOarFrame(f, pose, spec, sigma, b0)
                val e0 = o.o("bins").fArr()
                for (k in b0.indices) assertEquals(e0[k].toDouble(), b0[k].toDouble(), 1e-3 * (1 + abs(e0[k].toDouble())), "$id ${side.name} bins[$k]")
                val argExp = o.o("argBins").i()
                var arg = 0
                for (k in 1 until b0.size) if (b0[k] > b0[arg]) arg = k
                assertEquals(argExp.toDouble(), (DroneOars.ANGLE_MIN + arg).toDouble(), 0.5, "$id ${side.name} argmax")
                // met zijdelingse verschuivingen (de lab-golden gebruikt TRACK_OFFSETS)
                val b1 = FloatArray(DroneOars.N_BINS)
                val bl = FloatArray(DroneOars.N_BINS)
                DroneOars.scoreOarFrame(f, pose, spec, sigma, b1, bl, DroneOars.TRACK_OFFSETS)
                val e1 = o.o("binsTrack").fArr()
                for (k in b1.indices) assertEquals(e1[k].toDouble(), b1[k].toDouble(), 1e-3 * (1 + abs(e1[k].toDouble())), "$id ${side.name} binsTrack[$k]")
                val ebl = o.o("blade").fArr()
                for (k in bl.indices) assertEquals(ebl[k].toDouble(), bl[k].toDouble(), 1e-3 * (1 + abs(ebl[k].toDouble())), "$id ${side.name} blade[$k]")
                val z = DroneOars.zscore(b1)
                val ez = o.o("z").fArr()
                for (k in z.indices) assertEquals(ez[k].toDouble(), z[k].toDouble(), 1e-3 * (1 + abs(ez[k].toDouble())), "$id ${side.name} z[$k]")
            }
        }
    }

    @Test
    fun viterbiZscoreMediaan() {
        val g = load("drone-oars.json")
        val v = g.o("viterbi")
        val unary = v.o("unary").items().map { it.fArr() }
        val maxStep = v.o("maxStep").dArr()
        val (path, z) = DroneOars.viterbi(unary, maxStep, v.o("lambda").d())
        val ep = v.o("path").items().map { it.i() }
        assertEquals(ep, path.toList(), "viterbi pad")
        val ez = v.o("z").dArr()
        for (k in z.indices) assertEquals(ez[k], z[k], 1e-4, "viterbi z[$k]")
        val zs = g.o("zscore")
        val out = DroneOars.zscore(zs.o("input").fArr())
        val eo = zs.o("out").fArr()
        for (k in out.indices) assertEquals(eo[k].toDouble(), out[k].toDouble(), 1e-4, "zscore[$k]")
        val med = DroneOars.medianPerBin(unary)
        val em = g.o("medianPerBin").fArr()
        for (k in med.indices) assertEquals(em[k], med[k], 0f, "medianPerBin[$k]")
    }

    // ---- eigen toetsen (zonder golden): conventies en gedrag

    @Test
    fun riemhoekConventie() {
        val axis = -Math.PI / 2 // boeg omhoog
        assertEquals(0.0, DroneGeometry.oarAngleDeg(Vec2(1.0, 0.0), OarSide.STARBOARD, axis), 1e-9)
        assertEquals(45.0, DroneGeometry.oarAngleDeg(Vec2(1.0, 1.0), OarSide.STARBOARD, axis), 1e-9)
        assertEquals(-45.0, DroneGeometry.oarAngleDeg(Vec2(1.0, -1.0), OarSide.STARBOARD, axis), 1e-9)
        assertEquals(45.0, DroneGeometry.oarAngleDeg(Vec2(-1.0, 1.0), OarSide.PORT, axis), 1e-9)
        assertEquals(-45.0, DroneGeometry.oarAngleDeg(Vec2(-1.0, -1.0), OarSide.PORT, axis), 1e-9)
    }

    private fun series(spm: Double, fps: Int, secs: Int, shiftSec: Double = 0.0): Pair<DoubleArray, DoubleArray> {
        val period = 60 / spm
        val n = secs * fps
        val times = DoubleArray(n) { it.toDouble() / fps }
        val ang = DoubleArray(n) { i ->
            val t = times[i]
            val ph = (((t - shiftSec) % period) + period) % period / period
            -60 + 95 * (0.5 - 0.5 * cos(Math.PI * 2 * ph))
        }
        return Pair(times, ang)
    }

    @Test
    fun slagenSchoneReeksEnTimingTovSlag() {
        val (t, a) = series(24.0, 60, 30)
        val st = DroneCycles.detectStrokes(t, a)
        assertTrue(st.size >= 10)
        for (s in st) { assertEquals(-60.0, s.catchDeg, 0.5); assertEquals(35.0, s.finishDeg, 0.5); assertEquals(95.0, s.arcDeg, 1.0) }
        assertEquals(24.0, DroneCycles.spmFromStrokes(st)!!, 0.1)
        val (_, b) = series(24.0, 60, 30, 0.08)
        val seat = DroneCycles.detectStrokes(t, b)
        val c = DroneCycles.timingVsStroke(st, seat).mapNotNull { it.catchMs }
        assertTrue(c.size > 8)
        assertEquals(80.0, c.average(), 10.0)
    }
}

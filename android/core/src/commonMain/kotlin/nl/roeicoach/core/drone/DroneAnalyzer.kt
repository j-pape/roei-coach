// Corresponds to lab/src/drone/analyze.ts: drone mode pipeline (EXPERIMENTAL, only reliable for a single scull).
// track hull -> calibrate rig -> track oar angle per oarlock -> strokes, SPM, symmetry, heading, pre-check.
// Two passes over the frames (frames are not all kept): pass 1 = hull + sample for the calibration, pass 2 = oar scores.
package nl.roeicoach.core.drone

import nl.roeicoach.core.roundHalfUp
import nl.roeicoach.core.drone.DroneCycles.fillGaps
import nl.roeicoach.core.drone.DroneCycles.median
import nl.roeicoach.core.drone.DroneCycles.smoothSig
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

class DroneAnalyzer(
    private val config: DroneConfig,
    /** Initial position of the boat (tap by the coach) in pixels; null = image centre. */
    private val hint: Vec2? = null,
    /** Direction towards the bow in the image (rad); default up. */
    private val bowHintRad: Double = -PI / 2,
    private val hullStride: Int? = null,
    private val onProgress: ((String) -> Unit)? = null,
) {
    class Sample(val f: GrayFrame, val pose: BoatPose, val s: Double)

    companion object {
        const val Z_OK = 2.0
        const val PU_RATIO_MIN = 0.78
        const val PU_RATIO_MAX = 0.95
        private fun jsRound(x: Double) = floor(x + 0.5)
        private fun nz(x: Double) = if (x.isNaN()) 0.0 else x

        private fun smoothSeries(v: DoubleArray, k: Int): DoubleArray = DoubleArray(v.size) { i ->
            val w = ArrayList<Double>()
            for (j in max(0, i - k)..min(v.size - 1, i + k)) if (!v[j].isNaN()) w.add(v[j])
            if (w.isEmpty()) Double.NaN else median(w)!!
        }

        /** Poses per frame: detection on stride, orient towards the bow, median + mean, interpolation to every frame; plus validity per frame. */
        fun smoothPoses(raw: List<BoatPose?>, stride: Int, fps: Double, bowHint: Double): Pair<List<BoatPose>, BooleanArray> {
            val n = raw.size
            val idx = (0 until n step stride).toList()
            fun col(sel: (BoatPose) -> Double) = DoubleArray(idx.size) { j -> raw[idx[j]]?.let(sel) ?: Double.NaN }
            val cx = col { it.cx }
            val cy = col { it.cy }
            val ax = col { cos(DroneGeometry.orientAxis(it.axisRad, bowHint)) }
            val ay = col { sin(DroneGeometry.orientAxis(it.axisRad, bowHint)) }
            val ln = col { it.lengthPx }
            val wd = col { it.widthPx }
            val q = col { it.quality }
            val ct = col { it.contrast }
            val t = DoubleArray(idx.size) { idx[it] / fps }
            fun sm(v: DoubleArray) = fillGaps(t, smoothSig(t, smoothSeries(v, 2), 0.4), 3.0)
            val scx = sm(cx); val scy = sm(cy); val sax = sm(ax); val say = sm(ay)
            val sln = sm(ln); val swd = sm(wd); val sq = sm(q); val sct = sm(ct)
            val cMed = median(ct.filter { !it.isNaN() }) ?: 0.0
            val lMed = median(ln.filter { !it.isNaN() }) ?: 1.0
            val ok0 = BooleanArray(idx.size) { j ->
                val p = raw[idx[j]]
                when {
                    p == null -> false
                    p.contrast < 0.55 * cMed || p.quality < 0.05 -> false
                    p.lengthPx < 0.4 * lMed || p.lengthPx > 2.5 * lMed -> false
                    hypot(p.cx - nz(scx[j]), p.cy - nz(scy[j])) > 0.4 * p.lengthPx -> false
                    abs(p.lengthPx / nz(sln[j]) - 1) > 0.4 -> false
                    else -> true
                }
            }
            val ok = BooleanArray(ok0.size) { j ->
                var c = 0
                var m = 0
                for (k in max(0, j - 2)..min(ok0.size - 1, j + 2)) { m++; if (ok0[k]) c++ }
                c * 2 > m
            }
            fun lerp(a: DoubleArray, u: Double): Double {
                val j = min(a.size - 1, floor(u).toInt())
                val j2 = min(a.size - 1, j + 1)
                val f = u - j
                val x = if (!a[j].isNaN()) a[j] else if (!a[j2].isNaN()) a[j2] else 0.0
                val y = if (!a[j2].isNaN()) a[j2] else if (!a[j].isNaN()) a[j] else 0.0
                return x + (y - x) * f
            }
            val out = ArrayList<BoatPose>(n)
            val valid = BooleanArray(n)
            for (i in 0 until n) {
                val u = i.toDouble() / stride
                val vx = lerp(sax, u)
                val vy = lerp(say, u)
                out.add(BoatPose(lerp(scx, u), lerp(scy, u), atan2(vy, vx), lerp(sln, u), lerp(swd, u), lerp(sq, u), lerp(sct, u)))
                valid[i] = ok[min(ok.size - 1, jsRound(u).toInt())]
            }
            return Pair(out, valid)
        }

        private fun objective(samples: List<Sample>, m: RigModel): Double {
            var tot = 0.0
            var n = 0
            val nOars = DroneOars.rigOars(m).size
            for (k in 0 until nOars) {
                val all = samples.map { s ->
                    val b = FloatArray(DroneOars.N_BINS)
                    DroneOars.scoreOarFrame(s.f, s.pose, DroneOars.rigOars(m, s.s)[k], m.sigma * s.s, b)
                    b
                }
                val med = DroneOars.medianPerBin(all)
                for (b in all) {
                    var mx = 0.0
                    var i = 0
                    while (i < DroneOars.N_BINS) { mx = max(mx, (b[i] - med[i]).toDouble()); i += 2 }
                    tot += mx; n++
                }
            }
            return if (n > 0) tot / n else 0.0
        }

        /** Calibrate rig: scale, oarlock distance and position along the hull maximise the line score after subtracting the time median per angle. */
        fun calibrateRig(samples: List<Sample>, cfg: DroneConfig, hullLenPx: Double): Pair<RigModel, Double> {
            fun mk(sigma: Double, v0: Double, pitch: Double, bow: OarSide) = RigModel(sigma, cfg.seats, cfg.rig, v0, pitch, 0.85 * sigma, 0.85 * sigma, bow)
            val sigma0 = hullLenPx / cfg.hullLengthM
            var best: RigModel? = null
            var bestO = 0.0
            val few = samples.filterIndexed { i, _ -> i % 3 == 0 }
            for (fs in doubleArrayOf(0.8, 1.0, 1.25, 1.55, 1.9, 2.4, 3.0)) {
                val sigma = sigma0 * fs
                val pitches = if (cfg.seats > 1) listOf(0.85 * sigma, 1.0 * sigma, 1.15 * sigma) else listOf(sigma)
                val v0s = ArrayList<Double>()
                if (cfg.seats == 1) for (k in -4..4) v0s.add(k * 0.2 * sigma) else for (k in -6..6) v0s.add(k * 0.8 * sigma)
                val bows = if (cfg.rig == Rig.SWEEP) listOf(OarSide.STARBOARD, OarSide.PORT) else listOf(OarSide.STARBOARD)
                for (pitch in pitches) for (v0 in v0s) for (bow in bows) {
                    val m = mk(sigma, v0, pitch, bow)
                    val o = objective(few, m)
                    if (best == null || o > bestO) { best = m; bestO = o }
                }
            }
            var m = best!!
            var cur = objective(samples, m)
            // in a single scull the oarlock is about 0.85 m from the centre line: ratio oarlock distance/scale within 0.78 to 0.95 (without a bound the optimum is flat)
            fun ratioOk(c: RigModel) = c.puStarboard / c.sigma in PU_RATIO_MIN..PU_RATIO_MAX && c.puPort / c.sigma in PU_RATIO_MIN..PU_RATIO_MAX
            fun tryM(c: RigModel) {
                if (!ratioOk(c)) return
                val o = objective(samples, c)
                if (o > cur) { cur = o; m = c }
            }
            for (round in 0 until 4) {
                val s = 0.5.pow(round)
                val sg = m.sigma
                for (d in intArrayOf(-1, 1)) {
                    val g = 1 + 0.1 * s * d
                    tryM(m.copy(sigma = sg * g, puStarboard = m.puStarboard * g, puPort = m.puPort * g, v0 = m.v0 * g, pitch = m.pitch * g))
                }
                for (d in intArrayOf(-1, 1)) tryM(m.copy(v0 = m.v0 + d * 0.25 * m.sigma * s))
                if (cfg.seats > 1) for (d in intArrayOf(-1, 1)) tryM(m.copy(pitch = m.pitch * (1 + 0.08 * s * d), v0 = m.v0))
                for (d in intArrayOf(-1, 1)) tryM(m.copy(puStarboard = m.puStarboard + d * 0.12 * m.sigma * s))
                for (d in intArrayOf(-1, 1)) tryM(m.copy(puPort = m.puPort + d * 0.12 * m.sigma * s))
            }
            return Pair(m, cur)
        }
    }

    /**
     * Analyse a video. `frames` must deliver the same frames again on each call (pass 1 and 2), one per time step, each as its own GrayFrame object.
     * For a push decoder (such as MediaCodec in the app): use [newRun] and call pass1/endPass1/pass2/finish yourself.
     */
    fun analyze(fps: Double, frames: () -> Sequence<GrayFrame>): DroneResult {
        val run = newRun(fps)
        for (f in frames()) run.pass1(f)
        run.endPass1()
        for (f in frames()) run.pass2(f)
        return run.finish()
    }

    /** An analysis in two passes with frames that arrive one by one (push). Order: pass1* , endPass1, pass2* (the same frames), finish. */
    fun newRun(fps: Double): Run = Run(fps)

    inner class Run(private val fps: Double) {
        private val stride = hullStride ?: max(1, jsRound(fps / 15).toInt())
        private val warnings = ArrayList<String>()
        private val raw = ArrayList<BoatPose?>()
        private val sampleFrames = LinkedHashMap<Int, GrayFrame>()
        private var prev: Vec2? = hint
        private var n = 0
        private val sampleEvery = max(1, jsRound(fps * 0.35).toInt())
        private lateinit var poses: List<BoatPose>
        private lateinit var valid: BooleanArray
        private var hullLen = 100.0
        private var validShare = 0.0
        private lateinit var rig: RigModel
        private lateinit var unary: List<ArrayList<FloatArray>>
        private lateinit var blades: List<ArrayList<FloatArray>>
        private val bins = FloatArray(DroneOars.N_BINS)
        private val bl = FloatArray(DroneOars.N_BINS)
        private var m = 0

        private fun scaleOf(i: Int) = max(0.3, min(3.0, poses[i].lengthPx / hullLen))

        /** Pass 1: track the hull (every `stride`-th frame) and keep a sample for the calibration. */
        fun pass1(f: GrayFrame) {
            if (n % stride == 0) {
                val p = DroneHull.detect(f, prev)
                raw.add(p)
                if (p != null && p.quality > 0.05) prev = Vec2(p.cx, p.cy)
            } else {
                raw.add(null)
            }
            if (n % sampleEvery == 0 && sampleFrames.size < 90 && n % stride == 0) sampleFrames[n] = f
            n++
        }

        /** After pass 1: smooth poses, calibrate rig. */
        fun endPass1() {
            if (n < 10) throw IllegalArgumentException("te weinig frames")
            val detected = raw.count { it != null }
            if (detected < (n.toDouble() / stride) * 0.5) warnings.add("romp op minder dan de helft van de beelden gevonden")
            val (p, v) = smoothPoses(raw, stride, fps, bowHintRad)
            poses = p; valid = v
            hullLen = median(raw.filterNotNull().map { it.lengthPx }) ?: 100.0
            validShare = valid.count { it }.toDouble() / valid.size
            if (validShare < 0.6) warnings.add("romp slechts op ${roundHalfUp(validShare * 100)}% van de beelden betrouwbaar")
            onProgress?.invoke("romp $detected detecties, lengte ${hullLen.toInt()} px, geldig ${roundHalfUp(validShare * 100)}%")
            val samples = sampleFrames.keys.sorted().filter { valid[it] }.map { Sample(sampleFrames[it]!!, poses[it], scaleOf(it)) }
            if (samples.size < 8) throw IllegalArgumentException("romp te weinig gevonden voor kalibratie")
            val (r, obj) = calibrateRig(samples, config, hullLen)
            rig = r
            onProgress?.invoke("rig: sigma ${rig.sigma} px/m, doel $obj")
            sampleFrames.clear()
            val nOars = DroneOars.rigOars(rig).size
            unary = List(nOars) { ArrayList<FloatArray>() }
            blades = List(nOars) { ArrayList<FloatArray>() }
        }

        /** Pass 2: oar scores per frame (the same frames as pass 1, in the same order). */
        fun pass2(f: GrayFrame) {
            if (m >= poses.size) return
            val pose = poses[m]
            val sc = scaleOf(m)
            val specs = DroneOars.rigOars(rig, sc)
            for (k in specs.indices) {
                if (valid[m]) {
                    DroneOars.scoreOarFrame(f, pose, specs[k], rig.sigma * sc, bins, bl, DroneOars.TRACK_OFFSETS)
                } else {
                    bins.fill(0f); bl.fill(0f)
                }
                unary[k].add(bins.copyOf())
                blades[k].add(bl.copyOf())
            }
            m++
        }

        /** After pass 2: tracking (Viterbi), strokes, summary and pre-check. */
        fun finish(): DroneResult {
            val nOars = unary.size
            val validM = valid.copyOf(m)
            val specs0 = DroneOars.rigOars(rig)
            val z = List(nOars) { k ->
                val med = DroneOars.medianPerBin(unary[k].filterIndexed { i, _ -> validM[i] })
                unary[k].mapIndexed { i, b ->
                    val r = FloatArray(DroneOars.N_BINS)
                    if (validM[i]) for (j in 0 until DroneOars.N_BINS) r[j] = b[j] - med[j]
                    DroneOars.zscore(r)
                }
            }
            val times = DoubleArray(m) { it / fps }
            val maxStep = DoubleArray(m) { 280.0 / fps }
            val oars = specs0.mapIndexed { k, sp ->
                val (path, zz) = DroneOars.viterbi(z[k], maxStep, 2.0)
                val angle = DoubleArray(m) { i -> if (validM[i] && zz[i] >= Z_OK) (DroneOars.ANGLE_MIN + path[i]).toDouble() else Double.NaN }
                val blade = DoubleArray(m) { i -> blades[k][i][path[i]].toDouble() }
                OarTrack(sp.seat, sp.side, sp.pivot.x, sp.pivot.y, angle, zz, blade, DroneCycles.detectStrokes(times, angle))
            }
            return summarize(fps, times, rig, hullLen, poses.subList(0, m), validM, oars, warnings, validShare, ::scaleOf)
        }
    }

    /** Everything after tracking: strokes per seat, synchronisation, heading, pre-check. Can be called separately with angle series from an earlier measurement. */
    fun summarize(
        fps: Double, times: DoubleArray, rig: RigModel, hullLen: Double, poses: List<BoatPose>, valid: BooleanArray, oars: List<OarTrack>,
        warnings: List<String>, validShare: Double, scaleOf: (Int) -> Double,
    ): DroneResult {
        val m = times.size
        val seatStrokes = ArrayList<List<OarStroke>>()
        val symmetry = ArrayList<Symmetry?>()
        val seatSeries = ArrayList<DoubleArray>()
        for (s in 0 until config.seats) {
            val mine = oars.filter { it.seat == s }
            if (config.rig == Rig.SCULL && mine.size == 2) {
                val a = mine[0].angleDeg
                val b = mine[1].angleDeg
                val comb = DoubleArray(m) { i -> if (!a[i].isNaN() && !b[i].isNaN()) (a[i] + b[i]) / 2 else if (!a[i].isNaN()) a[i] else b[i] }
                seatSeries.add(comb)
                seatStrokes.add(DroneCycles.detectStrokes(times, comb))
                symmetry.add(DroneCycles.symmetryRmsDeg(a, b))
            } else {
                seatSeries.add(mine[0].angleDeg); seatStrokes.add(mine[0].strokes); symmetry.add(null)
            }
        }
        val strokeSeat = config.seats - 1
        val ref = seatStrokes[strokeSeat]
        val seats = seatStrokes.mapIndexed { s, st ->
            val tv = DroneCycles.timingVsStroke(ref, st)
            val c = tv.mapNotNull { it.catchMs }
            val fi = tv.mapNotNull { it.finishMs }
            val cm = DroneCycles.meanSd(c)
            val fm = DroneCycles.meanSd(fi)
            SeatSummary(
                s, st.size, DroneCycles.meanSd(st.map { it.catchDeg }), DroneCycles.meanSd(st.map { it.finishDeg }), DroneCycles.meanSd(st.map { it.arcDeg }),
                cm?.let { LagStat(it.mean, it.sd, c.size) }, fm?.let { LagStat(it.mean, it.sd, fi.size) },
            )
        }
        val hdU = DoubleArray(m) { Double.NaN }
        var lastH = Double.NaN
        for (i in 0 until m) {
            if (!valid[i]) continue
            val h = DroneGeometry.headingDeg(poses[i].axisRad)
            val u = if (lastH.isNaN()) h else lastH + DroneGeometry.wrap180(h - (lastH % 360))
            lastH = u; hdU[i] = u
        }
        val spm = DroneCycles.spmFromStrokes(ref)
        val spmAuto = DroneCycles.spmAutocorr(seatSeries[strokeSeat], fps)
        val coverage = oars.map { it.coverage }.average()
        val scales = DoubleArray(m) { scaleOf(it) }.sortedArray()
        val pxPerM = rig.sigma * scales[scales.size shr 1]
        val precheck = DronePrecheck.assess(PrecheckInput(pxPerM, validShare, coverage, config.seats, symmetry.firstOrNull(), spm, spmAuto, ref.size))
        return DroneResult(
            fps, times, rig, hullLen, poses, valid, hdU, oars, spm, spmAuto, seats, DroneCycles.headingStats(times, hdU), symmetry, warnings, precheck,
        )
    }
}

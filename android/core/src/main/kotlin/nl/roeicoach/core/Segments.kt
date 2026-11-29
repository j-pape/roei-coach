// Correspondeert met lab/src/analysis/segments.ts
// Bijdrage van benen, rug en armen aan de handvatsnelheid tijdens de drive (proxy, geen kracht).
package nl.roeicoach.core

import kotlin.math.abs
import kotlin.math.max

enum class SegmentReference(val id: String) { Foot("foot"), HipMean("hipMean") }

data class SegmentParams(
    /** Gauss (s) op de relatieve posities voor het differentiëren. */
    val smoothingSigmaSec: Double = 0.06,
    /** Zware Gauss (s) op het voetpunt: de voetenplank staat vast in de boot, dus alleen de langzame beweging van boot en camera blijft over. */
    val footSigmaSec: Double = 0.5,
    /** Referentie voor de boot: 'foot' = zwaar gladgestreken voetpunt, 'hipMean' = de heup gemiddeld over een haal. */
    val reference: SegmentReference = SegmentReference.HipMean,
    /** Venster (±s) voor het voetanker (mediaan van zekere enkels in bootcoördinaten) bij het hull-bootkader. */
    val anchorWindowSec: Double = 4.0,
    /** Venster (s) voor het gemiddelde bij 'hipMean': ongeveer een haalperiode. */
    val boatWindowSec: Double = 2.4,
    /** Pols-poort (zie Gates.kt): sprong t.o.v. buurframes en pols onder de kniehoogte, in romplengtes. */
    val wristJumpTorsos: Double = 0.5,
    val wristBelowKneeTorsos: Double = 0.15,
    /** Pols via de onderarmtoets in plaats van de knieregel, en terugval op elleboog + onderarm. */
    val wristForearm: Boolean = true,
    /** Gaten tot zoveel seconden worden lineair overbrugd. */
    val maxGapSec: Double = 0.3,
    /** Aantal punten per drive (0..100%). */
    val points: Int = 101,
    /** Minimaal aandeel geldige samples in een drive voor een geldige curve. */
    val minCoverage: Double = 0.7,
    /** Gemiddelde over de laatste zoveel halen (ghost). */
    val averageStrokes: Int = 5,
    /** Een piek telt pas mee boven dit aandeel van de maximale handvatsnelheid. */
    val peakMinFraction: Double = 0.1,
)

val DEFAULT_SEGMENT_PARAMS = SegmentParams()

enum class SegmentName(val id: String) { Legs("legs"), Trunk("trunk"), Arms("arms") }

val SEGMENTS: List<SegmentName> = SegmentName.entries

/** Snelheden in torso-lengtes per seconde; positief = langs de bootas in de richting van de drive. */
class SegmentSeries(
    val times: List<Double>,
    val legs: List<Double?>,
    val trunk: List<Double?>,
    val arms: List<Double?>,
    /** legs + trunk + arms (handvat t.o.v. de voetenplank); null als een segment ontbreekt. */
    val handle: List<Double?>,
    val torsoPx: Double,
    /** Per frame: de pols is afgeleid uit elleboog + onderarm (niet gemeten). */
    val armsDerived: List<Boolean>,
)

private fun fillAndSmooth(samples: List<Sample>, times: List<Double>, maxGap: Double, sigma: Double): List<Double?> {
    // lineaire overbrugging van korte gaten op het frameraster, dan Gauss
    val out = arrayOfNulls<Double>(times.size)
    if (samples.size < 3) return out.toList()
    val filled = ArrayList<Sample>()
    var j = 0
    for (i in times.indices) {
        val t = times[i]
        while (j + 1 < samples.size && samples[j + 1].t <= t + 1e-9) j++
        val a = samples[j]
        val b = samples[minOf(j + 1, samples.size - 1)]
        if (abs(a.t - t) < 1e-9) filled.add(Sample(t, a.v))
        else if (a.t < t && b.t > t && b.t - a.t <= maxGap) filled.add(Sample(t, a.v + ((b.v - a.v) * (t - a.t)) / (b.t - a.t)))
    }
    if (filled.size < 3) return out.toList()
    val sm = gaussSmooth(filled, sigma)
    val at = HashMap<Double, Double>()
    for (s in sm) at[s.t] = s.v
    times.forEachIndexed { i, t -> at[t]?.let { out[i] = it } }
    return out.toList()
}

/** Centrale differentie op het frameraster; null als een buur ontbreekt of te ver weg ligt. */
private fun derivative(times: List<Double>, v: List<Double?>, maxStep: Double): List<Double?> =
    v.indices.map { i ->
        val a = v.getOrNull(i - 1)
        val b = v.getOrNull(i + 1)
        if (a == null || b == null) null
        else {
            val dt = times[i + 1] - times[i - 1]
            if (dt > 0 && dt <= 2 * maxStep) (b - a) / dt else null
        }
    }

fun segmentSeries(
    frames: List<Frame>,
    personIndex: Int,
    side: Side,
    direction: Direction,
    width: Double,
    height: Double,
    minVisibility: Double,
    p: SegmentParams = DEFAULT_SEGMENT_PARAMS,
    /** Bootkader; met een hull-kader wordt de benenterm `hip - boot - anker` in bootcoördinaten, anders de referentie uit `p.reference`. */
    boat: BoatFrame? = null,
): SegmentSeries {
    val useBoat = boat?.source == BoatKind.Hull
    val idx = sideIndices(side)
    val times = frames.map { it.timeSec }
    val n = frames.size
    val footS = ArrayList<Sample>()
    val legsS = ArrayList<Sample>()
    val trunkS = ArrayList<Sample>()
    val armsS = ArrayList<Sample>()
    val torsos = ArrayList<Double>()
    // polsspoor: gemeten (jump- en onderarmtoets) met terugval op elleboog + onderarmlengte, bron per frame
    val wrist = wristTrack(
        frames, personIndex, side, width, height, minVisibility,
        DEFAULT_WRIST_GATE.copy(wristJumpTorsos = p.wristJumpTorsos, wristBelowKneeTorsos = p.wristBelowKneeTorsos, forearmCheck = p.wristForearm),
    )
    val ankleBX = arrayOfNulls<Double>(n)
    val hipX = arrayOfNulls<Double>(n)
    val shX = arrayOfNulls<Double>(n)
    val wrX = arrayOfNulls<Double>(n)
    val armsDerived = BooleanArray(n)
    frames.forEachIndexed { i, f ->
        val pose = f.persons.getOrNull(personIndex)?.smoothed ?: return@forEachIndexed
        fun pt(k: Int): Pt? = if (pose[k].v >= minVisibility) Pt(pose[k].x * width, pose[k].y * height) else null
        val sh = pt(idx.shoulder)
        val hp = pt(idx.hip)
        val foot = pt(idx.ankle) ?: pt(idx.heel) ?: pt(idx.footIndex)
        val wr = wrist.pos[i]
        val torso = if (sh != null && hp != null) dist(sh, hp) else 0.0
        if (torso > 1e-6) torsos.add(torso)
        if (foot != null) footS.add(Sample(f.timeSec, foot.x))
        if (useBoat) { val an = pt(idx.ankle); if (an != null) ankleBX[i] = an.x - boat!!.offset[i].x }
        if (hp != null) hipX[i] = hp.x
        if (sh != null) shX[i] = sh.x
        if (wr != null && torso > 1e-6) { wrX[i] = wr.x; if (wrist.source[i] == WristSource.Forearm) armsDerived[i] = true }
    }
    val torsoPx = if (torsos.isNotEmpty()) upperMedian(torsos) else 1.0
    // bootreferentie: zware laagdoorlaat op het voetpunt (of heupgemiddelde over een haal), naar het frameraster geïnterpoleerd
    var refSamples: List<Sample> = footS
    if (!useBoat && p.reference == SegmentReference.HipMean) {
        val hs = ArrayList<Sample>()
        for (i in 0 until n) { val h = hipX[i]; if (h != null) hs.add(Sample(times[i], h)) }
        // schuivend gemiddelde over `boatWindowSec` (boxcar): middelt de periodieke beenbeweging weg, de boot- en camerabeweging blijft
        val half = p.boatWindowSec / 2
        refSamples = hs.mapIndexed { k, s ->
            var a = k
            var b = k
            while (a > 0 && hs[a - 1].t >= s.t - half) a--
            while (b + 1 < hs.size && hs[b + 1].t <= s.t + half) b++
            var sum = 0.0
            for (q in a..b) sum += hs[q].v
            Sample(s.t, sum / (b - a + 1))
        }
    }
    val footSm: List<Sample> = if (refSamples.size >= 3) (if (p.reference == SegmentReference.HipMean) refSamples else gaussSmooth(refSamples, p.footSigmaSec)) else emptyList()
    // hull-kader: voetanker = lokale mediaan van zekere enkels in bootcoördinaten (±anchorWindowSec), daarna zwaar gladgestreken
    var anchorBX: List<Double> = emptyList()
    if (useBoat) {
        val idxs = (0 until n).filter { ankleBX[it] != null }
        val gmed = if (idxs.isNotEmpty()) upperMedian(idxs.map { ankleBX[it]!! }) else 0.0
        val raw = ArrayList<Sample>()
        for (i in 0 until n) {
            val w = idxs.filter { abs(times[it] - times[i]) <= p.anchorWindowSec }.map { ankleBX[it]!! }
            raw.add(Sample(times[i], if (w.size >= 5) upperMedian(w) else gmed))
        }
        anchorBX = gaussSmooth(raw, p.footSigmaSec).map { it.v }
    }
    val footAt = fillAndSmooth(footSm, times, p.maxGapSec * 4, 1e-9)
    for (i in 0 until n) {
        val hx = hipX[i]
        val sx = shX[i]
        val wx = wrX[i]
        if (useBoat) {
            if (hx != null) legsS.add(Sample(times[i], hx - boat!!.offset[i].x - (anchorBX.getOrNull(i) ?: 0.0)))
            if (sx != null && hx != null) trunkS.add(Sample(times[i], sx - hx))
            if (wx != null && sx != null) armsS.add(Sample(times[i], wx - sx))
            continue
        }
        val fx = footAt[i] ?: continue
        if (hx != null) legsS.add(Sample(times[i], hx - fx))
        if (sx != null && hx != null) trunkS.add(Sample(times[i], sx - hx))
        if (wx != null && sx != null) armsS.add(Sample(times[i], wx - sx))
    }
    val step = if (n > 1) (times[n - 1] - times[0]) / (n - 1) else 1.0 / 30
    val sign = -direction / torsoPx
    fun vel(samples: List<Sample>): List<Double?> =
        derivative(times, fillAndSmooth(samples, times, p.maxGapSec, p.smoothingSigmaSec), max(step * 3, p.maxGapSec)).map { if (it == null) null else it * sign }
    val legs = vel(legsS)
    val trunk = vel(trunkS)
    val arms = vel(armsS)
    val handle = times.indices.map { i -> val l = legs[i]; val t = trunk[i]; val a = arms[i]; if (l != null && t != null && a != null) l + t + a else null }
    return SegmentSeries(times, legs, trunk, arms, handle, torsoPx, armsDerived.toList())
}

class Drive(val catchSec: Double, val finishSec: Double)

class DriveProfile(
    val strokeIndex: Int,
    val catchSec: Double,
    val finishSec: Double,
    /** Curven op `points` fasepunten (0..100% van de drive); null-waarden ontbreken. */
    val legs: List<Double?>,
    val trunk: List<Double?>,
    val arms: List<Double?>,
    val handle: List<Double?>,
    /** Tijdstip van de piek per segment als % van de drive; null als er geen duidelijke piek is of de curve ontbreekt. */
    val peakPct: Map<SegmentName, Double?>,
    val valid: Boolean,
)

private fun sampleAt(times: List<Double>, v: List<Double?>, t: Double): Double? {
    var lo = 0
    var hi = times.size - 1
    if (hi < 0 || t < times[0] || t > times[hi]) return null
    while (lo < hi) { val m = (lo + hi) shr 1; if (times[m] < t) lo = m + 1 else hi = m }
    val b = lo
    val a = max(0, lo - 1)
    val va = v[a]
    val vb = v[b]
    if (va == null || vb == null) return null
    if (times[b] == times[a]) return vb
    return va + ((vb - va) * (t - times[a])) / (times[b] - times[a])
}

private fun smoothCurve(c: List<Double?>, half: Int = 2): List<Double?> =
    c.indices.map { i ->
        var s = 0.0
        var k = 0
        for (j in max(0, i - half)..minOf(c.size - 1, i + half)) c[j]?.let { s += it; k++ }
        if (k >= half + 1) s / k else null
    }

private fun List<Double?>.nonNull(): List<Double> = filterNotNull()

/** Zet de segmentreeksen om naar profielen per drive. */
fun driveProfiles(series: SegmentSeries, drives: List<Drive>, p: SegmentParams = DEFAULT_SEGMENT_PARAMS): List<DriveProfile> =
    drives.mapIndexed { strokeIndex, d ->
        val pts = p.points
        fun curve(v: List<Double?>): List<Double?> {
            val c = ArrayList<Double?>()
            var ok = 0
            for (k in 0 until pts) {
                val x = sampleAt(series.times, v, d.catchSec + ((d.finishSec - d.catchSec) * k) / (pts - 1))
                c.add(x)
                if (x != null) ok++
            }
            return if (ok.toDouble() / pts >= p.minCoverage) smoothCurve(c) else List(pts) { null }
        }
        val legs = curve(series.legs)
        val trunk = curve(series.trunk)
        val arms = curve(series.arms)
        val handle = legs.indices.map { i -> val l = legs[i]; val t = trunk[i]; val a = arms[i]; if (l != null && t != null && a != null) l + t + a else null }
        val maxHandle = (handle.nonNull() + legs.nonNull() + trunk.nonNull()).fold(0.0) { m, x -> max(m, x) }
        fun peak(c: List<Double?>): Double? {
            var best = -1
            c.forEachIndexed { i, v -> if (v != null && (best < 0 || v > c[best]!!)) best = i }
            return if (best >= 0 && c[best]!! > p.peakMinFraction * maxHandle && maxHandle > 0) (100.0 * best) / (pts - 1) else null
        }
        // benen en rug zijn nodig; ontbreken de armen, dan blijft het profiel geldig zonder armcurve
        val valid = legs.any { it != null } && trunk.any { it != null }
        DriveProfile(strokeIndex, d.catchSec, d.finishSec, legs, trunk, arms, handle, mapOf(SegmentName.Legs to peak(legs), SegmentName.Trunk to peak(trunk), SegmentName.Arms to peak(arms)), valid)
    }

class CurveSet(val legs: List<Double?>, val trunk: List<Double?>, val arms: List<Double?>)

/** Gemiddelde profiel (per fasepunt) van de laatste `n` geldige profielen vóór en inclusief index `upTo`. */
fun averageProfile(profiles: List<DriveProfile>, upTo: Int, n: Int): CurveSet? {
    val use = profiles.take(upTo + 1).filter { it.valid }.takeLast(n)
    if (use.isEmpty()) return null
    fun avg(get: (DriveProfile) -> List<Double?>): List<Double?> =
        get(use[0]).indices.map { i ->
            val v = use.mapNotNull { get(it)[i] }
            if (v.isNotEmpty()) v.fold(0.0) { a, b -> a + b } / v.size else null
        }
    return CurveSet(avg { it.legs }, avg { it.trunk }, avg { it.arms })
}

/** Drives uit een lijst catches en finishes: elke catch met de eerstvolgende finish erna vóór de volgende catch. */
fun drivesFromEvents(catches: List<Double>, finishes: List<Double>, maxDriveSec: Double = 3.0): List<Drive> {
    val cs = catches.sorted()
    val fs = finishes.sorted()
    val out = ArrayList<Drive>()
    cs.forEachIndexed { i, c ->
        val next = cs.getOrNull(i + 1) ?: Double.POSITIVE_INFINITY
        val f = fs.firstOrNull { it > c && it < next }
        if (f != null && f - c <= maxDriveSec) out.add(Drive(c, f))
    }
    return out
}

// ---- volledige slagcyclus: drive (catch -> finish) en recover (finish -> volgende catch) ----

data class Cycle(val catchSec: Double, val finishSec: Double, val nextCatchSec: Double)

/** Cycli uit catches en finishes: elke catch met de finish erna en de volgende catch; samen hoogstens `maxCycleSec`. */
fun cyclesFromEvents(catches: List<Double>, finishes: List<Double>, maxCycleSec: Double = 6.0): List<Cycle> {
    val cs = catches.sorted()
    val fs = finishes.sorted()
    val out = ArrayList<Cycle>()
    for (i in 0 until cs.size - 1) {
        val c = cs[i]
        val n = cs[i + 1]
        val f = fs.firstOrNull { it > c && it < n }
        if (f != null && n - c <= maxCycleSec) out.add(Cycle(c, f, n))
    }
    return out
}

class CycleProfile(
    val strokeIndex: Int,
    val catchSec: Double,
    val finishSec: Double,
    val nextCatchSec: Double,
    /** Aandeel van de cyclus (0..1) waar de finish ligt: de drive-fractie (echte tijdsverhoudingen). */
    val finishFrac: Double,
    /** Curven op `cyclePoints` punten over de hele cyclus (0..100%, echte tijd); null = ontbreekt. */
    val legs: List<Double?>,
    val trunk: List<Double?>,
    val arms: List<Double?>,
    /** Piektijd in de drive: % van de drive waar de snelheid (positief) het hoogst is. */
    val peakDrivePct: Map<SegmentName, Double?>,
    /** Piektijd in de recover: % van de recover waar de snelheid het meest negatief is. */
    val peakRecoveryPct: Map<SegmentName, Double?>,
    val valid: Boolean,
    /** Aandeel van de armsamples in deze slag dat uit elleboog + onderarm is afgeleid. */
    val armsDerivedFraction: Double,
    /** Betrouwbaarheid van het bootkader over deze slag. */
    val quality: StrokeQuality?,
) {
    fun copy(valid: Boolean = this.valid, quality: StrokeQuality? = this.quality) = CycleProfile(
        strokeIndex, catchSec, finishSec, nextCatchSec, finishFrac, legs, trunk, arms, peakDrivePct, peakRecoveryPct, valid, armsDerivedFraction, quality,
    )
}

const val CYCLE_POINTS = 201

fun cycleProfiles(
    series: SegmentSeries,
    cycles: List<Cycle>,
    p: SegmentParams = DEFAULT_SEGMENT_PARAMS,
    points: Int = CYCLE_POINTS,
    quality: ((Cycle) -> StrokeQuality)? = null,
): List<CycleProfile> = cycles.mapIndexed { strokeIndex, cy ->
    val dur = cy.nextCatchSec - cy.catchSec
    val finishFrac = (cy.finishSec - cy.catchSec) / dur
    fun curve(v: List<Double?>): List<Double?> {
        val c = ArrayList<Double?>()
        var ok = 0
        for (k in 0 until points) {
            val x = sampleAt(series.times, v, cy.catchSec + (dur * k) / (points - 1))
            c.add(x)
            if (x != null) ok++
        }
        return if (ok.toDouble() / points >= p.minCoverage) smoothCurve(c, 3) else List(points) { null }
    }
    val legs = curve(series.legs)
    val trunk = curve(series.trunk)
    val arms = curve(series.arms)
    val iF = jsRound(finishFrac * (points - 1))
    val all = listOf(legs, trunk, arms)
    val maxDrive = all.flatMap { it.take(iF + 1).nonNull() }.fold(0.0) { m, x -> max(m, x) }
    fun peakD(c: List<Double?>): Double? {
        var best = -1
        for (i in 0..iF) if (i < c.size && c[i] != null && (best < 0 || c[i]!! > c[best]!!)) best = i
        return if (best >= 0 && iF > 0 && c[best]!! > p.peakMinFraction * maxDrive && maxDrive > 0) (100.0 * best) / iF else null
    }
    fun peakR(c: List<Double?>): Double? {
        var best = -1
        for (i in iF until points) if (c[i] != null && (best < 0 || c[i]!! < c[best]!!)) best = i
        return if (best >= 0 && points - 1 - iF > 0 && c[best]!! < -p.peakMinFraction * maxDrive && maxDrive > 0) (100.0 * (best - iF)) / (points - 1 - iF) else null
    }
    val valid = legs.any { it != null } && trunk.any { it != null }
    val armsDerivedFraction = run {
        var d = 0
        var a = 0
        for (i in series.times.indices) {
            if (series.times[i] >= cy.catchSec && series.times[i] < cy.nextCatchSec && series.arms[i] != null) {
                a++
                if (series.armsDerived[i]) d++
            }
        }
        if (a > 0) d.toDouble() / a else 0.0
    }
    CycleProfile(
        strokeIndex, cy.catchSec, cy.finishSec, cy.nextCatchSec, finishFrac, legs, trunk, arms,
        mapOf(SegmentName.Legs to peakD(legs), SegmentName.Trunk to peakD(trunk), SegmentName.Arms to peakD(arms)),
        mapOf(SegmentName.Legs to peakR(legs), SegmentName.Trunk to peakR(trunk), SegmentName.Arms to peakR(arms)),
        valid, armsDerivedFraction, quality?.invoke(cy),
    )
}

class CycleAverage(val legs: List<Double?>, val trunk: List<Double?>, val arms: List<Double?>, val finishFrac: Double)

/** Gemiddelde (per punt) van de laatste `n` geldige cycli vóór en inclusief `upTo`. */
fun averageCycle(profiles: List<CycleProfile>, upTo: Int, n: Int): CycleAverage? {
    val use = profiles.take(upTo + 1).filter { it.valid }.takeLast(n)
    if (use.isEmpty()) return null
    fun avg(get: (CycleProfile) -> List<Double?>): List<Double?> =
        get(use[0]).indices.map { i ->
            val v = use.mapNotNull { get(it)[i] }
            if (v.isNotEmpty()) v.fold(0.0) { a, b -> a + b } / v.size else null
        }
    return CycleAverage(avg { it.legs }, avg { it.trunk }, avg { it.arms }, use.fold(0.0) { a, q -> a + q.finishFrac } / use.size)
}

/**
 * Volgordecontrole volgens de coach.
 * Drive (benen -> rug -> armen): "armen buigen te vroeg" als de armpiek vóór de benenpiek valt, "rug opent te vroeg" als de rugpiek vóór de benenpiek valt.
 * Recover: armen en rug mogen door elkaar lopen, de benen (slide) komen laatst: "slide te vroeg" als de benenpiek vóór de armen- of rugpiek valt.
 */
enum class DriveCheck(val id: String) { Ok("ok"), ArmsEarly("armsEarly"), TrunkEarly("trunkEarly"), ArmsAndTrunkEarly("armsAndTrunkEarly") }
enum class RecoveryCheck(val id: String) { Ok("ok"), SlideEarly("slideEarly") }

class SequenceChecks(val drive: DriveCheck?, val recovery: RecoveryCheck?)

fun sequenceChecks(c: CycleProfile): SequenceChecks {
    val d = c.peakDrivePct
    val r = c.peakRecoveryPct
    var drive: DriveCheck? = null
    val dl = d[SegmentName.Legs]; val dt = d[SegmentName.Trunk]; val da = d[SegmentName.Arms]
    if (dl != null && dt != null && da != null) {
        val armsEarly = da < dl
        val trunkEarly = dt < dl
        drive = if (armsEarly && trunkEarly) DriveCheck.ArmsAndTrunkEarly else if (armsEarly) DriveCheck.ArmsEarly else if (trunkEarly) DriveCheck.TrunkEarly else DriveCheck.Ok
    }
    val rl = r[SegmentName.Legs]; val rt = r[SegmentName.Trunk]; val ra = r[SegmentName.Arms]
    val recovery = if (rl == null || rt == null || ra == null) null else if (rl < ra || rl < rt) RecoveryCheck.SlideEarly else RecoveryCheck.Ok
    return SequenceChecks(drive, recovery)
}

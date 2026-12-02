package nl.roeicoach.core.erg

import nl.roeicoach.core.SegmentMs
import nl.roeicoach.core.SegmentName
import nl.roeicoach.core.SequenceFinding
import nl.roeicoach.core.SequenceFindingKind
import nl.roeicoach.core.SequenceStatement
import nl.roeicoach.core.SequenceTiming
import nl.roeicoach.core.SequenceVerdict
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

class ErgCombinedTest {
    // ---- synthetische curves ----
    /** Curve (N) met de piek op `peakAt` (0..1), optioneel een dubbele piek (dal op 52%, tweede piek op 70%) en ruis (fractie van de piek). */
    private fun curve(peakAt: Double = 0.4, peak: Double = 800.0, double: Boolean = false, noise: Double = 0.0, rnd: Random = Random(1), n: Int = 36): ForceCurve {
        val v = List(n) { i ->
            val x = (i + 0.5) / n
            var f = if (x < peakAt) sin(PI / 2 * x / peakAt).pow(1.3) else kotlin.math.cos(PI / 2 * (x - peakAt) / (1 - peakAt)).pow(1.1)
            if (double) f = f * (1 - 0.30 * exp(-((x - 0.52) / 0.06).pow(2))) + 0.30 * exp(-((x - 0.70) / 0.07).pow(2))
            (f.coerceAtLeast(0.0) * peak * (1 + noise * (rnd.nextDouble() * 2 - 1)))
        }
        return ForceCurve(v, ForceAxis.TIME, null, ForceCurveFormat.CLASSIC_003D, ForceUnitDecision(ForceUnit.LBF, true, 0.1))
    }

    private fun strokes(curves: List<ForceCurve?>, power: Double? = 190.0) = curves.mapIndexed { i, c ->
        ErgStrokeInfo(i, i, 10.0 + i * 2.4, 0.9, c, power, 120.0, 27.0, 1.4)
    }

    private fun types(r: ErgCombinedResult) = r.findings.map { it.type }

    @Test
    fun deNormalisatieGeeft101PuntenEnDePiekstaatOpDeJuistePlek() {
        val sh = ErgCombined.shape(0, curve(0.4))!!
        assertEquals(101, sh.normalized.values.size)
        assertEquals(40.0, sh.peakPct, 4.0)
        assertEquals(ErgCombined.shape(0, curve(0.6))!!.peakPct, 60.0, 4.0)
        assertNull(ErgCombined.shape(0, ForceCurve(List(8) { 1.0 }, ForceAxis.TIME, null, ForceCurveFormat.CLASSIC_003D, ForceUnitDecision(ForceUnit.LBF, true, null)))) // te weinig punten
        // een afstandscurve wordt als zodanig gemarkeerd
        val d = ForceCurve(curve().forcesN, ForceAxis.DISTANCE, 0.0296, ForceCurveFormat.NEW_0043_UNCERTAIN, ForceUnitDecision(ForceUnit.LBF, true, null))
        assertTrue(ErgCombined.shape(0, d)!!.normalized.fromDistance)
    }

    @Test
    fun lattePiekAlleenBijGenoegHalenEnEenDuidelijkAandeel() {
        // 6 van 10 halen met de piek op 60% -> bevinding
        val c = List(10) { if (it % 5 < 3) curve(0.6) else curve(0.4) }
        val r = ErgCombined.analyze(ErgSyncMode.EXACT, strokes(c), emptyMap())
        val f = r.findings.single { it.type == ErgFindingType.LATE_PEAK }
        assertEquals("late_peak", f.key)
        assertEquals(6, f.ergStrokes.size)
        assertEquals(60.0, f.args["medianPeakPct"]!!, 5.0)
        assertEquals(0.6, f.args["share"]!!, 1e-9)
        assertEquals(5, f.videoMoments.size) // momenten voor stilstaande beelden (peaktijden in de video)
        assertEquals(10.0 + f.ergStrokes[0] * 2.4 + 0.6 * 0.9, f.videoMoments[0], 0.05)
        // alles op 40%: geen late piek; twee late halen van tien (20%): ook niet
        assertFalse(types(ErgCombined.analyze(ErgSyncMode.EXACT, strokes(List(10) { curve(0.4) }), emptyMap())).contains(ErgFindingType.LATE_PEAK))
        assertFalse(types(ErgCombined.analyze(ErgSyncMode.EXACT, strokes(List(10) { if (it < 2) curve(0.62) else curve(0.4) }), emptyMap())).contains(ErgFindingType.LATE_PEAK))
        // te weinig halen met een curve: niets
        assertTrue(ErgCombined.analyze(ErgSyncMode.EXACT, strokes(List(4) { curve(0.6) }), emptyMap()).findings.isEmpty())
    }

    @Test
    fun dubbelePiekWordtGevondenEnGladdeCurvesMetRuisNiet() {
        val c = List(10) { if (it % 3 == 0) curve(0.4, double = true) else curve(0.4) }
        val r = ErgCombined.analyze(ErgSyncMode.EXACT, strokes(c), emptyMap())
        val f = r.findings.single { it.type == ErgFindingType.DOUBLE_PEAK }
        assertEquals(4, f.ergStrokes.size)
        assertEquals(52.0, f.args["medianDentPct"]!!, 6.0)
        assertTrue(f.args["medianSecondPeakPct"]!! in 62.0..78.0)
        // ruis-robuust: gladde curves met 3% ruis geven geen dubbele piek (en geen late piek)
        val rnd = Random(5)
        val noisy = List(12) { curve(0.4, noise = 0.03, rnd = rnd) }
        val rn = ErgCombined.analyze(ErgSyncMode.EXACT, strokes(noisy), emptyMap())
        assertFalse(types(rn).contains(ErgFindingType.DOUBLE_PEAK), "valse dubbele piek bij ruis")
        assertFalse(types(rn).contains(ErgFindingType.LATE_PEAK))
        // een enkele deuk (1 van 10) is geen bevinding (te weinig halen)
        assertFalse(types(ErgCombined.analyze(ErgSyncMode.EXACT, strokes(List(10) { if (it == 4) curve(0.4, double = true) else curve(0.4) }), emptyMap())).contains(ErgFindingType.DOUBLE_PEAK))
    }

    @Test
    fun consistenteCurvesGevenGeenInconsistentieInconsistenteWel() {
        val rnd = Random(3)
        val consistent = List(12) { curve(0.4 + (rnd.nextDouble() - 0.5) * 0.02, 800.0 * (1 + (rnd.nextDouble() - 0.5) * 0.03)) }
        val rc = ErgCombined.analyze(ErgSyncMode.EXACT, strokes(consistent), emptyMap())
        assertTrue(rc.findings.isEmpty(), "bevindingen bij consistente curves: " + rc.findings.map { it.key })
        assertNotNull(rc.meanCurve)
        assertEquals(12, rc.meanCurve!!.count)
        assertEquals(101, rc.meanCurve!!.band.p50.size)
        // de band: mediaan boven het begin laag, piek op ca. 40%
        val p50 = rc.meanCurve!!.band.p50.map { it!! }
        assertEquals(40.0, p50.indices.maxByOrNull { p50[it] }!!.toDouble(), 5.0)
        assertTrue(rc.meanCurve!!.band.p25.zip(rc.meanCurve!!.band.p75).all { (a, b) -> a!! <= b!! + 1e-9 })
        // inconsistent: wisselende vorm en hoogte
        val rnd2 = Random(9)
        val incons = List(12) { curve(0.25 + rnd2.nextDouble() * 0.4, 600.0 + rnd2.nextDouble() * 350, double = it % 4 == 0) }
        val ri = ErgCombined.analyze(ErgSyncMode.EXACT, strokes(incons), emptyMap())
        val t = types(ri)
        assertTrue(ErgFindingType.INCONSISTENT_CURVE in t, t.toString())
        assertTrue(ErgFindingType.PEAK_FORCE_VARIABILITY in t, t.toString())
        assertTrue(ErgFindingType.PEAK_POSITION_VARIABILITY in t, t.toString())
        assertEquals(2, ri.findings.first { it.type == ErgFindingType.INCONSISTENT_CURVE }.ergStrokes.size) // de meest afwijkende en de meest typische haal
    }

    // ---- lichaamsspoor ----
    private fun timing(trunkOnset: Double, legsOnset: Double = 0.0, armsFinding: Boolean = false, trunkBefore: Boolean = false): SequenceTiming = SequenceTiming(
        900.0, 1500.0, SegmentMs(300.0, 450.0, 700.0), SegmentMs(null, null, null), SegmentMs(legsOnset, trunkOnset, 600.0), SegmentMs(null, null, null), SequenceVerdict.Ok, SequenceVerdict.Ok,
        buildList { if (trunkBefore) add(SequenceFinding(SequenceFindingKind.TrunkBeforeLegs, 150.0, true)); if (armsFinding) add(SequenceFinding(SequenceFindingKind.ArmsBeforeLegs, 120.0, false)) }, emptyList(), SequenceStatement.None,
    )

    /** Beensnelheid als klok over de drive (piek op 35% van de drive), trunk groeit later, cyclus 2,4 s, 201 punten; de armen komen laat. */
    private fun body(i: Int, trunkOnset: Double, legsPeakSec: Double = 0.3, trunkBefore: Boolean = false, armsEarly: Boolean = false): ErgBodyStroke {
        val catch = 10.0 + i * 2.4
        val n = 201
        fun bell(c: Double, w: Double) = List(n) { k -> val t = k * 2.4 / (n - 1); exp(-((t - c) / w).pow(2)) as Double? }
        return ErgBodyStroke(
            i, catch, catch + 0.9, catch + 2.4, true, timing(trunkOnset, 0.0, armsEarly, trunkBefore), bell(legsPeakSec, 0.2), bell(0.55, 0.2), bell(0.8, 0.12), null,
            mapOf("reachT" to 2.9, "trunkOpenT" to 0.8),
        )
    }

    @Test
    fun legsStrekkingOpHetMomentVanDeRugstart() {
        val early = body(0, trunkOnset = 100.0)
        val late = body(0, trunkOnset = 600.0)
        val e = ErgCombined.legsExtensionAt(early, early.catchSec + 0.1)!!
        val l = ErgCombined.legsExtensionAt(late, late.catchSec + 0.6)!!
        assertTrue(e < 0.4, "vroeg: $e")
        assertTrue(l > 0.7, "laat: $l")
    }

    @Test
    fun vroegeRugopeningMetDeKrachtOpDatMoment() {
        val cs = List(10) { curve(0.4) }
        val st = strokes(cs)
        // 7 van 10 halen: rug start na 100 ms (benen pas 15% gestrekt); de kracht is dan nog laag (begin van de drive)
        val early = (0 until 10).associateWith { body(it, trunkOnset = if (it < 7) 100.0 else 600.0) }
        val f = ErgCombined.analyze(ErgSyncMode.EXACT, st, early).findings.single { it.type == ErgFindingType.TRUNK_EARLY }
        assertEquals(7, f.ergStrokes.size)
        assertEquals(0.7, f.args["share"]!!, 1e-9)
        assertTrue(f.args["medianLegsExtFraction"]!! < 0.4)
        assertTrue(f.indicative)
        // een rug die op tijd opent: geen bevinding
        val ok = (0 until 10).associateWith { body(it, trunkOnset = 600.0) }
        assertFalse(types(ErgCombined.analyze(ErgSyncMode.EXACT, st, ok)).contains(ErgFindingType.TRUNK_EARLY))
        // ook de bestaande volgorde-uitkomst (TrunkBeforeLegs) telt, en dan met een hoge kracht op dat moment als de rug laat in de drive maar toch te vroeg is gemeld
        val flagged = (0 until 10).associateWith { body(it, trunkOnset = 450.0, trunkBefore = true) }
        val f2 = ErgCombined.analyze(ErgSyncMode.EXACT, st, flagged).findings.single { it.type == ErgFindingType.TRUNK_EARLY }
        assertEquals("trunk_early.high_force", f2.key) // rond 50% van de drive staat de kracht bij de piek
        assertEquals(ErgSeverity.WARN, f2.severity)
    }

    @Test
    fun lattePiekMetEenLateRugKrijgtDeContextEnDeDeukDeOvergang() {
        val cs = List(10) { curve(0.62) }
        val st = strokes(cs)
        // rug start 300 ms na de benen (laat)
        val bodies = (0 until 10).associateWith { body(it, trunkOnset = 400.0) }
        val f = ErgCombined.analyze(ErgSyncMode.EXACT, st, bodies).findings.single { it.type == ErgFindingType.LATE_PEAK }
        assertEquals("late_peak.back_late", f.key)
        assertEquals(400.0, f.args["trunkMinusLegsMs"]!!, 1e-9)
        // dubbele piek met een benen->rug-overgang op het moment van de deuk (benen vertragen, rug versnelt rond 0,47 s in de cyclus)
        val dc = List(10) { curve(0.4, double = true) }
        val db = (0 until 10).associateWith { body(it, trunkOnset = 300.0, legsPeakSec = 0.2) }
        val d = ErgCombined.analyze(ErgSyncMode.EXACT, strokes(dc), db).findings.single { it.type == ErgFindingType.DOUBLE_PEAK }
        assertEquals("double_peak.transition", d.key)
        assertEquals("legs", d.labels["from"]); assertEquals("trunk", d.labels["to"])
    }

    // ---- FTMS ----
    private fun ftmsStrokes(n: Int, powerOf: (Int) -> Double) = List(n) { ErgStrokeInfo(it, it, 5.0 + it * 2.5, null, null, powerOf(it), 125.0, 24.0, null) }
    private fun ftmsBody(n: Int, feat: (Int) -> Double) = (0 until n).associateWith { i ->
        val b = body(i, 400.0)
        ErgBodyStroke(b.videoIndex, b.catchSec, b.finishSec, b.nextCatchSec, true, b.timing, null, null, null, null, mapOf("reachT" to feat(i), "trunkOpenT" to 0.8))
    }

    @Test
    fun rangcorrelatieEnRangnummers() {
        assertEquals(listOf(1.0, 2.5, 2.5, 4.0), ErgCombined.ranks(listOf(1.0, 5.0, 5.0, 9.0)))
        assertEquals(1.0, ErgCombined.spearman(listOf(1.0, 2.0, 3.0, 4.0), listOf(10.0, 20.0, 50.0, 90.0))!!, 1e-12) // monotoon, niet lineair
        assertEquals(-1.0, ErgCombined.spearman(listOf(1.0, 2.0, 3.0), listOf(9.0, 5.0, 1.0))!!, 1e-12)
        assertNull(ErgCombined.spearman(listOf(1.0, 1.0, 1.0), listOf(1.0, 2.0, 3.0)))
        assertTrue(ErgCombined.fisherZ(0.5, 15) < ErgCombined.fisherZ(0.5, 40))
    }

    @Test
    fun verbandTussenHoudingEnVermogenAlleenBijGenoegHalenEnEenSterkVerband() {
        val n = 30
        val rnd = Random(2)
        // reikwijdte en vermogen hangen samen (monotoon met ruis)
        val feat = List(n) { 2.6 + it * 0.02 + (rnd.nextDouble() - 0.5) * 0.1 }
        val r = ErgCombined.analyze(ErgSyncMode.PER_STROKE, ftmsStrokes(n) { 140 + (feat[it] - 2.6) * 600 + (rnd.nextDouble() - 0.5) * 20 }, ftmsBody(n) { feat[it] })
        val f = r.findings.single { it.type == ErgFindingType.POWER_POSTURE_LINK }
        assertEquals("reachT", f.labels["feature"]); assertEquals("more", f.labels["direction"])
        assertEquals(ErgSeverity.INFO, f.severity)
        assertTrue(f.indicative) // een verband, geen oorzaak
        assertTrue(f.args["rho"]!! > 0.8)
        assertEquals(4, f.videoMoments.size) // twee sterkste en twee zwakste halen voor stilstaande beelden
        // alleen ruis: geen bevinding, over meerdere zaden (geen valse bevinding)
        for (seed in 1..20) {
            val g = Random(seed)
            val nf = List(n) { 2.6 + g.nextDouble() * 0.4 }
            val rr = ErgCombined.analyze(ErgSyncMode.PER_STROKE, ftmsStrokes(n) { 150 + g.nextDouble() * 40 }, ftmsBody(n) { nf[it] })
            assertFalse(types(rr).contains(ErgFindingType.POWER_POSTURE_LINK), "valse bevinding bij zaad $seed: ${rr.correlations.map { it.rho }}")
        }
        // minder dan 15 gekoppelde halen: geen correlatie berekend, ook niet bij een perfect verband
        val few = ErgCombined.analyze(ErgSyncMode.PER_STROKE, ftmsStrokes(12) { 140.0 + it * 5 }, ftmsBody(12) { 2.6 + it * 0.03 })
        assertTrue(few.correlations.isEmpty()); assertTrue(few.findings.none { it.type == ErgFindingType.POWER_POSTURE_LINK })
    }

    @Test
    fun consistentieVanVermogenEnTempo() {
        val steady = ErgCombined.analyze(ErgSyncMode.PER_STROKE, ftmsStrokes(20) { 180.0 + (it % 3) * 3 }, emptyMap())
        assertTrue(steady.findings.isEmpty())
        assertEquals(20, steady.power!!.n)
        val rnd = Random(4)
        val wobbly = ErgCombined.analyze(ErgSyncMode.PER_STROKE, ftmsStrokes(20) { 100.0 + rnd.nextDouble() * 150 }, emptyMap())
        val f = wobbly.findings.single { it.type == ErgFindingType.POWER_VARIABILITY }
        assertTrue(f.args["cv"]!! > 0.10)
        // te weinig halen: geen uitspraak over de variabiliteit
        assertTrue(ErgCombined.analyze(ErgSyncMode.PER_STROKE, ftmsStrokes(5) { 100.0 + it * 40 }, emptyMap()).findings.isEmpty())
        // tempo-variatie
        val spm = List(20) { ErgStrokeInfo(it, it, null, null, null, 180.0, 125.0, if (it % 2 == 0) 20.0 else 26.0, null) }
        assertTrue(ErgCombined.analyze(ErgSyncMode.PER_STROKE, spm, emptyMap()).findings.any { it.type == ErgFindingType.TEMPO_VARIABILITY })
    }
}

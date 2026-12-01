package nl.roeicoach.analysis

import nl.roeicoach.core.AnalysisMode
import nl.roeicoach.core.AnalysisParams
import nl.roeicoach.core.BoatKind
import nl.roeicoach.core.Cycle
import nl.roeicoach.core.CrewKind
import nl.roeicoach.core.CrewSessionKind
import nl.roeicoach.core.CrewSessionSummary
import nl.roeicoach.core.CrewStatement
import nl.roeicoach.core.CrewStatementInput
import nl.roeicoach.core.CrewStrokeMetrics
import nl.roeicoach.core.CREW_SEGMENTS
import nl.roeicoach.core.CrewSegmentDiff
import nl.roeicoach.core.OarSide
import nl.roeicoach.core.SegDiff
import nl.roeicoach.core.SegmentName
import nl.roeicoach.core.armsBiased
import nl.roeicoach.core.crewMedianReference
import nl.roeicoach.core.crewSegmentDiff
import nl.roeicoach.core.crewSegmentSummary
import nl.roeicoach.core.defaultOarSides
import nl.roeicoach.data.SessionAnalytics
import nl.roeicoach.data.SessionDerived
import nl.roeicoach.core.SeatSignals
import nl.roeicoach.core.StrokeTiming
import nl.roeicoach.core.buildBoatFrame
import nl.roeicoach.core.calibrateCycle
import nl.roeicoach.core.crewMedian
import nl.roeicoach.core.crewSessionSummary
import nl.roeicoach.core.crewStatement
import nl.roeicoach.core.crewStrokeMetrics
import nl.roeicoach.core.pairStrokes
import nl.roeicoach.core.seatSignals
import nl.roeicoach.core.strokeTiming
import nl.roeicoach.core.PhaseCalibrations

/** Per haal van de slag en per andere plaats: timing en kentallen t.o.v. de slag, met de uitspraken (nooit stellig per haal). */
class CrewStroke(
    /** Index van de gekoppelde haal van de plaats; null = geen partner binnen 0,4 s. */
    val paired: Int?,
    val timing: StrokeTiming,
    val metrics: CrewStrokeMetrics,
    val seatReliable: Boolean,
    val catchStatement: CrewStatement,
    val finishStatement: CrewStatement,
)

class CrewSeatResult(
    val index: Int,
    val result: AnalysisResult,
    val signals: SeatSignals,
    /** Alleen voor plaatsen na de slag. */
    val strokes: List<CrewStroke>,
    val catchSummary: CrewSessionSummary?,
    val finishSummary: CrewSessionSummary?,
    /** Gemiddelde SPM (robuust) van de plaats over de halen met een SPM. */
    val meanSpm: Double?,
    val detectedFraction: Double,
    /** Per haal van de slag: de plaats is in het venster van de haal (0,5 s voor de catch tot de volgende catch) in minstens 90% van de beelden gevolgd. */
    val covered: List<Boolean> = emptyList(),
    /** Beelden die door de ploegregels zijn geweigerd (andere persoon, buiten de slag, gekruiste volgorde). */
    val vetoedFrames: Int,
    /** Mediaan over de betrouwbare halen van de plaatsingstijd (catch) en uitdraaitijd (finish), gemeten op het handvat (geen blad), in ms. Alleen informatief. */
    val placementMs: Double? = null,
    val extractionMs: Double? = null,
    /** Kentallen, O-diagram (gemiddelde van de eigen gekozen halen, `selectStrokes` volgens dezelfde regels als bij één roeier) en volgorde-timing van deze plaats. */
    val derived: SessionDerived? = null,
    /** Kant van de riem (5c); `None` = skullen. */
    val oar: OarSide = OarSide.None,
    /** De riem hangt aan de van de camera afgekeerde kant: de pols/arm kan vertekend zijn (zie `armsBiased`); armgebaseerde getallen zijn dan "≈" en de pols telt niet mee in de timing. */
    val armsBiased: Boolean = false,
    /** Per haal van de slag: verschil per segment t.o.v. de slag (null = geen partner, geen uitspraak of niet betrouwbaar); alleen voor plaatsen na de slag. */
    val segments: List<CrewSegmentDiff?> = emptyList(),
    /** Sessie-niveau per segmentgebeurtenis, sleutel `CrewResult.segKey(metric, segment)`; nooit stellig. */
    val segmentSummaries: Map<String, CrewSessionSummary> = emptyMap(),
)

/** Referentie voor de tijdlijn en de samenvatting: de slag ("de slag is de waarheid") of de mediaan van de hele ploeg ("slag wijkt af van de rest"). */
enum class CrewReference { Stroke, Crew }

/** Uitspraken per haal en sessie-niveau van één plaats t.o.v. een gekozen referentie; nooit stellig per haal. */
class SeatTimeline(
    val catchRows: List<CrewStatement>,
    val finishRows: List<CrewStatement>,
    val catchSummary: CrewSessionSummary?,
    val finishSummary: CrewSessionSummary?,
) {
    val verdict: nl.roeicoach.core.CrewVerdict get() = nl.roeicoach.core.crewVerdict(catchSummary, finishSummary)
}

/** Segmentgebeurtenissen: start en piek van de drive en de recover. */
enum class SegMetric(val id: String) { DriveOnset("driveOnset"), DrivePeak("drivePeak"), RecoveryOnset("recoveryOnset"), RecoveryPeak("recoveryPeak") }

/** Ploeguitkomst: de slag is de waarheid, de overige plaatsen worden er per haal mee vergeleken. */
class CrewResult(
    val fileName: String,
    val seats: List<CrewSeatResult>,
    /** Gecalibreerde haalmarkeringen van de slag en of die haal betrouwbaar is. */
    val strokeCycles: List<Cycle>,
    val strokeReliable: List<Boolean>,
    val boatMeasured: Boolean,
    val direction: Int,
) {
    val stroke: CrewSeatResult get() = seats[0]
    /** "slag wijkt af van de rest": minstens twee andere plaatsen liggen allemaal duidelijk (>= 60 ms, zelfde teken) aan dezelfde kant van de slag. */
    val strokeIsOutlier: Boolean get() {
        val meds = seats.drop(1).mapNotNull { s -> listOfNotNull(s.catchSummary, s.finishSummary).filter { it.kind != CrewSessionKind.None && it.medianMs != null }.map { it.medianMs!! }.takeIf { it.isNotEmpty() }?.let { crewMedian(it) } }
        return meds.size >= 2 && (meds.all { it >= 60 } || meds.all { it <= -60 })
    }

    /** Totaaloordeel per plaats t.o.v. de slag (zie `crewVerdict`). */
    fun verdict(seat: Int): nl.roeicoach.core.CrewVerdict = nl.roeicoach.core.crewVerdict(seats[seat].catchSummary, seats[seat].finishSummary)

    /** Offsets (ms) per plaats en haal; de slag is overal 0 in een betrouwbare haal. Basis voor de ploegmediaan. */
    internal var offsets: Map<String, List<List<Double?>>> = emptyMap()

    /** Ploegmediaan is pas zinvol vanaf drie plaatsen: de mediaan van twee is geen "rest". */
    val hasCrewReference: Boolean get() = seats.size >= 3

    private val timelines = HashMap<Pair<CrewReference, Int>, SeatTimeline?>()

    /**
     * Tijdlijn van een plaats t.o.v. de gekozen referentie. Referentie slag: de plaatsen na de slag (de slag zelf: null). Referentie ploeg: elke plaats, ook de slag,
     * t.o.v. de mediaan van alle plaatsen per haal; dezelfde uitsprakenregels (nooit stellig per haal, sessie met de marges).
     */
    fun timeline(ref: CrewReference, k: Int): SeatTimeline? = timelines.getOrPut(ref to k) {
        if (ref == CrewReference.Stroke || !hasCrewReference) {
            if (k == 0) return@getOrPut null
            val s = seats[k]
            SeatTimeline(s.strokes.map { it.catchStatement }, s.strokes.map { it.finishStatement }, s.catchSummary, s.finishSummary)
        } else {
            val o = offsets
            fun rows(key: String) = crewMedianReference(o.getValue(key))[k]
            fun stmts(v: List<Double?>) = v.map { crewStatement(CrewStatementInput(it, it != null)) }
            fun sum(vk: String, tk: String): CrewSessionSummary {
                val v = crewMedianReference(o.getValue(vk))[k]
                val t = crewMedianReference(o.getValue(tk))[k]
                val ok = v.indices.filter { v[it] != null }
                return crewSessionSummary(ok.map { v[it]!! }, ok.mapNotNull { t[it] })
            }
            SeatTimeline(stmts(rows("catch")), stmts(rows("finish")), sum("catch", "catchTurn"), sum("finish", "finishTurn"))
        }
    }

    /** Totaaloordeel van een plaats t.o.v. de gekozen referentie. */
    fun verdict(ref: CrewReference, k: Int): nl.roeicoach.core.CrewVerdict = timeline(ref, k)?.verdict ?: nl.roeicoach.core.CrewVerdict.Uncertain

    /** Dezelfde "slag wijkt af van de rest" als `strokeIsOutlier`, maar t.o.v. de ploegmediaan: de slag zelf ligt in catch en finish duidelijk (>= 60 ms, zelfde teken) naast de mediaan. */
    val strokeDeviatesFromMedian: Boolean get() {
        val t = timeline(CrewReference.Crew, 0) ?: return false
        val m = listOfNotNull(t.catchSummary, t.finishSummary).filter { it.kind != CrewSessionKind.None && it.medianMs != null }.map { it.medianMs!! }
        return m.size == 2 && (m.all { it >= 60 } || m.all { it <= -60 })
    }

    companion object {
        fun segKey(m: SegMetric, s: SegmentName) = "${m.id}.${s.id}"

        /**
         * `oar`: kant van de riem per plaats (boordroeien); leeg of te kort = skullen. Plaatsen waarvan de arm vertekend kan zijn (zie [armsBiased], voor de slag of de plaats zelf)
         * laten de pols buiten de timing; hun armgetallen zijn "≈".
         */
        fun compute(fileName: String, raw: CrewRaw, baseParams: AnalysisParams, mode: AnalysisMode = AnalysisMode.Live, oar: List<OarSide> = emptyList(), riderHeightCm: Int? = null): CrewResult {
            val results = raw.seats.map { AnalysisResult.compute(fileName, it, baseParams, mode) }
            val ref = results[0]
            val params = ref.params
            val w = ref.raw.video.width.toDouble()
            val h = ref.raw.video.height.toDouble()
            val mv = params.signals.minVisibility
            val cal = PhaseCalibrations.forMethod(params.strokes.method)
            val cycles = ref.cycles.map { calibrateCycle(it, cal) }
            // gaten: een haal waarin een plaats minder dan 90% van de beelden is gevolgd krijgt voor die plaats "geen uitspraak"
            fun coveredBy(r: AnalysisResult): List<Boolean> = cycles.map { c ->
                val fs = r.raw.frames.filter { it.timeSec >= c.catchSec - 0.5 && it.timeSec <= c.nextCatchSec }
                fs.isNotEmpty() && fs.count { it.persons.isNotEmpty() } >= 0.9 * fs.size
            }
            val cover = results.map { coveredBy(it) }
            val strokeRel = cycles.indices.map { ref.assessed?.profiles?.getOrNull(it)?.quality?.reliable == true && cover[0][it] }
            val track = ref.track
            val boat = ref.assessed?.boat ?: track?.let { buildBoatFrame(ref.frames, it.personIndex, it.side, w, h, params.boat) }
            val measured = boat != null && boat.source != BoatKind.HipMean
            val refSig = if (track != null) seatSignals(ref.frames, track.personIndex, track.side, track.direction, w, h, mv, boat) else null
            fun handleTiming(r: AnalysisResult, id: String): Double? {
                val a = r.assessed ?: return null
                val v = r.cycles.indices.mapNotNull { i ->
                    if (a.profiles.getOrNull(i)?.quality?.reliable != true || a.series.getOrNull(i) == null) null
                    else nl.roeicoach.core.strokeOdiagram(a.series[i], calibrateCycle(r.cycles[i], cal)).result.kpis[id]
                }
                return crewMedian(v)
            }
            val n = results.size
            val dir = track?.direction ?: raw.direction
            val sides = List(n) { oar.getOrNull(it) ?: OarSide.None }
            val biased = sides.map { armsBiased(it, dir) }
            val derived = results.map { SessionAnalytics.derive(it, riderHeightCm, null) }
            // offsets per plaats en haal voor de ploegmediaan (de slag is 0 in een betrouwbare haal)
            val offs = HashMap<String, List<MutableList<Double?>>>()
            for (key in listOf("catch", "finish", "catchTurn", "finishTurn")) offs[key] = List(n) { MutableList<Double?>(cycles.size) { null } }
            val seatResults = results.mapIndexed { k, r ->
                val frac = r.raw.frames.count { it.persons.isNotEmpty() }.toDouble() / maxOf(1, r.raw.frames.size)
                val spm = r.strokeList.map { it.spmRobust }.filter { !it.isNaN() }.let { if (it.isEmpty()) null else it.sum() / it.size }
                if (k == 0 || refSig == null || track == null || r.track == null) {
                    if (k == 0) for (key in offs.keys) cycles.indices.forEach { i -> if (strokeRel[i]) offs.getValue(key)[0][i] = 0.0 }
                    return@mapIndexed CrewSeatResult(
                        k, r, refSig ?: seatSignals(r.frames, 0, r.track?.side ?: nl.roeicoach.core.Side.Right, 1, w, h, mv, null), emptyList(), null, null, spm, frac, cover[k], raw.vetoed[k],
                        handleTiming(r, "placementMs"), handleTiming(r, "extractionMs"), derived[k], sides[k], biased[k],
                    )
                }
                val sig = seatSignals(r.frames, r.track.personIndex, r.track.side, track.direction, w, h, mv, boat)
                val seatCycles = r.cycles.map { calibrateCycle(it, cal) }
                val pair = pairStrokes(cycles, seatCycles)
                // een vertekende pols (boordroeien) bij de slag of bij deze plaats: de pols telt niet mee in de timing, heup en romp blijven
                val useHandle = !biased[0] && !biased[k]
                val rows = cycles.mapIndexed { i, cy ->
                    val t = strokeTiming(refSig, sig, cy, useHandle = useHandle)
                    val j = pair[i]
                    val seatRel = j != null && cover[k][i] && r.assessed?.profiles?.getOrNull(j)?.quality?.reliable == true
                    CrewStroke(
                        j, t, crewStrokeMetrics(refSig, sig, t), seatRel,
                        crewStatement(CrewStatementInput(t.catch.lagSec?.times(1000), strokeRel[i] && j != null && cover[k][i])),
                        crewStatement(CrewStatementInput(t.finish.lagSec?.times(1000), strokeRel[i] && j != null && cover[k][i])),
                    )
                }
                // sessie: alleen halen met een betrouwbare slag-haal, een partner en een meting
                fun session(sel: (CrewStroke) -> Double?, turn: (CrewStroke) -> Double?): CrewSessionSummary {
                    val ok = rows.filterIndexed { i, s -> strokeRel[i] && s.paired != null && cover[k][i] && sel(s) != null }
                    return crewSessionSummary(ok.map { sel(it)!! * 1000 }, ok.mapNotNull { turn(it)?.times(1000) })
                }
                rows.forEachIndexed { i, st ->
                    val usable = strokeRel[i] && st.paired != null && cover[k][i]
                    if (usable) {
                        offs.getValue("catch")[k][i] = st.timing.catch.lagSec?.times(1000)
                        offs.getValue("finish")[k][i] = st.timing.finish.lagSec?.times(1000)
                        offs.getValue("catchTurn")[k][i] = st.timing.catch.turnSec?.times(1000)
                        offs.getValue("finishTurn")[k][i] = st.timing.finish.turnSec?.times(1000)
                    }
                }
                // verschil per segment: het eigen cyclusprofiel van elke plaats (benen = heup t.o.v. de eigen bootreferentie), op de gemeenschappelijke tijdas
                val segs = cycles.indices.map { i ->
                    val j = pair[i] ?: return@map null
                    val a = derived[0].strokes.getOrNull(i)
                    val b = derived[k].strokes.getOrNull(j)
                    if (a == null || b == null || !a.reliable || !b.reliable || a.timing == null || b.timing == null || !cover[0][i] || !cover[k][i]) null
                    else crewSegmentDiff(a.timing, a.calibrated.catchSec, b.timing, b.calibrated.catchSec)
                }
                val segSum = HashMap<String, CrewSessionSummary>()
                for (m in SegMetric.entries) for (sg in CREW_SEGMENTS) {
                    val v = segs.mapNotNull { d -> d?.let { (when (m) { SegMetric.DriveOnset -> it.driveOnset; SegMetric.DrivePeak -> it.drivePeak; SegMetric.RecoveryOnset -> it.recoveryOnset; SegMetric.RecoveryPeak -> it.recoveryPeak })[sg] } }
                    segSum[segKey(m, sg)] = crewSegmentSummary(v)
                }
                CrewSeatResult(
                    k, r, sig, rows,
                    session({ it.timing.catch.lagSec }, { it.timing.catch.turnSec }),
                    session({ it.timing.finish.lagSec }, { it.timing.finish.turnSec }),
                    spm, frac, cover[k], raw.vetoed[k], handleTiming(r, "placementMs"), handleTiming(r, "extractionMs"),
                    derived[k], sides[k], biased[k], segs, segSum,
                )
            }
            return CrewResult(fileName, seatResults, cycles, strokeRel, measured, raw.direction).also { it.offsets = offs.mapValues { e -> e.value.map { l -> l.toList() } } }
        }
    }
}

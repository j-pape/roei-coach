package nl.roeicoach.analysis

import nl.roeicoach.core.AnalysisMode
import nl.roeicoach.core.AnalysisParams
import nl.roeicoach.core.BoatKind
import nl.roeicoach.core.Cycle
import nl.roeicoach.core.CrewKind
import nl.roeicoach.core.CrewSessionKind
import nl.roeicoach.core.CrewGroup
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
import nl.roeicoach.core.crewGroupMedianReference
import nl.roeicoach.core.crewGroupSummary
import nl.roeicoach.core.crewGroupTiming
import nl.roeicoach.core.crewGroups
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
import nl.roeicoach.core.crewStatement
import nl.roeicoach.core.crewStrokeMetrics
import nl.roeicoach.core.pairStrokes
import nl.roeicoach.core.seatSignals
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
    /**
     * De riem hangt aan de van de camera afgekeerde kant (zie `armsBiased`; 6.1: de hele groep van deze plaats): alleen heup en romp tellen mee in de timing en uitspraken
     * zijn hoogstens "mogelijk"; segmenten, O-diagram, web, handvat- en armgetallen en plaatsings-/uitdraaitijd zijn "niet te beoordelen vanaf deze kant" (niet berekend).
     */
    val armsBiased: Boolean = false,
    /** Index in `CrewResult.groups` van de groep (zelfde kant van de riem) waartoe deze plaats hoort. */
    val group: Int = 0,
    /** Per haal van de slag: verschil per segment t.o.v. de slag (null = geen partner, geen uitspraak of niet betrouwbaar); alleen voor plaatsen na de slag. */
    val segments: List<CrewSegmentDiff?> = emptyList(),
    /** Sessie-niveau per segmentgebeurtenis, sleutel `CrewResult.segKey(metric, segment)`; nooit stellig. */
    val segmentSummaries: Map<String, CrewSessionSummary> = emptyMap(),
) {
    /** Zelfde als [armsBiased]: de plaats hangt aan de van de camera afgekeerde kant (alleen heup en romp). */
    val farSide: Boolean get() = armsBiased
}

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

/**
 * Een groep roeiers met de riem aan dezelfde kant (6.1) en wat alleen voor die groep geldt: de gecalibreerde haalmarkeringen van de referentieplaats (de "slag" van de groep:
 * de achterste plaats) en of die haal betrouwbaar is, en de offsets per plaats en haal t.o.v. die referentie. Skullen: één groep met de slag als referentie.
 */
class CrewGroupResult(
    val group: CrewGroup,
    val cycles: List<Cycle>,
    val reliable: List<Boolean>,
) {
    val seats: List<Int> get() = group.seats
    val refSeat: Int get() = group.refSeat
    val far: Boolean get() = group.far
    val oar: OarSide get() = group.oar
    /** Ploeggemiddelde (mediaan) alleen vanaf drie roeiers in de groep. */
    val hasMedian: Boolean get() = group.hasMedian
    /** Een groep van één roeier heeft niets om mee te vergelijken. */
    val comparable: Boolean get() = group.comparable
    /** Offsets (ms) per gebeurtenis: `[sleutel][plaats in de groep][haal]`; de referentieplaats is overal 0 in een betrouwbare haal. Basis voor het ploeggemiddelde van de groep. */
    internal var offsets: Map<String, List<List<Double?>>> = emptyMap()
}

/** Ploeguitkomst: per groep roeiers (zelfde kant van de riem) is de achterste plaats de waarheid; de andere plaatsen van de groep worden er per haal mee vergeleken. */
class CrewResult(
    val fileName: String,
    val seats: List<CrewSeatResult>,
    val groups: List<CrewGroupResult>,
    val boatMeasured: Boolean,
    val direction: Int,
) {
    val stroke: CrewSeatResult get() = seats[0]
    /** Boordroeien: de kant van de riem verschilt per plaats (anders skullen: één groep). */
    val sweep: Boolean get() = seats.any { it.oar != OarSide.None }
    /** Haalmarkeringen en betrouwbaarheid van de groep van de slag (plaats 0); bij skullen die van de hele ploeg. */
    val strokeCycles: List<Cycle> get() = groups[0].cycles
    val strokeReliable: List<Boolean> get() = groups[0].reliable
    fun groupOf(seat: Int): CrewGroupResult = groups[seats[seat].group]
    fun isGroupRef(seat: Int): Boolean = groupOf(seat).refSeat == seat

    /** "slag wijkt af van de rest": in de groep liggen minstens twee andere plaatsen allemaal duidelijk (>= 60 ms, zelfde teken) aan dezelfde kant van de referentie. */
    fun isOutlier(g: CrewGroupResult): Boolean {
        val meds = g.seats.filter { it != g.refSeat }.mapNotNull { k -> val s = seats[k]; listOfNotNull(s.catchSummary, s.finishSummary).filter { it.kind != CrewSessionKind.None && it.medianMs != null }.map { it.medianMs!! }.takeIf { it.isNotEmpty() }?.let { crewMedian(it) } }
        return meds.size >= 2 && (meds.all { it >= 60 } || meds.all { it <= -60 })
    }
    val strokeIsOutlier: Boolean get() = isOutlier(groups[0])

    /** Totaaloordeel per plaats t.o.v. de referentie van de groep (zie `crewVerdict`). */
    fun verdict(seat: Int): nl.roeicoach.core.CrewVerdict = nl.roeicoach.core.crewVerdict(seats[seat].catchSummary, seats[seat].finishSummary)

    /** Ploeggemiddelde is pas zinvol vanaf drie roeiers in de groep: de mediaan van twee is geen "rest". */
    fun hasCrewReference(g: CrewGroupResult): Boolean = g.hasMedian
    /** Skullen (één groep): ploeggemiddelde vanaf drie plaatsen. */
    val hasCrewReference: Boolean get() = groups.any { it.hasMedian }

    private val timelines = HashMap<Pair<CrewReference, Int>, SeatTimeline?>()

    /**
     * Tijdlijn van een plaats t.o.v. de gekozen referentie, binnen de eigen groep (6.1: nooit tussen groepen). Referentie slag: de plaatsen na de referentie van de groep (de referentie
     * zelf: null). Referentie ploeg: elke plaats van de groep, ook de referentie, t.o.v. de mediaan van de groep per haal, alleen als de groep minstens drie roeiers heeft (anders
     * valt het terug op de referentieplaats); dezelfde uitsprakenregels (nooit stellig per haal, sessie met de marges; aan de afgekeerde kant hoogstens "mogelijk").
     */
    fun timeline(ref: CrewReference, k: Int): SeatTimeline? = timelines.getOrPut(ref to k) {
        val g = groupOf(k)
        if (ref == CrewReference.Stroke || !g.hasMedian) {
            if (k == g.refSeat) return@getOrPut null
            val s = seats[k]
            SeatTimeline(s.strokes.map { it.catchStatement }, s.strokes.map { it.finishStatement }, s.catchSummary, s.finishSummary)
        } else {
            val o = g.offsets
            val pos = g.seats.indexOf(k)
            fun rows(key: String) = crewGroupMedianReference(o.getValue(key))[pos]
            fun stmts(v: List<Double?>) = v.map { crewStatement(CrewStatementInput(it, it != null)) }
            fun sum(vk: String, tk: String): CrewSessionSummary {
                val v = crewGroupMedianReference(o.getValue(vk))[pos]
                val t = crewGroupMedianReference(o.getValue(tk))[pos]
                val ok = v.indices.filter { v[it] != null }
                return crewGroupSummary(ok.map { v[it]!! }, ok.mapNotNull { t[it] }, g.far)
            }
            SeatTimeline(stmts(rows("catch")), stmts(rows("finish")), sum("catch", "catchTurn"), sum("finish", "finishTurn"))
        }
    }

    /** Totaaloordeel van een plaats t.o.v. de gekozen referentie. */
    fun verdict(ref: CrewReference, k: Int): nl.roeicoach.core.CrewVerdict = timeline(ref, k)?.verdict ?: nl.roeicoach.core.CrewVerdict.Uncertain

    /** Dezelfde "slag wijkt af van de rest" als `isOutlier`, maar t.o.v. de mediaan van de groep: de referentie zelf ligt in catch en finish duidelijk (>= 60 ms, zelfde teken) naast de mediaan. */
    fun deviatesFromMedian(g: CrewGroupResult): Boolean {
        if (!g.hasMedian) return false
        val t = timeline(CrewReference.Crew, g.refSeat) ?: return false
        val m = listOfNotNull(t.catchSummary, t.finishSummary).filter { it.kind != CrewSessionKind.None && it.medianMs != null }.map { it.medianMs!! }
        return m.size == 2 && (m.all { it >= 60 } || m.all { it <= -60 })
    }
    val strokeDeviatesFromMedian: Boolean get() = deviatesFromMedian(groups[0])

    companion object {
        fun segKey(m: SegMetric, s: SegmentName) = "${m.id}.${s.id}"

        /**
         * `oar`: kant van de riem per plaats (boordroeien); leeg of te kort = skullen. 6.1: de plaatsen worden per kant van de riem in groepen verdeeld (`crewGroups`) en de timing,
         * de uitspraken en de consistentie worden alleen binnen een groep bepaald, t.o.v. de achterste plaats van de groep. Een groep aan de van de camera afgekeerde kant gebruikt
         * alleen heup en romp, geeft hoogstens "mogelijk" en laat segmenten, O-diagram, web, handvat- en armgetallen weg ("niet te beoordelen vanaf deze kant").
         */
        fun compute(fileName: String, raw: CrewRaw, baseParams: AnalysisParams, mode: AnalysisMode = AnalysisMode.Live, oar: List<OarSide> = emptyList(), riderHeightCm: Int? = null): CrewResult {
            val results = raw.seats.map { AnalysisResult.compute(fileName, it, baseParams, mode) }
            val ref = results[0]
            val params = ref.params
            val w = ref.raw.video.width.toDouble()
            val h = ref.raw.video.height.toDouble()
            val mv = params.signals.minVisibility
            val cal = PhaseCalibrations.forMethod(params.strokes.method)
            val track = ref.track
            val boat = ref.assessed?.boat ?: track?.let { buildBoatFrame(ref.frames, it.personIndex, it.side, w, h, params.boat) }
            val measured = boat != null && boat.source != BoatKind.HipMean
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
            val groups = crewGroups(sides, n, dir)
            val derived = results.map { SessionAnalytics.derive(it, riderHeightCm, null) }
            val seatResults = arrayOfNulls<CrewSeatResult>(n)
            val groupResults = groups.mapIndexed { gi, g ->
                val far = g.far
                val rr = results[g.refSeat]
                // de referentie van de groep: haalmarkeringen en betrouwbaarheid van de achterste plaats van de groep (bij skullen de slag)
                val cycles = rr.cycles.map { calibrateCycle(it, cal) }
                // gaten: een haal waarin een plaats minder dan 90% van de beelden is gevolgd krijgt voor die plaats "geen uitspraak"
                fun coveredBy(r: AnalysisResult): List<Boolean> = cycles.map { c ->
                    val fs = r.raw.frames.filter { it.timeSec >= c.catchSec - 0.5 && it.timeSec <= c.nextCatchSec }
                    fs.isNotEmpty() && fs.count { it.persons.isNotEmpty() } >= 0.9 * fs.size
                }
                val cover = g.seats.associateWith { coveredBy(results[it]) }
                val refRel = cycles.indices.map { rr.assessed?.profiles?.getOrNull(it)?.quality?.reliable == true && cover.getValue(g.refSeat)[it] }
                val rt = rr.track
                val refSig = if (rt != null) seatSignals(rr.frames, rt.personIndex, rt.side, dir, w, h, mv, boat) else null
                // offsets per plaats (positie in de groep) en haal voor het ploeggemiddelde van de groep (de referentie is 0 in een betrouwbare haal)
                val offs = HashMap<String, List<MutableList<Double?>>>()
                for (key in listOf("catch", "finish", "catchTurn", "finishTurn")) offs[key] = List(g.seats.size) { MutableList<Double?>(cycles.size) { null } }
                g.seats.forEachIndexed { pos, k ->
                    val r = results[k]
                    val frac = r.raw.frames.count { it.persons.isNotEmpty() }.toDouble() / maxOf(1, r.raw.frames.size)
                    val spm = r.strokeList.map { it.spmRobust }.filter { !it.isNaN() }.let { if (it.isEmpty()) null else it.sum() / it.size }
                    // niet te beoordelen vanaf deze kant: geen handvat-, segment-, O-diagram- en web-uitkomsten
                    val kPlacement = if (far) null else handleTiming(r, "placementMs")
                    val kExtraction = if (far) null else handleTiming(r, "extractionMs")
                    val kDerived = if (far) null else derived[k]
                    if (k == g.refSeat || refSig == null || r.track == null) {
                        if (k == g.refSeat) for (key in offs.keys) cycles.indices.forEach { i -> if (refRel[i]) offs.getValue(key)[pos][i] = 0.0 }
                        seatResults[k] = CrewSeatResult(
                            k, r, refSig?.takeIf { k == g.refSeat } ?: seatSignals(r.frames, 0, r.track?.side ?: nl.roeicoach.core.Side.Right, 1, w, h, mv, null), emptyList(), null, null, spm, frac, cover.getValue(k), raw.vetoed[k],
                            kPlacement, kExtraction, kDerived, sides[k], far, gi,
                        )
                        return@forEachIndexed
                    }
                    val sig = seatSignals(r.frames, r.track.personIndex, r.track.side, dir, w, h, mv, boat)
                    val seatCycles = r.cycles.map { calibrateCycle(it, cal) }
                    val pair = pairStrokes(cycles, seatCycles)
                    val rows = cycles.mapIndexed { i, cy ->
                        // aan de afgekeerde kant (de hele groep): de pols telt niet mee in de timing, heup en romp wel
                        val t = crewGroupTiming(refSig, sig, cy, far)
                        val j = pair[i]
                        val seatRel = j != null && cover.getValue(k)[i] && r.assessed?.profiles?.getOrNull(j)?.quality?.reliable == true
                        CrewStroke(
                            j, t, crewStrokeMetrics(refSig, sig, t), seatRel,
                            crewStatement(CrewStatementInput(t.catch.lagSec?.times(1000), refRel[i] && j != null && cover.getValue(k)[i])),
                            crewStatement(CrewStatementInput(t.finish.lagSec?.times(1000), refRel[i] && j != null && cover.getValue(k)[i])),
                        )
                    }
                    // sessie: alleen halen met een betrouwbare referentie-haal, een partner en een meting; afgekeerd: hoogstens "mogelijk"
                    fun session(sel: (CrewStroke) -> Double?, turn: (CrewStroke) -> Double?): CrewSessionSummary {
                        val ok = rows.filterIndexed { i, s -> refRel[i] && s.paired != null && cover.getValue(k)[i] && sel(s) != null }
                        return crewGroupSummary(ok.map { sel(it)!! * 1000 }, ok.mapNotNull { turn(it)?.times(1000) }, far)
                    }
                    rows.forEachIndexed { i, st ->
                        val usable = refRel[i] && st.paired != null && cover.getValue(k)[i]
                        if (usable) {
                            offs.getValue("catch")[pos][i] = st.timing.catch.lagSec?.times(1000)
                            offs.getValue("finish")[pos][i] = st.timing.finish.lagSec?.times(1000)
                            offs.getValue("catchTurn")[pos][i] = st.timing.catch.turnSec?.times(1000)
                            offs.getValue("finishTurn")[pos][i] = st.timing.finish.turnSec?.times(1000)
                        }
                    }
                    // verschil per segment: het eigen cyclusprofiel van elke plaats (benen = heup t.o.v. de eigen bootreferentie), op de gemeenschappelijke tijdas; niet aan de afgekeerde kant
                    val segs = if (far) emptyList() else cycles.indices.map { i ->
                        val j = pair[i] ?: return@map null
                        val a = derived[g.refSeat].strokes.getOrNull(i)
                        val b = derived[k].strokes.getOrNull(j)
                        if (a == null || b == null || !a.reliable || !b.reliable || a.timing == null || b.timing == null || !cover.getValue(g.refSeat)[i] || !cover.getValue(k)[i]) null
                        else crewSegmentDiff(a.timing, a.calibrated.catchSec, b.timing, b.calibrated.catchSec)
                    }
                    val segSum = HashMap<String, CrewSessionSummary>()
                    if (!far) for (m in SegMetric.entries) for (sg in CREW_SEGMENTS) {
                        val v = segs.mapNotNull { d -> d?.let { (when (m) { SegMetric.DriveOnset -> it.driveOnset; SegMetric.DrivePeak -> it.drivePeak; SegMetric.RecoveryOnset -> it.recoveryOnset; SegMetric.RecoveryPeak -> it.recoveryPeak })[sg] } }
                        segSum[segKey(m, sg)] = crewSegmentSummary(v)
                    }
                    seatResults[k] = CrewSeatResult(
                        k, r, sig, rows,
                        session({ it.timing.catch.lagSec }, { it.timing.catch.turnSec }),
                        session({ it.timing.finish.lagSec }, { it.timing.finish.turnSec }),
                        spm, frac, cover.getValue(k), raw.vetoed[k], kPlacement, kExtraction,
                        kDerived, sides[k], far, gi, segs, segSum,
                    )
                }
                CrewGroupResult(g, cycles, refRel).also { it.offsets = offs.mapValues { e -> e.value.map { l -> l.toList() } } }
            }
            return CrewResult(fileName, seatResults.map { it!! }, groupResults, measured, raw.direction)
        }
    }
}
